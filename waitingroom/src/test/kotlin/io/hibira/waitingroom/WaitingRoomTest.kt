package io.hibira.waitingroom

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class WaitingRoomTest {
    private lateinit var server: MockWebServer
    private val bodies = mutableListOf<Pair<String, String>>()
    @Volatile private var admitted = 2L
    private var route: (String, String) -> MockResponse = { _, _ -> MockResponse().setResponseCode(404) }

    private fun status(adm: Long, state: String = "open") =
        """"room":"drop","state":"$state","admitted":$adm,"issued":10,"waiting":${10 - adm},"admit_per_minute":60,"channel":"cache-waitroom-drop","at":${System.currentTimeMillis()}"""

    @Before
    fun setUp() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path!!.removePrefix("/waitroom/k1/drop")
                val body = request.body.readUtf8()
                synchronized(bodies) { bodies.add(path to body) }
                return route(path, body)
            }
        }
        server.start()
    }

    @After
    fun tearDown() = server.shutdown()

    private fun room(code: String? = null, store: TicketStore? = null) =
        WaitingRoom("k1", "drop", code = code, store = store, host = server.url("/").toString().trimEnd('/'), wsHost = "http://127.0.0.1:1")

    private class MemStore : TicketStore {
        val m = mutableMapOf<String, String?>()
        override fun load(key: String) = m[key]
        override fun save(key: String, ticket: String?) { m[key] = ticket }
    }

    @Test
    fun queuesThenTakesThePass() = runBlocking {
        route = { path, _ ->
            when (path) {
                "/join" -> MockResponse().setResponseCode(201).setBody("""{${status(admitted)},"ticket":"T1","number":5}""")
                "/pass" -> if (admitted >= 5) MockResponse().setBody("""{"pass":"P1","number":5,"expires_at":"x"}""")
                else MockResponse().setResponseCode(409).setBody("""{"error":"not_yet","number":5,"status":{${status(admitted)}}}""")
                else -> MockResponse().setBody("{${status(admitted)}}")
            }
        }
        val store = MemStore()
        val wr = room(store = store)
        wr.start()
        val w = withTimeout(5_000) { wr.state.first { it is WaitingRoomState.Waiting } } as WaitingRoomState.Waiting
        assertEquals(3L, w.position)
        assertEquals(2L, w.ahead)
        assertEquals("T1", store.m["hibira-waitroom:k1:drop"])
        admitted = 5
        val t = withTimeout(15_000) { wr.state.first { it is WaitingRoomState.Turn } } as WaitingRoomState.Turn
        assertEquals("P1", t.pass)
        assertEquals(null, store.m["hibira-waitroom:k1:drop"])

        // The interceptor sends the pass as the room's cookie.
        val api = OkHttpClient.Builder().addInterceptor(wr.interceptor()).build()
        api.newCall(Request.Builder().url(server.url("/api")).header("Cookie", "a=1").build()).execute().close()
        var seen: RecordedRequest? = null
        while (true) { val r = server.takeRequest(); if (r.path == "/api") { seen = r; break } }
        assertEquals("a=1; hibira_wr_drop=P1", seen!!.getHeader("Cookie"))
    }

    @Test
    fun aSkipCodeGoesStraightToThePass() = runBlocking {
        route = { path, _ ->
            when (path) {
                "/join" -> MockResponse().setResponseCode(201).setBody("""{${status(0)},"ticket":"VIP","number":0,"priority":true}""")
                "/pass" -> MockResponse().setBody("""{"pass":"PV","number":0,"expires_at":"x"}""")
                else -> MockResponse().setBody("{${status(0)}}")
            }
        }
        val wr = room(code = "PRESS2026")
        wr.start()
        val t = withTimeout(5_000) { wr.state.first { it is WaitingRoomState.Turn } } as WaitingRoomState.Turn
        assertTrue(t.priority)
        assertEquals("PV", t.pass)
        assertTrue(bodies.first { it.first == "/join" }.second.contains(""""code":"PRESS2026""""))
    }

    @Test
    fun aRefusedCodeReportsItsCode() = runBlocking {
        route = { _, _ -> MockResponse().setResponseCode(403).setBody("""{"error":"code_required","message":"needs a code"}""") }
        val wr = room()
        wr.start()
        val f = withTimeout(5_000) { wr.state.first { it is WaitingRoomState.Failed } } as WaitingRoomState.Failed
        assertEquals("code_required", f.code)
        assertEquals(403, f.httpStatus)
    }

    @Test
    fun aClosedRoomEndsTheWait() = runBlocking {
        route = { path, _ ->
            if (path == "/join") MockResponse().setResponseCode(409).setBody("""{"error":"closed","status":{${status(0, "closed")}}}""")
            else MockResponse().setBody("{${status(0, "closed")}}")
        }
        val wr = room()
        wr.start()
        withTimeout(5_000) { wr.state.first { it is WaitingRoomState.Closed } }
        Unit
    }
}
