package io.hibira.chat.ui

import io.hibira.chat.Attachment
import io.hibira.chat.Conversation
import io.hibira.chat.Member
import io.hibira.chat.Message
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class FormatTest {
    private val utc = TimeZone.getTimeZone("UTC")
    private fun at(min: Int) = "2026-12-09T04:%02d:00.123456789Z".format(min)
    private fun msg(seq: Long, sender: String?, text: String, min: Int = seq.toInt()) =
        Message(id = "id$seq", seq = seq, sender = sender, text = text, createdAt = at(min))

    @Test
    fun everyLanguageHasEveryString() {
        ChatStrings.ALL.forEach { (lang, s) ->
            ChatStrings::class.java.declaredFields.filter { it.type == String::class.java }.forEach { f ->
                f.isAccessible = true
                assertTrue("$lang.${f.name}", (f.get(s) as String).isNotBlank())
            }
        }
        assertEquals("傳送", ChatStrings.forLocale("zh-Hant-HK").send)
        assertEquals("发送", ChatStrings.forLocale("zh").send)
        assertEquals("送信", ChatStrings.forLocale("ja-JP").send)
        assertEquals("Send", ChatStrings.forLocale("de").send)
        assertEquals("Ann 正在輸入…", ChatStrings.TraditionalChinese.let { it.format(it.typingOne, "name" to "Ann") })
    }

    @Test
    fun parsesApiTimes() {
        assertEquals(1796789103123L, parseTime("2026-12-09T04:05:03.123456Z"))
        assertEquals(parseTime("2026-12-09T04:05:03Z"), parseTime("2026-12-09T12:05:03+08:00"))
        assertEquals(null, parseTime("nope"))
        assertEquals("04:05", clockTime("2026-12-09T04:05:03Z", utc))
    }

    @Test
    fun listTimes() {
        val now = parseTime("2026-12-09T15:00:00Z")!!
        val s = ChatStrings.English
        assertEquals("09:05", formatListTime("2026-12-09T09:05:00Z", s, now, utc))
        assertEquals("Yesterday", formatListTime("2026-12-08T09:05:00Z", s, now, utc))
        assertEquals("11/2", formatListTime("2026-11-02T09:05:00Z", s, now, utc))
        assertEquals("2025/11/2", formatListTime("2025-11-02T09:05:00Z", s, now, utc))
    }

    @Test
    fun initialsTitlesPreviews() {
        assertEquals("AL", initials("Ann Lee"))
        assertEquals("BO", initials("bob"))
        assertEquals("?", initials(""))
        val names = mapOf("bob" to "Bob", "cy" to "Cy")
        val c = Conversation(id = "c", members = listOf(Member("ann", 0), Member("bob", 0), Member("cy", 0)))
        assertEquals("Bob, Cy", conversationTitle(c, "ann") { names[it] ?: it })
        assertEquals("Trip", conversationTitle(c.copy(name = "Trip"), "ann"))
        val s = ChatStrings.English
        assertEquals("You: hi there", previewText(msg(1, "ann", "hi\nthere"), s, "ann"))
        assertEquals("Bob: 📎 a.png", previewText(msg(2, "bob", "").copy(attachments = listOf(Attachment("f", "a.png", "image/png"))), s, "ann", { names[it] ?: it }))
        assertEquals(s.deleted, previewText(msg(3, "bob", "x").copy(deletedAt = at(4)), s, "ann"))
        assertEquals("Bob joined", previewText(msg(4, null, "Bob joined").copy(kind = "system"), s, "ann"))
        assertEquals("やあ", previewText(msg(5, null, "hi").copy(kind = "system", translations = mapOf("ja" to "やあ")), s, "ann", language = "ja"))
    }

    @Test
    fun rowsNewestFirstWithDaysAndRuns() {
        val ms = listOf(msg(1, "bob", "a", 0), msg(2, "bob", "b", 1), msg(3, "ann", "c", 2), msg(4, "bob", "d", 30))
        val rows = messageRows(ms, ChatStrings.English, now = parseTime(at(40))!!, zone = utc)
        assertEquals(listOf("m-4", "m-3", "m-2", "m-1", "day-1"), rows.map { it.key })
        assertEquals("Today", (rows.last() as MessageRow.Day).label)
        val items = rows.filterIsInstance<MessageRow.Item>().associateBy { it.message.seq }
        assertEquals(true to false, items[1]!!.first to items[1]!!.last)
        assertEquals(false to true, items[2]!!.first to items[2]!!.last)
        assertEquals(true to true, items[4]!!.first to items[4]!!.last)
    }

    @Test
    fun avatarColoursAreStable() {
        // Same index as the other kits' hash (n * 31 + code, 32-bit).
        assertEquals(avatarColorIndex("ann", 8), avatarColorIndex("ann", 8))
        assertTrue(avatarColorIndex("someone-with-a-long-id", 8) in 0..7)
    }
}
