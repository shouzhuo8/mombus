package com.mom.bus.core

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
}
