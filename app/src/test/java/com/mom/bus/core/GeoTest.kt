package com.mom.bus.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class GeoTest {
    private val route = Route(BusJson.parse(javaClass.getResource("/route-102.json")!!.readText()).stops, isLoop = true)

    /** A home by the line. Its position as the map apps show it, and as a phone reports it there. */
    private val homeOnTheMapGrid = Geo.GridPoint(27.814924, 114.903373)
    private val homeOnGps = Geo.GridPoint(27.818387, 114.898534)

    @Test
    fun `a GPS position is moved onto the map grid as the reference algorithm moves it`() {
        // A public reference example. Without the first group of the longitude term, which many
        // copies of the algorithm lose, the result is 8.8 m too far west.
        val moved = Geo.toMapGrid(31.1774276, 121.5272106)
        assertEquals(31.17530398364597, moved.lat, 1e-9)
        assertEquals(121.531541859215, moved.lng, 1e-9)
    }

    @Test
    fun `outside China both grids agree`() {
        val point = Geo.toMapGrid(51.5, -0.12)
        assertEquals(51.5, point.lat, 0.0)
        assertEquals(-0.12, point.lng, 0.0)
    }

    @Test
    fun `what the phone reports at the home is the home on the map grid`() {
        // The two grids are 612 m apart here; moving the position must land it on the home itself.
        assertEquals(612.0, Geo.distanceMeters(homeOnGps.lat, homeOnGps.lng, homeOnTheMapGrid.lat, homeOnTheMapGrid.lng), 1.0)
        val moved = Geo.toMapGrid(homeOnGps.lat, homeOnGps.lng)
        assertEquals(homeOnTheMapGrid.lat, moved.lat, 0.00002)
        assertEquals(homeOnTheMapGrid.lng, moved.lng, 0.00002)
    }

    @Test
    fun `at the home the nearest stop is 长林路口 for both directions`() {
        val moved = Geo.toMapGrid(homeOnGps.lat, homeOnGps.lng)
        val towardsYuanhe = route.nearestStop(moved.lat, moved.lng, 1..25)!!
        val towardsKaiguang = route.nearestStop(moved.lat, moved.lng, 26..49)!!
        assertEquals(9, towardsYuanhe.first.order)
        assertEquals("长林路口", towardsYuanhe.first.name)
        assertEquals(41, towardsKaiguang.first.order)
        assertEquals("长林路口", towardsKaiguang.first.name)
        assertEquals(201.0, towardsYuanhe.second, 2.0)
        assertEquals(106.0, towardsKaiguang.second, 2.0)
    }

    /** How far the stop with this order is from the home's position as the phone reports it. */
    private fun metresFromHome(order: Int): Double {
        val stop = route.stop(order)!!
        return Geo.distanceMeters(homeOnGps.lat, homeOnGps.lng, stop.lat, stop.lng)
    }

    @Test
    fun `without the move the home fell between the wrong stops, as the family saw on version 2`() {
        // The position, 612 m off the map grid, is taken for a place by 江工二校 and 三粮库...
        assertEquals(8, route.nearestStop(homeOnGps.lat, homeOnGps.lng, 1..25)!!.first.order)
        assertEquals(42, route.nearestStop(homeOnGps.lat, homeOnGps.lng, 26..49)!!.first.order)
        // ... which lie within a few metres of each other's distance, so the named stop jumped
        // between the two from one fix to the next.
        assertTrue(abs(metresFromHome(7) - metresFromHome(8)) < 15.0)
        assertTrue(abs(metresFromHome(42) - metresFromHome(43)) < 40.0)
        // 长林路口, really the nearest, was more than 150 m behind them.
        assertTrue(metresFromHome(9) - metresFromHome(8) > 150.0)
        assertTrue(metresFromHome(41) - metresFromHome(42) > 150.0)
    }
}
