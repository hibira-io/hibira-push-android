package io.hibira.push.engage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackTest {
  @Test
  fun eventNames() {
    assertTrue(Engage.validEventName("purchase"))
    assertTrue(Engage.validEventName("cart:checkout-1.2_x"))
    assertFalse(Engage.validEventName(""))
    assertFalse(Engage.validEventName("no spaces"))
    assertFalse(Engage.validEventName("a".repeat(65)))
  }

  @Test
  fun body() {
    val b = Engage.trackBody("fcm-1", "purchase")
    assertEquals("track", b.getString("event"))
    assertEquals("purchase", b.getString("name"))
    assertEquals("fcm-1", b.getString("deviceId"))
  }
}
