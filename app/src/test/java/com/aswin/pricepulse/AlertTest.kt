package com.aswin.pricepulse

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AlertTest {
    private val item = Item(1, "u", "AMAZON", "Whey", null, 1000.0, null, 1000.0, 900.0, listOf(0L to 1000.0), 0, false)
    private val all = mapOf("drop" to true, "rise" to true, "sig" to true, "target" to true)
    private val dropOnly = mapOf("drop" to true, "rise" to false, "sig" to false, "target" to false)

    @Test fun priority() {
        assertEquals("🎯 Target hit: Whey", Tracker.alertTitle(item, 890.0, all))      // target beats everything
        assertEquals("↓ 6% change: Whey", Tracker.alertTitle(item, 940.0, all))        // >=5% is "significant"
        assertEquals("↓ 2% drop: Whey", Tracker.alertTitle(item, 980.0, all))
        assertEquals("↑ 0.5% increase: Whey", Tracker.alertTitle(item, 1005.0, all))
    }

    @Test fun ignoresTinyDrops() {
        assertNull(Tracker.alertTitle(item, 995.0, dropOnly))
        assertEquals("↓ 1% drop: Whey", Tracker.alertTitle(item, 990.0, dropOnly))
        assertEquals("🎯 Target hit: Whey", Tracker.alertTitle(item.copy(price = 901.0), 900.0, all)) // target still wins
    }

    @Test fun changeNeedsTwoMatchingReads() {
        fun s(p: Double) = Snapshot("Whey", p, null, null)
        assertEquals(800.0, Tracker.settle(1000.0, s(800.0), s(800.0))?.price)
        assertEquals(1000.0, Tracker.settle(1000.0, s(800.0), s(1000.0))?.price) // glitch, old price stands
        assertNull(Tracker.settle(1000.0, s(800.0), s(700.0)))
        assertNull(Tracker.settle(1000.0, s(800.0), null))
    }

    @Test fun respectsToggles() {
        assertEquals("↓ 11% drop: Whey", Tracker.alertTitle(item, 890.0, dropOnly))     // target off -> plain drop
        assertNull(Tracker.alertTitle(item, 1100.0, dropOnly))                          // rises silent by default
        assertNull(Tracker.alertTitle(item.copy(price = 880.0), 870.0, mapOf("target" to true))) // already below target: no repeat
    }
}
