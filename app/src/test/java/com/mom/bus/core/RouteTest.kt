package com.mom.bus.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Against a real answer of the interface for route 102, recorded on 2026-12-22 around 17:00. */
class RouteTest {
    private val snapshot = BusJson.parse(javaClass.getResource("/route-102.json")!!.readText())
    private val route = Route(snapshot.stops, isLoop = true)

    private fun stop(order: Int): Stop = route.stops.first { it.order == order }

    private fun bus(id: String): Bus = snapshot.buses.first { it.id == id }

    @Test
    fun `the loop is about 27 kilometres long`() {
        assertEquals(26_630.0, route.length, 100.0)
        assertEquals(49, route.stops.size)
        assertEquals(48, route.callingStops.size)
    }

    @Test
    fun `each direction has its own stop of the same name`() {
        // 三粮库 is served as order 7 towards 袁河 and as order 43 towards 凯光, on the other side of the road.
        val outbound = stop(7)
        assertEquals(7, route.nearestStop(outbound.lat, outbound.lng + 0.0001, 1..25)!!.first.order)
        assertEquals(43, route.nearestStop(outbound.lat, outbound.lng + 0.0001, 26..49)!!.first.order)
        assertNull(route.nearestStop(outbound.lat, outbound.lng, IntRange.EMPTY))
    }

    @Test
    fun `a vehicle announcing the stop ahead of it is placed where it is`() {
        // 009631 announced order 3 but stood right at order 4.
        val placement = route.place(bus("009631"), 300.0)!!
        assertEquals(4, placement.stop.order)
        assertFalse(placement.undecided)
        assertTrue(placement.offRoute < 100.0)
        assertEquals(route.metresOf(4), placement.metres, 60.0)
    }

    @Test
    fun `a vehicle announcing the stop it has left is placed where it is`() {
        // 009235 announced order 17 but stood at order 18.
        assertEquals(18, route.place(bus("009235"), 300.0)!!.stop.order)
    }

    @Test
    fun `the announced stop tells the side of the loop`() {
        // 恒大城 is order 6 and order 44; the stop 5 / 45 pair is 23 m from 009657, which announced 44.
        val placement = route.place(bus("009657"), 300.0)!!
        assertEquals(45, placement.stop.order)
        assertFalse(placement.undecided)
        assertEquals(33, route.place(bus("009139"), 300.0)!!.stop.order)
    }

    @Test
    fun `vehicles parked away from the line are not on it`() {
        // 009553 and 009635 stood together in what looks like a garage, 375 m from the line.
        assertNull(route.place(bus("009553"), 300.0))
        assertNull(route.place(bus("009635"), 300.0))
        assertNull(route.place(Bus("nowhere", 0.0, 0.0, 1, "1"), 300.0))
    }

    @Test
    fun `vehicles waiting at the first stop are at either end of the loop`() {
        for (id in listOf("009632", "009538")) {
            val placement = route.place(bus(id), 300.0)!!
            assertEquals("溪城", placement.stop.name)
            assertTrue(placement.metres < 300.0 || placement.metres > route.length - 300.0)
        }
    }

    @Test
    fun `a stale announcement at a stop served twice leaves the side undecided`() {
        val placement = route.place(Bus("x", stop(43).lat, stop(43).lng, 1, "1"), 300.0)!!
        assertEquals("三粮库", placement.stop.name)
        assertTrue(placement.undecided)
    }

    @Test
    fun `stops ahead go round the loop`() {
        assertEquals(1, route.hops(43, 44))
        assertEquals(0, route.hops(1, 49))
        assertEquals(1, route.hops(48, 1))
        assertEquals(11, route.hops(43, 6))
        assertEquals(route.length - route.metresOf(43), route.metresAhead(1, route.metresOf(43)), 1.0)
    }
}
