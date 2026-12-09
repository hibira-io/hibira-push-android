package io.hibira.push.engage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InAppRulesTest {
  private val now = 1_800_000_000_000L

  private fun msg(id: String, json: String = "") = InAppMessage.parse(org.json.JSONObject("""{"id":"$id"$json}"""))!!

  @Test
  fun parsesWhatTheServerSends() {
    val list = InAppMessage.parseList("""{"messages":[{"id":"iam_1","trigger":{"type":"event","event":"checkout","delay_seconds":99},
      "frequency":{"type":"limited","max":3,"gap_hours":24},"start_at":"2026-12-09T05:00:00Z","end_at":"2026-12-10T05:00:00.123+08:00",
      "priority":10,"content":{"layout":"banner_bottom","title":"Hi","image_url":"http://not-https.example/a.png",
      "buttons":[{"id":"go","label":"Go","action":"deeplink","url":"shop://sale"},{"id":"b","label":"B"},{"id":"c","label":"C"}]}}]}""")
    assertEquals(1, list.size)
    val m = list[0]
    assertEquals("event", m.triggerType)
    assertEquals("checkout", m.triggerEvent)
    assertEquals(60, m.delaySeconds)
    assertEquals("limited", m.frequencyType)
    assertEquals(1_796_792_400_000L, m.startAtMs)
    assertEquals(1_796_850_000_000L, m.endAtMs)
    assertEquals("banner_bottom", m.layout)
    assertNull(m.imageUrl)
    assertEquals(2, m.buttons.size)
    assertEquals("dismiss", m.buttons[1].action)
  }

  @Test
  fun frequencyAndSchedule() {
    assertTrue(InAppRules.eligible(msg("a"), null, false, now))
    assertFalse(InAppRules.eligible(msg("a"), Shown(1, now), false, now))
    val every = msg("b", ""","frequency":{"type":"every_session"}""")
    assertTrue(InAppRules.eligible(every, Shown(9, now), false, now))
    assertFalse(InAppRules.eligible(every, null, true, now))
    val limited = msg("c", ""","frequency":{"type":"limited","max":2,"gap_hours":24}""")
    assertTrue(InAppRules.eligible(limited, Shown(1, now - 25 * 3_600_000L), false, now))
    assertFalse(InAppRules.eligible(limited, Shown(1, now - 3_600_000L), false, now))
    assertFalse(InAppRules.eligible(limited, Shown(2, 0), false, now))
    assertFalse(InAppRules.eligible(msg("d", ""","start_at":"2030-01-01T00:00:00Z""""), null, false, now))
    assertFalse(InAppRules.eligible(msg("e", ""","end_at":"2020-01-01T00:00:00Z""""), null, false, now))
  }

  @Test
  fun picksTheHighestPriorityThatMayShow() {
    val list = listOf(msg("low", ""","priority":1"""), msg("high", ""","priority":9"""), msg("ev", ""","priority":50,"trigger":{"type":"event","event":"x"}"""))
    val start = { m: InAppMessage -> m.triggerType == "session_start" }
    assertEquals("high", InAppRules.pick(list, start, { null }, emptySet(), now)?.id)
    assertEquals("low", InAppRules.pick(list, start, { if (it == "high") Shown(1, now) else null }, emptySet(), now)?.id)
    assertEquals("ev", InAppRules.pick(list, { it.triggerEvent == "x" }, { null }, emptySet(), now)?.id)
  }

  @Test
  fun deepLinks() {
    assertTrue(InAppRules.safeDeepLink("shop://sale"))
    assertTrue(InAppRules.safeDeepLink("https://shop.example"))
    assertFalse(InAppRules.safeDeepLink("javascript:alert(1)"))
    assertFalse(InAppRules.safeDeepLink("intent:#Intent;end".replace("intent", "file")))
    assertFalse(InAppRules.safeDeepLink("content://x"))
    assertFalse(InAppRules.safeDeepLink(""))
  }
}
