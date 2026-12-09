package io.hibira.waitingroom

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.time.Instant
import kotlin.math.min
import kotlin.random.Random

/** Where a [WaitingRoom] keeps its ticket, so the app keeps its place after a restart (SharedPreferences, DataStore...). */
interface TicketStore {
    fun load(key: String): String?
    fun save(key: String, ticket: String?)
}

/** The room's public status, as the waiting room broadcasts it. */
data class WaitingRoomStatus(
    val state: String,
    val admitted: Long,
    val issued: Long,
    val waiting: Long,
    val admitPerMinute: Long,
    val startsAt: String?,
    val maintenanceUntil: String?,
    val notice: String?,
    val inviteOnly: Boolean,
    val at: Long,
) {
    internal companion object {
        fun from(m: Map<String, Any?>): WaitingRoomStatus? {
            val admitted = m.long("admitted") ?: return null
            return WaitingRoomStatus(
                state = m.str("state") ?: "open", admitted = admitted, issued = m.long("issued") ?: 0, waiting = m.long("waiting") ?: 0,
                admitPerMinute = m.long("admit_per_minute") ?: 0, startsAt = m.str("starts_at"), maintenanceUntil = m.str("maintenance_until"),
                notice = m.str("notice"), inviteOnly = m["invite_only"] == true, at = m.long("at") ?: 0,
            )
        }
    }
}

/** Where the app is in the line. */
sealed class WaitingRoomState {
    object Joining : WaitingRoomState()

    /** [position] 1 is next; [etaMinutes] is null while paused, in maintenance or before the start time. */
    data class Waiting(val number: Long, val position: Long, val ahead: Long, val etaMinutes: Double?, val status: WaitingRoomStatus, val codeError: String? = null) : WaitingRoomState()

    /** Arrived before a start-time draw: the place is dealt when the line starts. */
    data class Draw(val status: WaitingRoomStatus?) : WaitingRoomState()

    /** The app's turn: send [pass] with [WaitingRoom.passCookie] or [PassInterceptor]. [priority]: an access code skipped the line. */
    data class Turn(val pass: String, val expiresAt: String?, val priority: Boolean) : WaitingRoomState()

    data class Closed(val status: WaitingRoomStatus) : WaitingRoomState()

    /** Refused: [code] is code_required, bad_code, code_expired, code_used_up, user_required, bad_user, not_found... */
    data class Failed(val code: String, val message: String, val httpStatus: Int) : WaitingRoomState()
}

/**
 * Queues inside the app for a Hibira waiting room (hibira.io/guides/waiting-room)
 * before calling an API that the room protects. Follows the line live over
 * the room's channel (falling back to polling), exchanges the ticket for a
 * pass when it's the app's turn, and keeps the ticket in [store].
 *
 * [key] is the app key (public). [code] is an access code or a signed
 * invite: it skips the line or opens an invite-only room. [user] is a user
 * token your server signs, for one-place-per-customer rooms.
 */
