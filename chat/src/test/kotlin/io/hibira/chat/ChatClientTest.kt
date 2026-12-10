package io.hibira.chat

import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Base64

fun jwt(sub: String, exp: Long = System.currentTimeMillis() / 1000 + 3600): String {
    val enc = Base64.getUrlEncoder().withoutPadding()
    return enc.encodeToString("""{"alg":"HS256"}""".toByteArray()) + "." +
        enc.encodeToString("""{"sub":"$sub","exp":$exp}""".toByteArray()) + ".sig"
}

class ChatClientTest {
    private lateinit var server: MockWebServer
    private var tokens = 0
    private lateinit var client: ChatClient

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        client = ChatClient("app-1", { tokens++; jwt("ann") }, server.url("/").toString())
    }

    @After
    fun tearDown() = server.shutdown()

    @Test
    fun readsTheUserFromTheToken() {
        assertEquals("ann", ChatClient.tokenUser(jwt("ann")))
        assertEquals("", ChatClient.tokenUser("nope"))
    }

    @Test
    fun sendsSignedRequestsToTheUserRoutes() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(201).setBody(
            """{"message":{"id":"m1","seq":4,"sender":"ann","kind":"text","text":"hi","reactions":{"👍":["bob"]},"created_at":"t"},"push":{"users":1}}"""
        ))
        val res = client.send("trip 1", "hi", metadata = mapOf("reply_to" to 2))
        assertEquals(4L, res.message.seq)
        assertEquals(listOf("bob"), res.message.reactions["👍"])
        assertEquals(1, res.pushedUsers)
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/apps/app-1/chat/me/conversations/trip%201/messages", req.path)
        assertTrue(req.getHeader("Authorization")!!.startsWith("Bearer ey"))
        val body = JsonValues.parse(req.body.readUtf8()).asMap()
        assertEquals("hi", body["text"])
        assertEquals(2L, body["metadata"].asMap()["reply_to"])
        assertEquals("ann", client.userId)
    }

    @Test
    fun fetchesANewTokenAfterA401() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"expired"}"""))
        server.enqueue(MockResponse().setBody("""{"messages":[{"id":"a","seq":1,"text":"x"}],"last_seq":1}"""))
        val page = client.messages("c", last = 10)
        assertEquals(1, page.messages.size)
        assertEquals(2, tokens)
        assertEquals("/apps/app-1/chat/me/conversations/c/messages?last=10", server.takeRequest().path)
    }

    @Test
    fun throwsTheApiError() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"error":"you are muted"}"""))
        val e = runCatching { client.typing("c") }.exceptionOrNull() as ChatException
        assertEquals(403, e.status)
        assertEquals("you are muted", e.message)
    }

    @Test
    fun parsesEvents() = runBlocking {
        val got = async { withTimeout(2000) { client.events.first() } }
        kotlinx.coroutines.yield()
        Thread.sleep(50)
        assertTrue(client.handleEvent("chat.read", """{"conversation_id":"c","user_id":"bob","read_seq":7}"""))
        assertEquals(ChatEvent.Read("c", "bob", 7), got.await())
        assertTrue(!client.handleEvent("other", "{}"))
    }

    @Test
    fun uploadsStraightToStorage() = runBlocking {
        val uploadUrl = server.url("/bucket/f1").toString()
        server.enqueue(MockResponse().setResponseCode(201).setBody(
            """{"attachment":{"id":"f1","name":"a.png","content_type":"image/png","size":3},"upload":{"url":"$uploadUrl","method":"PUT","headers":{"x-amz-acl":"private"}}}"""
        ))
        server.enqueue(MockResponse().setResponseCode(200))
        val a = client.upload("c", "a.png", "image/png", byteArrayOf(1, 2, 3))
        assertEquals("f1", a.id)
        val ask = JsonValues.parse(server.takeRequest().body.readUtf8()).asMap()
        assertEquals(3L, ask["size"])
        val put = server.takeRequest()
        assertEquals("PUT", put.method)
        assertEquals("private", put.getHeader("x-amz-acl"))
        assertEquals(3L, put.bodySize)
    }

    @Test
    fun setsTheLanguageAndTranslates() = runBlocking {
        server.enqueue(MockResponse().setBody("""{"user_id":"ann","language":"ja"}"""))
        server.enqueue(MockResponse().setBody("""{"message":{"seq":3,"text":"hi","language":"en","translations":{"ja":"やあ"}}}"""))
        assertEquals("ja", client.setLanguage("ja"))
        val put = server.takeRequest()
        assertEquals("PUT", put.method)
        assertEquals("/apps/app-1/chat/me/", put.path)
        assertEquals("""{"language":"ja"}""", put.body.readUtf8())
        val m = client.translate("c", 3, "ja")
        assertEquals("やあ", m.textFor("ja"))
        assertEquals("hi", m.textFor("ko"))
        assertEquals("/apps/app-1/chat/me/conversations/c/messages/3/translations", server.takeRequest().path)
    }

    @Test
    fun repliesPinsAndForwards() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(201).setBody(
            """{"message":{"id":"m5","seq":5,"sender":"ann","text":"see https://x.io","mentions":["bob"],"reply_to":{"seq":2,"sender":"bob","name":"Bob","text":"hey","deleted":false},"links":[{"url":"https://x.io","title":"X","site":"x.io"}],"created_at":"t"}}"""
        ))
        val sent = client.send("c", "see https://x.io", replyTo = 2, mentions = listOf("bob"), linkPreview = false).message
        assertEquals(2L, sent.replyTo!!.seq)
        assertEquals("Bob", sent.replyTo!!.name)
        assertEquals(listOf("bob"), sent.mentions)
        assertEquals("X", sent.links.single().title)
        val body = JsonValues.parse(server.takeRequest().body.readUtf8()).asMap()
        assertEquals(2L, body["reply_to"])
        assertEquals(listOf("bob"), body["mentions"])
        assertEquals(false, body["link_preview"])

        server.enqueue(MockResponse().setBody("""{"message":{"id":"m2","seq":2,"text":"hey","pinned_at":"t2","pinned_by":"ann"}}"""))
        assertTrue(client.pin("c", 2).isPinned)
        val pinReq = server.takeRequest()
        assertEquals("POST", pinReq.method)
        assertEquals("/apps/app-1/chat/me/conversations/c/messages/2/pin", pinReq.path)

        server.enqueue(MockResponse().setBody("""{"messages":[{"id":"m2","seq":2,"text":"hey","pinned_at":"t2"}]}"""))
        assertEquals(2L, client.pins("c").single().seq)
        assertEquals("/apps/app-1/chat/me/conversations/c/pins", server.takeRequest().path)

        server.enqueue(MockResponse().setResponseCode(201).setBody("""{"message":{"id":"f1","seq":1,"text":"hey","forwarded":{"sender":"bob","name":"Bob"}}}"""))
        val fwd = client.forward("d", "c", 2).message
        assertEquals("Bob", fwd.forwarded!!.name)
        val fr = server.takeRequest()
        assertEquals("/apps/app-1/chat/me/conversations/d/messages", fr.path)
        val fb = JsonValues.parse(fr.body.readUtf8()).asMap()["forward"].asMap()
        assertEquals("c", fb["conversation"])
        assertEquals(2L, fb["seq"])
    }
}
