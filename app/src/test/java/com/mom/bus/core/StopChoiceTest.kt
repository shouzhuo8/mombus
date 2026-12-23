package com.mom.bus.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.fail
import org.junit.Test

/** Fixes come from the home by the line and its neighbourhood, as a phone reports them there. */
class StopChoiceTest {
    private val route = Route(BusJson.parse(javaClass.getResource("/route-102.json")!!.readText()).stops, isLoop = true)
    private val towardsYuanhe = direction(1..25, defaultStop = 9)
    private val towardsKaiguang = direction(26..49, defaultStop = 41)

    private fun direction(orders: IntRange, defaultStop: Int) = Direction(
        key = "d", name = "d", color = 0, emoji = "", iconUrl = "", apiDirection = "0",
        firstOrder = orders.first, lastOrder = orders.last, defaultStop = defaultStop,
    )

    private fun pick(direction: Direction, lat: Double?, lng: Double?, accuracy: Double?) =
        StopChoice.pick(route, direction, lat, lng, accuracy)

    // Latitude and longitude on the GPS grid.
    private val home = 27.818387 to 114.898534
    private val homeWest250 = 27.818386 to 114.895995      // a fix 250 m west of home, by 江工二校
    private val homeEast150 = 27.818387 to 114.900058
    private val atSanliangku = 27.819831 to 114.888860     // the 三粮库 stop, order 7
    private val farAway = 22.527598 to 113.948638          // another town

    @Test
    fun `a sharp fix at home names 长林路口 for both directions and tells how far`() {
        assertEquals(9, pick(towardsYuanhe, home.first, home.second, 10.0).first.order)
        assertEquals(201, pick(towardsYuanhe, home.first, home.second, 10.0).second)
        assertEquals(41, pick(towardsKaiguang, home.first, home.second, 10.0).first.order)
        assertEquals(106, pick(towardsKaiguang, home.first, home.second, 10.0).second)
    }

    @Test
    fun `how far is told only while the fix is narrow enough to say`() {
        assertEquals(201, pick(towardsYuanhe, home.first, home.second, 120.0).second)
        assertNull(pick(towardsYuanhe, home.first, home.second, 200.0).second)
    }

    @Test
    fun `a rough fix near home names 长林路口 rather than the next street's stop`() {
        // The fix is 250 m out, towards 江工二校: with a sharp fix that would be the nearest stop...
        assertEquals(8, pick(towardsYuanhe, homeWest250.first, homeWest250.second, 60.0).first.order)
        // ... but 150 m wide it cannot tell, so the default stop is kept and no distance is told.
        val rough = pick(towardsYuanhe, homeWest250.first, homeWest250.second, 150.0)
        assertEquals(9, rough.first.order)
        assertEquals("长林路口", rough.first.name)
        assertNull(rough.second)
        assertEquals(9, pick(towardsYuanhe, homeEast150.first, homeEast150.second, 150.0).first.order)
    }

    @Test
    fun `a rough fix by another stop still names that stop when it is clearly the nearest`() {
        assertEquals(7, pick(towardsYuanhe, atSanliangku.first, atSanliangku.second, 120.0).first.order)
        assertEquals("三粮库", pick(towardsYuanhe, atSanliangku.first, atSanliangku.second, 120.0).first.name)
        assertNull(pick(towardsYuanhe, atSanliangku.first, atSanliangku.second, 120.0).second)
    }

    @Test
    fun `without a usable position the default stop is named and no distance`() {
        val cases: List<Triple<Double?, Double?, Double?>> = listOf(
            Triple(null, null, null),
            Triple(home.first, home.second, 900.0),        // too rough
            Triple(farAway.first, farAway.second, 10.0),   // another town
        )
        for ((lat, lng, accuracy) in cases) {
            assertEquals(9, pick(towardsYuanhe, lat, lng, accuracy).first.order)
            assertNull(pick(towardsYuanhe, lat, lng, accuracy).second)
            assertEquals(41, pick(towardsKaiguang, lat, lng, accuracy).first.order)
        }
    }

    @Test
    fun `a direction without a default stop needs a usable position`() {
        val plain = direction(1..25, defaultStop = 0)
        try {
            pick(plain, null, null, null)
            fail("nothing can be named without a position")
        } catch (expected: StopChoice.NoStop) {
            // as it should be
        }
        assertEquals(7, pick(plain, atSanliangku.first, atSanliangku.second, 10.0).first.order)
    }
}
