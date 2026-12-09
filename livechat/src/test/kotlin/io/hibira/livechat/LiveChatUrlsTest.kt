package io.hibira.livechat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveChatUrlsTest {
    @Test
    fun url() {
        val o = LiveChatOptions(
            workspace = "ws_sakura",
            user = LiveChatUser("u 42", "abc", "Kei Tanaka", "kei@example.com"),
            screen = "orders/42", topic = "sales", language = "ja", color = "#e5484d",
        )
        assertEquals(
            "https://api.hibira.io/live-chat/w/app/ws_sakura?app=com.sakuratea.shop&lang=ja#user_id=u%2042&user_hash=abc&name=Kei%20Tanaka&email=kei%40example.com&screen=orders%2F42&topic=sales&color=%23e5484d",
            LiveChatUrls.url(o, "Com.SakuraTea.Shop"),
        )
    }

    @Test
    fun guestUrl() {
        val o = LiveChatOptions(workspace = "ws_sakura", appId = "com.sakuratea.shop", name = "Kei", baseUrl = "https://chat.example.com/")
        assertEquals("https://chat.example.com/w/app/ws_sakura?app=com.sakuratea.shop&lang=en-US#name=Kei", LiveChatUrls.url(o, "ignored", "en-US"))
    }

    @Test
    fun events() {
        assertEquals(LiveChatEvent.Ready, LiveChatUrls.event("""{"type":"ready"}"""))
        assertEquals(LiveChatEvent.Close, LiveChatUrls.event("""{"type":"close"}"""))
        assertEquals(LiveChatEvent.Message("Aya", "Hi"), LiveChatUrls.event("""{"type":"message","name":"Aya","text":"Hi"}"""))
        assertNull(LiveChatUrls.event("""{"type":"other"}"""))
        assertNull(LiveChatUrls.event("nope"))
    }

    @Test
    fun links() {
        val o = LiveChatOptions(workspace = "ws_sakura")
        assertTrue(LiveChatUrls.staysInChat("https://api.hibira.io/live-chat/w/app/ws_sakura?app=x", o))
        assertFalse(LiveChatUrls.staysInChat("https://api.hibira.io/live-chat/w/f/abc/file.pdf", o))
        assertFalse(LiveChatUrls.staysInChat("https://sakuratea.example/shipping", o))
    }
}
