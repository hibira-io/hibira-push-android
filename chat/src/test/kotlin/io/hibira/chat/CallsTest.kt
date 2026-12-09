package io.hibira.chat

import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val CALL = """{"id":"call1","conversation_id":"c","started_by":"ann","video":true,"participants":[{"user_id":"ann","tracks":[{"name":"mic","kind":"audio"}],"audio_muted":true}]}"""

class CallsTest {
    private lateinit var server: MockWebServer
    private lateinit var client: ChatClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = ChatClient("a", { jwt("bob") }, server.url("/").toString())
    }

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun startsAndJoinsACall() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"call":$CALL,"created":true}"""))
        server.enqueue(MockResponse().setBody("""{"call":$CALL,"ice_servers":[{"urls":["stun:stun.example:3478"]}],"heartbeat_seconds":20,"video":true}"""))
        val (call, created) = client.startCall("c", video = true)
        assertTrue(created)
        assertEquals("mic", call.participants[0].tracks[0].name)
        assertTrue(call.participants[0].audioMuted)
        val joined = client.joinCall("c", "call1")
        assertEquals(listOf("stun:stun.example:3478"), joined.iceServers[0].urls)
        assertEquals(20, joined.heartbeatSeconds)
        val start = server.takeRequest()
        assertEquals("POST /apps/a/chat/me/conversations/c/calls", "${start.method} ${start.path}")
        assertEquals("""{"video":true}""", start.body.readUtf8())
        assertEquals("/apps/a/chat/me/conversations/c/calls/call1/join", server.takeRequest().path)
    }

    @Test
    fun sendsTrackRequests() = runBlocking {
        server.enqueue(MockResponse().setBody(
            """{"session_description":{"type":"offer","sdp":"x"},"requires_immediate_renegotiation":true,"tracks":[{"mid":"2","publisher":"ann","name":"cam"}]}"""
        ))
        val res = client.callTracks("c", "call1", listOf(CallTrackRequest.remote("ann", "cam")))
        assertTrue(res.requiresImmediateRenegotiation)
        assertEquals("2", res.tracks[0].mid)
        assertEquals("offer", res.sessionDescription?.type)
        assertEquals("""{"tracks":[{"location":"remote","name":"cam","publisher":"ann"}]}""", server.takeRequest().body.readUtf8())
    }

    @Test
    fun ringsUntilAnswered() = runBlocking {
        client.currentUser()
        val incoming = client.incomingCalls()
        assertTrue(client.handleEvent("chat.call", """{"conversation_id":"c","action":"started","user_id":"ann","call":$CALL}"""))
        val call = ChatCall.fromJson(JsonValues.parse(CALL).asMap())
        incoming.apply(CallEvent("started", "c", "ann", call))
        assertEquals("call1", incoming.ringing.value?.id)
        incoming.apply(CallEvent("joined", "c", "bob", call.copy(participants = call.participants + CallParticipant("bob"))))
        assertNull(incoming.ringing.value)
    }
}