class WaitingRoom @JvmOverloads constructor(
    private val key: String,
    private val room: String,
    private val code: String? = null,
    private val user: String? = null,
    private val store: TicketStore? = null,
    host: String = DEFAULT_HOST,
    wsHost: String? = null,
    private val http: OkHttpClient = OkHttpClient(),
) {
    companion object {
        const val DEFAULT_HOST = "https://ws.hibira.io"
        const val DEFAULT_EDGE_HOST = "https://ws-edge.hibira.io"
        private const val STATUS_EVENT = "hibira:waitroom-status"
        private val JSON = "application/json".toMediaType()

        /** The cookie a waiting room gate reads the pass from. */
        @JvmStatic fun cookieName(room: String) = "hibira_wr_$room"

        /** The Cookie header value that carries [pass] to an API behind the room's gate. */
        @JvmStatic fun passCookie(room: String, pass: String) = "${cookieName(room)}=$pass"
    }

    private val base = host.trimEnd('/') + "/waitroom/" + enc(key) + "/" + enc(room)
    private val socketUrl = run {
        val h = (wsHost ?: if (host == DEFAULT_HOST) DEFAULT_EDGE_HOST else host).trimEnd('/')
        h.replaceFirst(Regex("^http"), "ws") + "/app/" + enc(key) + "?protocol=7&client=hibira-waitroom-kotlin&version=$SDK_VERSION&flash=false"
    }
    private val storeKey = "hibira-waitroom:$key:$room"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val _state = MutableStateFlow<WaitingRoomState>(WaitingRoomState.Joining)

    /** The app's place in line, live. */
    val state: StateFlow<WaitingRoomState> = _state.asStateFlow()

    @Volatile private var ticket: String? = null
    @Volatile private var number = 0L
    @Volatile private var pending = false
    @Volatile private var codeError: String? = null
    @Volatile private var status: WaitingRoomStatus? = null
    @Volatile private var stopped = false
    @Volatile private var turn = false
    @Volatile private var live = false
    @Volatile private var last = 0L
    @Volatile private var ws: WebSocket? = null
    private var backoff = 1000L
    private var redraw: Job? = null

    /** The pass once it's the app's turn, else null. */
    val pass: String? get() = (state.value as? WaitingRoomState.Turn)?.pass

    /** Joins (or rejoins with the saved ticket) and follows the line. */
    fun start() {
        ticket = store?.load(storeKey)
        scope.launch { join() }
        connect()
        scope.launch {
            while (!stopped) {
                delay(1000)
                if (turn || number == 0L || pending) continue
                val quiet = System.currentTimeMillis() - last
                if (quiet > (if (live) 25_000 else 5_000L + Random.nextLong(3_000))) {
                    last = System.currentTimeMillis()
                    poll()
                }
            }
        }
    }

    /** Stops following the line (the place is kept until the ticket expires). */
    fun leave() {
        stopped = true
        ws?.close(1000, null)
        scope.cancel()
    }

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    private fun post(path: String, body: Map<String, Any?>): Pair<Int, Map<String, Any?>> {
        val req = Request.Builder().url(base + path).post(JsonValues.stringify(body).toRequestBody(JSON)).build()
        http.newCall(req).execute().use { r -> return r.code to JsonValues.parse(r.body?.string() ?: "").asMap() }
    }

    private suspend fun retry(block: suspend () -> Unit) {
        delay(backoff + Random.nextLong(backoff))
        backoff = min(backoff * 2, 30_000)
        if (!stopped) block()
    }

    private suspend fun join() {
        if (stopped) return
        try {
            val body = mutableMapOf<String, Any?>()
            val t = ticket
            if (t != null) body["ticket"] = t else if (!code.isNullOrEmpty()) body["code"] = code
            if (!user.isNullOrEmpty()) body["user"] = user
            val (st, j) = post("/join", body)
            when {
                st == 200 || st == 201 -> {
                    ticket = j.str("ticket")
                    store?.save(storeKey, ticket)
                    number = j.long("number") ?: 0
                    pending = j["draw_pending"] == true
                    j.str("code_error")?.let { codeError = it }
                    backoff = 1000
                    if (j["priority"] == true) {
                        status = WaitingRoomStatus.from(j)
                        takeTurn(priority = true)
                    } else {
                        update(j)
                    }
                }
                st == 409 && j["status"] != null -> update(j["status"].asMap())
                st == 401 || st == 403 || st == 404 -> {
                    _state.value = WaitingRoomState.Failed(j.str("error") ?: "not_found", j.str("message") ?: "", st)
                    leave()
                }
                else -> throw IllegalStateException("join failed: $st")
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            retry { join() }
        }
    }

    private suspend fun takeTurn(priority: Boolean = false) {
        lock.withLock {
            if (turn || stopped) return
            turn = true
        }
        try {
            val (st, j) = post("/pass", mapOf("ticket" to ticket))
            when {
                st == 200 && j.str("pass") != null -> {
                    _state.value = WaitingRoomState.Turn(j.str("pass")!!, j.str("expires_at"), priority)
                    ticket = null
                    store?.save(storeKey, null)
                    leave()
                }
                st == 403 -> {
                    turn = false
                    ticket = null
                    store?.save(storeKey, null)
                    join()
                }
                st == 409 && j["status"] != null -> {
                    turn = false
                    j.long("number")?.let { number = it; pending = j["draw_pending"] == true }
                    update(j["status"].asMap())
                }
                else -> throw IllegalStateException("pass failed: $st")
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            turn = false
            retry { takeTurn(priority) }
        }
    }

    private suspend fun update(m: Map<String, Any?>) {
        val s = WaitingRoomStatus.from(m) ?: return
        if (stopped || turn) return
        val prev = status
        if (prev != null && s.at > 0 && prev.at > s.at) return
        status = s
        last = System.currentTimeMillis()
        if (s.state == "closed" && (number == 0L || number > s.admitted)) {
            _state.value = WaitingRoomState.Closed(s)
            leave()
            return
        }
        if (number == 0L) return
        if (pending) {
            _state.value = WaitingRoomState.Draw(s)
            val started = s.startsAt == null || runCatching { Instant.parse(s.startsAt).toEpochMilli() <= System.currentTimeMillis() }.getOrDefault(true)
            if (started && redraw?.isActive != true) {
                redraw = scope.launch { delay(500 + Random.nextLong(8_000)); join() }
            }
            return
        }
        if (number <= s.admitted) return takeTurn()
        val position = number - s.admitted
        val before = s.startsAt != null && runCatching { Instant.parse(s.startsAt).toEpochMilli() > System.currentTimeMillis() }.getOrDefault(false)
        val moving = s.state == "open" && s.admitPerMinute > 0 && !before
        _state.update { WaitingRoomState.Waiting(number, position, position - 1, if (moving) position.toDouble() / s.admitPerMinute else null, s, codeError) }
    }

    private suspend fun poll() {
        try {
            http.newCall(Request.Builder().url(base).build()).execute().use { r ->
                if (r.isSuccessful) update(JsonValues.parse(r.body?.string() ?: "").asMap())
            }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
        }
    }

    private fun connect() {
        if (stopped) return
        val req = try {
            Request.Builder().url(socketUrl).build()
        } catch (_: Exception) {
            return
        }
        ws = http.newWebSocket(req, object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                val f = JsonValues.parse(text).asMap()
                when (f.str("event")) {
                    "pusher:connection_established" ->
                        webSocket.send("""{"event":"pusher:subscribe","data":{"channel":"cache-waitroom-$room"}}""")
                    "pusher_internal:subscription_succeeded" -> live = true
                    "pusher:ping" -> webSocket.send("""{"event":"pusher:pong","data":{}}""")
                    STATUS_EVENT -> {
                        val d = f["data"]
                        val m = if (d is String) JsonValues.parse(d).asMap() else d.asMap()
                        scope.launch { update(m) }
                    }
                }
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) = dropped()
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) = dropped()
        })
    }

    private fun dropped() {
        live = false
        ws = null
        if (!stopped) scope.launch { delay(15_000 + Random.nextLong(15_000)); connect() }
    }

    /** An OkHttp interceptor that adds the pass to every request once it's the app's turn. */
    fun interceptor(): Interceptor = PassInterceptor(room) { pass }
}

/** Adds the waiting room pass as the room's cookie, so the API's waiting room gate lets the request through. */
class PassInterceptor(private val room: String, private val pass: () -> String?) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val p = pass() ?: return chain.proceed(chain.request())
        val req = chain.request()
        val cookie = WaitingRoom.passCookie(room, p)
        val existing = req.header("Cookie")
        return chain.proceed(req.newBuilder().header("Cookie", if (existing.isNullOrEmpty()) cookie else "$existing; $cookie").build())
    }
}
