package io.hibira.chat

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** A track a call participant publishes (`mic`, `cam`, ...); [kind] is "audio", "video" or "screen". */
data class CallTrack(val name: String, val kind: String) {
    companion object {
        fun fromJson(m: Map<String, Any?>) = CallTrack(m.str("name") ?: "", m.str("kind") ?: "audio")
    }
}

/** Someone in a call. */
data class CallParticipant(
    val userId: String,
    val joinedAt: String? = null,
    val seenAt: String? = null,
    val tracks: List<CallTrack> = emptyList(),
    val audioMuted: Boolean = false,
    val videoMuted: Boolean = false,
) {
    companion object {
        fun fromJson(m: Map<String, Any?>) = CallParticipant(
            userId = m.str("user_id") ?: "",
            joinedAt = m.str("joined_at"),
            seenAt = m.str("seen_at"),
            tracks = m["tracks"].asList().map { CallTrack.fromJson(it.asMap()) },
            audioMuted = m["audio_muted"] == true,
            videoMuted = m["video_muted"] == true,
        )
    }
}

/** A voice or video call in a conversation. */
data class ChatCall(
    val id: String,
    val conversationId: String,
    val startedBy: String,
    val video: Boolean = false,
    val createdAt: String? = null,
    val answeredAt: String? = null,
    val participants: List<CallParticipant> = emptyList(),
    val declined: List<String> = emptyList(),
    val metadata: Map<String, Any?> = emptyMap(),
    val endedAt: String? = null,
    /** "ended", "missed", "declined", "server" or "limit" once the call is over. */
    val endReason: String? = null,
) {
    val isEnded: Boolean get() = endedAt != null

    /** True when [userId] is in the call now. */
    fun has(userId: String) = participants.any { it.userId == userId }

    companion object {
        fun fromJson(m: Map<String, Any?>) = ChatCall(
            id = m.str("id") ?: "",
            conversationId = m.str("conversation_id") ?: "",
            startedBy = m.str("started_by") ?: "",
            video = m["video"] == true,
            createdAt = m.str("created_at"),
            answeredAt = m.str("answered_at"),
            participants = m["participants"].asList().map { CallParticipant.fromJson(it.asMap()) },
            declined = m["declined"].asList().mapNotNull { it?.toString() },
            metadata = m["metadata"].asMap(),
            endedAt = m.str("ended_at")?.takeIf { it.isNotEmpty() },
            endReason = m.str("end_reason")?.takeIf { it.isNotEmpty() },
        )
    }
}

/** A `chat.call` event: [action] is "started", "joined", "left", "declined", "tracks", "state" or "ended". */
data class CallEvent(
    val action: String,
    val conversationId: String,
    val userId: String?,
    val call: ChatCall,
) {
    companion object {
        internal fun parse(data: Any?): CallEvent? {
            val d = data.asMap()
            val c = d["call"].asMap().takeIf { it.isNotEmpty() } ?: return null
            val call = ChatCall.fromJson(c)
            return CallEvent(d.str("action") ?: "", d.str("conversation_id") ?: call.conversationId, d.str("user_id"), call)
        }
    }
}

/** An SDP offer or answer; [type] is "offer" or "answer". */
data class SessionDescription(val type: String, val sdp: String) {
    internal fun toJson() = mapOf("type" to type, "sdp" to sdp)

    companion object {
        internal fun fromJson(m: Map<String, Any?>): SessionDescription? =
            m.str("sdp")?.let { SessionDescription(m.str("type") ?: "", it) }
    }
}

/** A STUN or TURN server for the call's peer connection. */
data class IceServer(val urls: List<String>, val username: String? = null, val credential: String? = null)

/** The answer to [ChatClient.joinCall]. */
data class CallJoin(
    val call: ChatCall,
    val iceServers: List<IceServer>,
    val heartbeatSeconds: Int,
    /** False when the app turned video off. */
    val video: Boolean,
)

/** A track to publish ([local], with its transceiver mid) or to receive ([remote], by publisher and name). */
data class CallTrackRequest(
    val location: String,
    val name: String,
    val mid: String? = null,
    val kind: String? = null,
    val publisher: String? = null,
) {
    internal fun toJson() = buildMap<String, Any?> {
        put("location", location)
        put("name", name)
        if (mid != null) put("mid", mid)
        if (kind != null) put("kind", kind)
        if (publisher != null) put("publisher", publisher)
    }

    companion object {
        fun local(mid: String, name: String, kind: String) = CallTrackRequest("local", name, mid = mid, kind = kind)
        fun remote(publisher: String, name: String) = CallTrackRequest("remote", name, publisher = publisher)
    }
}

/** The media servers' answer to a tracks request. */
data class CallTracksAnswer(
    val sessionDescription: SessionDescription?,
    val requiresImmediateRenegotiation: Boolean,
    val tracks: List<Track>,
) {
    data class Track(val mid: String?, val name: String?, val publisher: String?, val errorCode: String?)

    companion object {
        internal fun fromJson(m: Map<String, Any?>) = CallTracksAnswer(
            sessionDescription = SessionDescription.fromJson(m["session_description"].asMap()),
            requiresImmediateRenegotiation = m["requires_immediate_renegotiation"] == true,
            tracks = m["tracks"].asList().map {
                val t = it.asMap()
                Track(t.str("mid"), t.str("name"), t.str("publisher"), t.str("error_code"))
            },
        )
    }
}

/**
 * The call ringing for the user right now: started by someone else and not
 * yet joined, declined or ended. Collect [ringing] to show an answer /
 * decline screen; [start] it in a scope that lives as long as the screen.
 */
class IncomingCalls(private val client: ChatClient) {
    private val _ringing = MutableStateFlow<ChatCall?>(null)
    val ringing: StateFlow<ChatCall?> = _ringing.asStateFlow()
    private var job: Job? = null

    fun start(scope: CoroutineScope) {
        if (job != null) return
        job = scope.launch { client.callEvents.collect { apply(it) } }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    /** Declines the ringing call. */
    suspend fun decline() {
        val c = _ringing.value ?: return
        _ringing.value = null
        client.declineCall(c.conversationId, c.id)
    }

    /** Forgets the ringing call (for example after joining it). */
    fun dismiss() {
        _ringing.value = null
    }

    internal fun apply(e: CallEvent) {
        val me = client.userId
        val c = e.call
        if (e.action == "started" && c.startedBy != me && !c.has(me)) {
            _ringing.value = c
            return
        }
        if (_ringing.value?.id != c.id) return
        _ringing.value = if (e.action == "ended" || c.isEnded || c.has(me) || me in c.declined) null else c
    }
}
