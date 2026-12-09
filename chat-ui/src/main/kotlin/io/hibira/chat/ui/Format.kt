package io.hibira.chat.ui

import io.hibira.chat.Conversation
import io.hibira.chat.Message
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.abs

private val ISO = Regex("""^(\d{4})-(\d{2})-(\d{2})T(\d{2}):(\d{2}):(\d{2})(?:\.(\d+))?(Z|[+-]\d{2}:?\d{2})?$""")

/** Milliseconds since the epoch of an RFC 3339 time as the API sends it, or null. */
fun parseTime(iso: String?): Long? {
    val m = ISO.matchEntire(iso?.trim() ?: return null) ?: return null
    val g = m.groupValues
    val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
    cal.clear()
    cal.set(g[1].toInt(), g[2].toInt() - 1, g[3].toInt(), g[4].toInt(), g[5].toInt(), g[6].toInt())
    var ms = cal.timeInMillis + (g[7].take(3).padEnd(3, '0').toIntOrNull() ?: 0)
    val zone = g[8]
    if (zone.isNotEmpty() && zone != "Z") {
        val digits = zone.substring(1).replace(":", "")
        val off = (digits.substring(0, 2).toInt() * 60 + digits.substring(2).toInt()) * 60_000L
        ms -= if (zone[0] == '+') off else -off
    }
    return ms
}

private fun cal(ms: Long, zone: TimeZone) = Calendar.getInstance(zone).apply { timeInMillis = ms }
private fun Calendar.day() = get(Calendar.YEAR) * 1000 + get(Calendar.DAY_OF_YEAR)
private fun pad(n: Int) = n.toString().padStart(2, '0')

/** "14:05" for a time today in [zone]. */
fun clockTime(iso: String?, zone: TimeZone = TimeZone.getDefault()): String {
    val ms = parseTime(iso) ?: return ""
    val c = cal(ms, zone)
    return "${pad(c.get(Calendar.HOUR_OF_DAY))}:${pad(c.get(Calendar.MINUTE))}"
}

/** "14:05" today, "Yesterday", or a short date: the time column of a conversation list. */
fun formatListTime(iso: String?, strings: ChatStrings, now: Long = System.currentTimeMillis(), zone: TimeZone = TimeZone.getDefault()): String {
    val ms = parseTime(iso) ?: return ""
    val d = cal(ms, zone)
    val today = cal(now, zone)
    if (d.day() == today.day()) return clockTime(iso, zone)
    val y = cal(now, zone).apply { add(Calendar.DAY_OF_YEAR, -1) }
    if (d.day() == y.day()) return strings.yesterday
    val md = "${d.get(Calendar.MONTH) + 1}/${d.get(Calendar.DAY_OF_MONTH)}"
    return if (d.get(Calendar.YEAR) == today.get(Calendar.YEAR)) md else "${d.get(Calendar.YEAR)}/$md"
}

/** "Today", "Yesterday" or a date: a day separator between messages. */
fun formatDay(iso: String?, strings: ChatStrings, now: Long = System.currentTimeMillis(), zone: TimeZone = TimeZone.getDefault()): String {
    val ms = parseTime(iso) ?: return ""
    val d = cal(ms, zone)
    if (d.day() == cal(now, zone).day()) return strings.today
    if (d.day() == cal(now, zone).apply { add(Calendar.DAY_OF_YEAR, -1) }.day()) return strings.yesterday
    return "${d.get(Calendar.YEAR)}/${d.get(Calendar.MONTH) + 1}/${d.get(Calendar.DAY_OF_MONTH)}"
}

/** Up to two initials of a name. */
fun initials(name: String?): String {
    val words = name.orEmpty().trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
    if (words.isEmpty()) return "?"
    fun first(w: String, n: Int) = w.codePoints().limit(n.toLong()).toArray().joinToString("") { String(Character.toChars(it)) }
    return if (words.size == 1) first(words[0], 2).uppercase() else (first(words[0], 1) + first(words.last(), 1)).uppercase()
}

/** A colour index for a user, stable across runs and platforms. */
fun avatarColorIndex(key: String, count: Int): Int {
    var n = 0
    for (ch in key) n = n * 31 + ch.code
    return abs(n) % count
}

/** A message's text, translated into [language] when a translation exists. */
fun Message.textIn(language: String?): String = language?.let { translations[it] } ?: text

/** The one-line preview of a message in a conversation list. */
fun previewText(message: Message?, strings: ChatStrings, me: String, displayName: (String) -> String = { it }, language: String? = null): String {
    val m = message ?: return ""
    if (m.isDeleted) return strings.deleted
    var text = m.textIn(language).replace(Regex("\\s+"), " ").trim()
    if (text.isEmpty() && m.attachments.isNotEmpty()) text = "📎 " + m.attachments[0].name.ifEmpty { strings.attachment }
    val sender = m.sender
    if (m.isSystem || sender == null) return text
    val who = if (sender == me) strings.you else (m.name ?: displayName(sender))
    return "$who: $text"
}

/** A conversation's name, or the other members' names. */
fun conversationTitle(c: Conversation, me: String, displayName: (String) -> String = { it }): String {
    c.name?.let { return it }
    return c.members.map { it.userId }.filter { it != me }.joinToString(", ") { displayName(it) }.ifEmpty { c.id }
}

/** One row of a conversation's message list. */
sealed class MessageRow {
    abstract val key: String
    data class Day(override val key: String, val label: String) : MessageRow()
    data class System(override val key: String, val message: Message) : MessageRow()
    /** [first] / [last]: the message starts / ends a run by the same sender. */
    data class Item(override val key: String, val message: Message, val first: Boolean, val last: Boolean) : MessageRow()
}

/**
 * The rows of a list drawn newest first (a reversed LazyColumn): day
 * separators, and each message marked as the first or last of a run by
 * the same sender within [gapMinutes].
 */
fun messageRows(messages: List<Message>, strings: ChatStrings, gapMinutes: Int = 5, now: Long = System.currentTimeMillis(), zone: TimeZone = TimeZone.getDefault()): List<MessageRow> {
    fun day(m: Message?) = parseTime(m?.createdAt)?.let { cal(it, zone).day() }
    fun joins(a: Message?, b: Message?): Boolean {
        if (a == null || b == null || a.sender == null || a.sender != b.sender || a.isSystem || b.isSystem) return false
        val ta = parseTime(a.createdAt) ?: return false
        val tb = parseTime(b.createdAt) ?: return false
        return abs(tb - ta) < gapMinutes * 60_000L && day(a) == day(b)
    }
    val rows = ArrayList<MessageRow>(messages.size + 4)
    messages.forEachIndexed { i, m ->
        val prev = messages.getOrNull(i - 1)
        val next = messages.getOrNull(i + 1)
        if ((prev == null || day(prev) != day(m)) && day(m) != null) rows += MessageRow.Day("day-${m.seq}", formatDay(m.createdAt, strings, now, zone))
        rows += if (m.isSystem) MessageRow.System("m-${m.seq}", m) else MessageRow.Item("m-${m.seq}", m, !joins(prev, m), !joins(m, next))
    }
    return rows.asReversed()
}
