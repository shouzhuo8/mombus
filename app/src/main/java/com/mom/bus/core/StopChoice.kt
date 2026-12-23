package com.mom.bus.core

import kotlin.math.roundToInt

/**
 * Which stop of a direction to board at, from where the phone says it is.
 *
 * Three things make a phone's position hard to use indoors, where the app is asked for at home:
 * the phone reports on the GPS grid while the stops are on the grid of the Chinese map apps, the
 * position is often a hundred metres or more out, and the stops of the line are a few hundred
 * metres apart. So the position is moved onto the stops' grid first; then, when the fix is too
 * rough to tell the nearest stop from the direction's default stop, the default stop is named.
 */
object StopChoice {
    /** A fix at least this narrow is taken for what it says. */
    const val SHARP_METERS = 60.0

    /** How far away the stop is said to be only up to this width of the fix. */
    const val TELL_DISTANCE_METERS = 150.0

    /** A wider fix than this is of no use at all. */
    const val MAX_ERROR_METERS = 800.0

    /** Further than this from every stop of the direction is not by the line. */
    const val MAX_STOP_METERS = 2000.0

    /** How many times the width of a rough fix the nearest stop must be closer than the default one. */
    private const val CLEARLY_CLOSER = 2.0

    class NoStop(message: String) : Exception(message)

    /**
     * The stop to board at, with how many metres away it is when that can be said (null otherwise).
     *
     * [lat], [lng] and [accuracy] are what the phone reported, latitude and longitude on the GPS
     * grid and accuracy in metres; null when there is no position. Without a usable position the
     * direction's default stop is named; a direction that names none cannot be answered then.
     */
    fun pick(route: Route, direction: Direction, lat: Double?, lng: Double?, accuracy: Double?): Pair<Stop, Int?> {
        val range = direction.firstOrder..direction.lastOrder
        val default = if (direction.defaultStop in range) route.stop(direction.defaultStop) else null
        if (lat != null && lng != null && accuracy != null && accuracy <= MAX_ERROR_METERS) {
            val position = Geo.toMapGrid(lat, lng)
            val nearest = route.nearestStop(position.lat, position.lng, range)
            if (nearest != null && nearest.second <= MAX_STOP_METERS) {
                val sharp = accuracy <= SHARP_METERS
                val told = if (accuracy <= TELL_DISTANCE_METERS) nearest.second.roundToInt() else null
                if (sharp || default == null || nearest.first.order == default.order) return nearest.first to told
                // A rough fix: the nearest stop is kept only when it is clearly closer than the default one.
                val toDefault = Geo.distanceMeters(position.lat, position.lng, default.lat, default.lng)
                return if (nearest.second + CLEARLY_CLOSER * accuracy < toDefault) nearest.first to null else default to null
            }
        }
        return default?.let { it to null }
            ?: throw NoStop("the position is of no use and direction ${direction.key} names no default stop")
    }
}
