package com.mom.bus.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object Geo {
    private const val EARTH_RADIUS = 6371000.0

    fun distanceMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dPhi = Math.toRadians(lat2 - lat1)
        val dLambda = Math.toRadians(lng2 - lng1)
        val h = sin(dPhi / 2) * sin(dPhi / 2) + cos(phi1) * cos(phi2) * sin(dLambda / 2) * sin(dLambda / 2)
        return 2 * EARTH_RADIUS * asin(sqrt(h))
    }

    /** Position in metres on a flat chart centred on [lat0]; good enough within a few kilometres. */
    fun toMeters(lat: Double, lng: Double, lat0: Double): Pair<Double, Double> = Pair(
        Math.toRadians(lng) * EARTH_RADIUS * cos(Math.toRadians(lat0)),
        Math.toRadians(lat) * EARTH_RADIUS,
    )

    // ---- coordinate grids ------------------------------------------------------------------
    // A phone reports where it is on the GPS grid (WGS-84). The bus interface reports its stops and
    // vehicles on the grid of the Chinese map apps (GCJ-02). The two differ by several hundred
    // metres, so a phone's position has to be moved onto the map grid before it is compared with
    // stops. Measured on 2026-12-22 against OpenStreetMap: the stops given as they are lie 75 m
    // from the nearest road on average, moved onto the GPS grid they lie 11 m from it.
    private const val GRID_A = 6378245.0
    private const val GRID_EE = 0.00669342162296594323

    /** A position on the map grid: [lat] and [lng]. */
    data class GridPoint(val lat: Double, val lng: Double)

    /**
     * Moves a GPS position (WGS-84) onto the grid of the Chinese map apps (GCJ-02), which is what
     * the bus interface gives its stops and vehicles in. Outside China both grids agree.
     */
    fun toMapGrid(lat: Double, lng: Double): GridPoint {
        if (lng < 72.004 || lng > 137.8347 || lat < 0.8293 || lat > 55.8271) return GridPoint(lat, lng)
        var dLat = bendLat(lng - 105.0, lat - 35.0)
        var dLng = bendLng(lng - 105.0, lat - 35.0)
        val radLat = Math.toRadians(lat)
        var magic = sin(radLat)
        magic = 1 - GRID_EE * magic * magic
        val sqrtMagic = sqrt(magic)
        dLat = (dLat * 180.0) / ((GRID_A * (1 - GRID_EE)) / (magic * sqrtMagic) * PI)
        dLng = (dLng * 180.0) / (GRID_A / sqrtMagic * cos(radLat) * PI)
        return GridPoint(lat + dLat, lng + dLng)
    }

    private fun bendLat(x: Double, y: Double): Double {
        var ret = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * sin(y * PI) + 40.0 * sin(y / 3.0 * PI)) * 2.0 / 3.0
        ret += (160.0 * sin(y / 12.0 * PI) + 320 * sin(y * PI / 30.0)) * 2.0 / 3.0
        return ret
    }

    private fun bendLng(x: Double, y: Double): Double {
        var ret = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * sqrt(abs(x))
        ret += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        ret += (20.0 * sin(x * PI) + 40.0 * sin(x / 3.0 * PI)) * 2.0 / 3.0
        ret += (150.0 * sin(x / 12.0 * PI) + 300.0 * sin(x / 30.0 * PI)) * 2.0 / 3.0
        return ret
    }
}
