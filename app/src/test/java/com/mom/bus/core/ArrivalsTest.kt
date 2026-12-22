package com.mom.bus.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArrivalsTest {
    private val snapshot = BusJson.parse(javaClass.getResource("/route-102.json")!!.readText())
    private val route = Route(snapshot.stops, isLoop = true)
    private val params = EtaParams(speedKmh = 18.0, layoverMinutes = 6.0, offRouteMeters = 300.0, lookAheadMinutes = 120)

    private fun stop(order: Int): Stop = route.stops.first { it.order == order }

    private fun bus(id: String): Bus = snapshot.buses.first { it.id == id }

    private fun compute(target: Int, vehicles: List<Bus> = snapshot.buses, settings: EtaParams = params): List<Arrival> =
        Arrivals.compute(route, stop(target), vehicles, settings)

    @Test
    fun `the vehicle on its way comes first with its stops and the one it reaches next`() {
        val first = compute(10).first()
        assertEquals("009631", first.bus.id)
        assertEquals(6, first.remainingStops)
        assertEquals("天麓广场", first.nextStop)
        // About 3.1 km behind the stop at 18 km/h.
        assertEquals(10.4, first.minutes, 0.6)
        assertEquals(first.metres, first.minutes * 300.0, 1.0)
        assertFalse(first.fromTerminus)
        assertFalse(first.atStop)
    }

    @Test
    fun `arrivals are listed nearest first and parked vehicles are left out`() {
        val arrivals = compute(10)
        assertTrue(arrivals.zipWithNext().all { (a, b) -> a.minutes <= b.minutes })
        val ids = arrivals.map { it.bus.id }
        assertFalse(ids.contains("009553"))
        assertFalse(ids.contains("009635"))
        assertEquals(ids.size, ids.toSet().size)
    }

    @Test
    fun `a vehicle waiting at the first stop is assumed to have half its wait left`() {
        for (id in listOf("009632", "009538")) {
            val arrival = compute(10).first { it.bus.id == id }
            assertTrue(arrival.atTerminus)
            assertTrue(arrival.fromTerminus)
            assertTrue(arrival.remainingStops in 9..10)
            // 7.27 km at 18 km/h is 24 minutes, plus half of a 6 minute wait.
            assertEquals(27.2, arrival.minutes, 1.0)
        }
    }

    @Test
    fun `a vehicle past the stop has to go round by the first stop`() {
        val arrivals = Arrivals.compute(route, stop(3), snapshot.buses, params)
        // 009657 stood at order 45: 7.7 km on, so 26 minutes of driving and the 6 minute wait.
        val far = arrivals.first { it.bus.id == "009657" }
        assertTrue(far.fromTerminus)
        assertFalse(far.atTerminus)
        assertEquals(route.length - route.metresOf(45) + route.metresOf(3), far.metres, 200.0)
        assertEquals(31.7, far.minutes, 1.5)
        // 009631 stood at order 4, just past order 3: nearly the whole loop plus the wait.
        val justPast = arrivals.first { it.bus.id == "009631" }
        assertTrue(justPast.fromTerminus)
        assertEquals(route.length - route.metresOf(4) + route.metresOf(3), justPast.metres, 60.0)
        assertEquals(justPast.metres / 300.0 + 6.0, justPast.minutes, 0.1)
    }

    @Test
    fun `a vehicle standing at the stop has arrived`() {
        val arrival = compute(4).first { it.bus.id == "009631" }
        assertTrue(arrival.atStop)
        assertEquals(0, arrival.remainingStops)
        assertEquals(0.0, arrival.minutes, 0.0)
        assertEquals("仙女湖区政务中心", arrival.nextStop)
    }

    @Test
    fun `no vehicles means no arrivals`() {
        assertTrue(compute(10, emptyList()).isEmpty())
        assertTrue(compute(10, listOf(Bus("garage", 27.810556, 114.897756, 1, "1"))).isEmpty())
    }

    @Test
    fun `vehicles further away than the look-ahead are not listed`() {
        val arrivals = compute(10, settings = params.copy(lookAheadMinutes = 30))
        assertEquals(listOf("009631", "009632", "009538").toSet(), arrivals.map { it.bus.id }.toSet())
        assertTrue(arrivals.all { it.minutes <= 30.0 })
    }

    @Test
    fun `recorded times for the stretches of the line are used when there are any`() {
        // Every stretch takes a minute: the vehicle at stop 4 needs the stretches up to stop 10.
        val timed = params.copy(segmentSeconds = { 60.0 })
        val first = Arrivals.compute(route, stop(10), snapshot.buses, timed).first()
        assertEquals("009631", first.bus.id)
        assertTrue(first.minutes.toString(), first.minutes in 5.5..6.5)
        // A vehicle waiting at the first stop: nine stretches and half the wait.
        val waiting = Arrivals.compute(route, stop(10), snapshot.buses, timed).first { it.bus.id == "009632" }
        assertEquals(12.0, waiting.minutes, 0.6)
    }

    @Test
    fun `a stretch nothing was recorded about is taken at the plain speed`() {
        val plain = compute(10).first { it.bus.id == "009631" }.minutes
        // Only stretch 3 (仙女湖区政务中心 to 天麓广场, 750 m) is recorded, as 5 minutes instead of 2.5.
        val timed = params.copy(segmentSeconds = { if (it == 3) 300.0 else 0.0 })
        val mixed = Arrivals.compute(route, stop(10), snapshot.buses, timed).first { it.bus.id == "009631" }.minutes
        assertEquals(plain + 2.5, mixed, 0.3)
        val slow = Arrivals.compute(route, stop(10), snapshot.buses, params.copy(segmentSeconds = { 300.0 })).first().minutes
        assertTrue(slow > plain * 2.0)
    }

    @Test
    fun `a vehicle past the stop is given every stretch still ahead of it`() {
        val timed = params.copy(segmentSeconds = { 30.0 })
        val arrival = Arrivals.compute(route, stop(3), listOf(bus("009235")), timed).single()
        // From stop 18 back round to stop 3 are 33 stretches of half a minute, then the wait at the first stop.
        assertEquals(16.5, arrival.minutes - 6.0, 0.6)
    }

    @Test
    fun `the server's correction stretches the driving time, not the wait at the first stop`() {
        val timed = params.copy(segmentSeconds = { 60.0 })
        val plain = Arrivals.compute(route, stop(10), listOf(bus("009631")), timed).first().minutes
        assertEquals(plain * 1.2, Arrivals.compute(route, stop(10), listOf(bus("009631")), timed.copy(correction = 1.2)).first().minutes, 0.01)
        // Nine stretches of a minute, a fifth longer, then the uncorrected half of the 6 minute wait.
        val waiting = Arrivals.compute(route, stop(10), listOf(bus("009632")), timed.copy(correction = 1.2)).single()
        assertEquals(9.0 * 1.2 + 3.0, waiting.minutes, 0.3)
    }

    @Test
    fun `on a line that is no loop a vehicle past the stop does not come back`() {
        val straight = Route(snapshot.stops.dropLast(1), isLoop = false)
        val arrivals = Arrivals.compute(straight, stop(10), snapshot.buses, params)
        assertEquals("009631", arrivals.first().bus.id)
        assertEquals(listOf("009631", "009632", "009538").toSet(), arrivals.map { it.bus.id }.toSet())
        assertTrue(Arrivals.compute(straight, stop(4), listOf(bus("009235")), params).isEmpty())
    }
}
