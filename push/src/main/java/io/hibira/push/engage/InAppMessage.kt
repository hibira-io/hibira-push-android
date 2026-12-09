package io.hibira.push.engage

import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/** One in-app message as the push API sends it to a device. */
data class InAppMessage(
  val id: String,
  /** "session_start" or "event". */
  val triggerType: String,
  val triggerEvent: String?,
  val delaySeconds: Int,
  /** "once", "every_session" or "limited". */
  val frequencyType: String,
  val frequencyMax: Int,
  val frequencyGapHours: Int,
  val startAtMs: Long?,
  val endAtMs: Long?,
  val priority: Int,
  /** "modal", "banner_top", "banner_bottom" or "fullscreen". */
  val layout: String,
  val title: String?,
  val body: String?,
  val imageUrl: String?,
  val buttons: List<InAppButton>,
) {
  companion object {
    internal fun parseList(json: String): List<InAppMessage> {
      val arr = JSONObject(json).optJSONArray("messages") ?: return emptyList()
      return (0 until arr.length()).mapNotNull { i -> arr.optJSONObject(i)?.let { parse(it) } }
    }

    internal fun parse(o: JSONObject): InAppMessage? {
      val id = o.optString("id").takeIf { it.isNotEmpty() } ?: return null
      val trigger = o.optJSONObject("trigger") ?: JSONObject()
      val freq = o.optJSONObject("frequency") ?: JSONObject()
      val content = o.optJSONObject("content") ?: JSONObject()
      return InAppMessage(
        id = id,
        triggerType = trigger.optString("type", "session_start"),
        triggerEvent = trigger.optString("event").takeIf { it.isNotEmpty() },
        delaySeconds = trigger.optInt("delay_seconds", 0).coerceIn(0, 60),
        frequencyType = freq.optString("type", "once"),
        frequencyMax = freq.optInt("max", 1),
        frequencyGapHours = freq.optInt("gap_hours", 0),
        startAtMs = parseTime(o.optString("start_at")),
        endAtMs = parseTime(o.optString("end_at")),
        priority = o.optInt("priority", 0),
        layout = content.optString("layout", "modal"),
        title = content.optString("title").takeIf { it.isNotEmpty() },
        body = content.optString("body").takeIf { it.isNotEmpty() },
        imageUrl = content.optString("image_url").takeIf { it.startsWith("https://") },
        buttons = parseButtons(content.optJSONArray("buttons")),
      )
    }

    private fun parseButtons(arr: JSONArray?): List<InAppButton> {
      if (arr == null) return emptyList()
      return (0 until minOf(arr.length(), 2)).mapNotNull { i ->
        val b = arr.optJSONObject(i) ?: return@mapNotNull null
        InAppButton(
          id = b.optString("id"),
          label = b.optString("label"),
          action = b.optString("action", "dismiss"),
          url = b.optString("url").takeIf { it.isNotEmpty() },
          tagKey = b.optString("tag_key").takeIf { it.isNotEmpty() },
          tagValue = b.optString("tag_value"),
        )
      }
    }

    private fun parseTime(s: String?): Long? {
      if (s.isNullOrEmpty()) return null
      val trimmed = s.replace(Regex("\\.\\d+"), "").replace("Z", "+0000").replace(Regex("([+-]\\d\\d):(\\d\\d)$"), "$1$2")
      return try {
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.parse(trimmed)?.time
      } catch (_: Exception) {
        null
      }
    }
  }
}

/** A button of an in-app message. */
data class InAppButton(
  val id: String,
  val label: String,
  /** "url", "deeplink", "dismiss" or "tag". */
  val action: String,
  val url: String?,
  val tagKey: String?,
  val tagValue: String?,
)

/** How many times a message has been shown on this device. */
internal data class Shown(val count: Int, val lastMs: Long)

/** Decides whether a message may show, from its schedule and frequency. */
internal object InAppRules {
  fun eligible(m: InAppMessage, shown: Shown?, shownThisSession: Boolean, nowMs: Long): Boolean {
    if (m.startAtMs != null && m.startAtMs > nowMs) return false
    if (m.endAtMs != null && m.endAtMs <= nowMs) return false
    val c = shown ?: Shown(0, 0)
    return when (m.frequencyType) {
      "every_session" -> !shownThisSession
      "limited" -> !shownThisSession && c.count < maxOf(1, m.frequencyMax) &&
          nowMs - c.lastMs >= m.frequencyGapHours * 3_600_000L
      else -> c.count == 0
    }
  }

  /** The message to show for a trigger: the highest priority that may show. */
  fun pick(
    messages: List<InAppMessage>,
    matches: (InAppMessage) -> Boolean,
    shown: (String) -> Shown?,
    session: Set<String>,
    nowMs: Long,
  ): InAppMessage? = messages
    .filter(matches)
    .filter { eligible(it, shown(it.id), it.id in session, nowMs) }
    .maxByOrNull { it.priority }

  private val unsafeSchemes = setOf("javascript", "data", "file", "vbscript", "content", "blob", "about")

  fun safeDeepLink(url: String?): Boolean {
    if (url.isNullOrEmpty()) return false
    val scheme = url.substringBefore(':', "").lowercase(Locale.ROOT)
    return scheme.matches(Regex("[a-z][a-z0-9+.-]*")) && scheme !in unsafeSchemes
  }
}
