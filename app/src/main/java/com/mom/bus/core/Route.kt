package com.mom.bus.core

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** Where a vehicle is on the route. */
data class Placement(
    val stop: Stop,
    /** Metres from the first stop, measured along the stop-to-stop line. */
    val metres: Double,
    /** Metres between the reported position and that line. */
    val offRoute: Double,
    /** The stop is served from both sides of a loop and the vehicle's side is unknown. */
    val undecided: Boolean,
)

/**
 * The ordered stops of a line and the geometry made from them.
 * For a loop line the last stop is the first again and the vehicles keep going round.
 */
class Route(val stops: List<Stop>, val isLoop: Boolean) {
    init {
        require(stops.isNotEmpty()) { "a route needs at least one stop" }
    }

    private val count = stops.size
    private val cumulative = DoubleArray(count)
    private val indexOf = HashMap<Int, Int>(count)

    /** Metres once along the line: back to the first stop for a loop, to the last stop otherwise. */
    val length: Double

    /** The stops a vehicle calls at in one round; a loop's last stop is its first, so it is left out. */
    val callingStops: List<Stop>

    /** The stretches between one stop and the next; on a loop the last of them leads back to the first stop. */
    val segmentCount: Int

    init {
        stops.forEachIndexed { index, stop -> indexOf.putIfAbsent(stop.order, index) }
        for (i in 1 until count) {
            cumulative[i] = cumulative[i - 1] + Geo.distanceMeters(
                stops[i - 1].lat, stops[i - 1].lng, stops[i].lat, stops[i].lng,
            )
        }
        length = cumulative[count - 1]
        callingStops = if (isLoop) stops.dropLast(1) else stops
        segmentCount = count - 1
    }

    fun stop(order: Int): Stop? = indexOf[order]?.let { stops[it] }

    /** Position of the stop with this order in [stops]; null when the line has no such stop. */
    fun indexOf(order: Int): Int? = indexOf[order]

    /** Metres from the first stop to the stop with this order; 0 when the line has no such stop. */
    fun metresOf(order: Int): Double = indexOf[order]?.let { cumulative[it] } ?: 0.0

    /** Metres a vehicle at [metres] still travels before reaching the stop with this order. */
    fun metresAhead(order: Int, from: Double): Double {
        val gap = metresOf(order) - from
        return if (gap < 0 && isLoop) gap + length else gap
    }

    /** The segment a vehicle at [metres] is on. */
    fun segmentAt(metres: Double): Int {
        var index = 0
        while (index < segmentCount - 1 && cumulative[index + 1] <= metres) index++
        return index
    }

    fun segmentLength(index: Int): Double = cumulative[index + 1] - cumulative[index]

    /** How much of segment [index] a vehicle at [metres] has covered, from 0 to 1. */
    fun segmentFraction(metres: Double, index: Int): Double =
        ((metres - cumulative[index]) / segmentLength(index)).coerceIn(0.0, 1.0)

    /** The closest stop whose order is in [orders], with the distance to it; null when none is. */
    fun nearestStop(lat: Double, lng: Double, orders: IntRange): Pair<Stop, Double>? {
        var best: Stop? = null
        var bestDistance = Double.MAX_VALUE
        for (stop in stops) {
            if (stop.order !in orders) continue
            val distance = Geo.distanceMeters(lat, lng, stop.lat, stop.lng)
            if (distance < bestDistance) {
                bestDistance = distance
                best = stop
            }
        }
        return best?.let { Pair(it, bestDistance) }
    }

    /**
     * Puts a vehicle on the line.
     *
     * Its announced stop alone is not trusted: it may be a stop behind, or stale. The closest stop wins
     * unless another close stop fits the announced one. A loop line serves half of its stops from both
     * sides of the road; when nothing tells the sides apart the placement is marked [Placement.undecided].
     * Returns null for a vehicle that is not on the line at all.
     */
    fun place(bus: Bus, offRouteMeters: Double): Placement? {
        val distances = DoubleArray(count) { Geo.distanceMeters(bus.lat, bus.lng, stops[it].lat, stops[it].lng) }
        val nearestIndex = distances.indices.minByOrNull { distances[it] } ?: return null
        val nearestDistance = distances[nearestIndex]
        val near = distances.indices.filter { distances[it] <= max(nearestDistance + NEAR_METERS, nearestDistance * NEAR_FACTOR) }
        val agreeing = if (bus.order in 1..count) near.filter { isAround(stops[it].order, bus.order) } else emptyList()
        val chosen = if (agreeing.isNotEmpty()) agreeing.minByOrNull { distances[it] }!! else nearestIndex
        val undecided = agreeing.isEmpty() &&
            near.any { it != nearestIndex && stops[it].name == stops[nearestIndex].name }

        // The straight line between neighbouring stops stands in for the road. The vehicle is dropped
        // onto those lines next to the chosen stop, which gives the distance it has covered.
        val lat0 = stops[chosen].lat
        val (bx, by) = Geo.toMeters(bus.lat, bus.lng, lat0)
        var along = cumulative[chosen]
        var off = Double.MAX_VALUE
        for (from in max(0, chosen - WINDOW_STOPS) until min(count - 1, chosen + WINDOW_STOPS)) {
            val to = from + 1
            val (ax, ay) = Geo.toMeters(stops[from].lat, stops[from].lng, lat0)
            val (cx, cy) = Geo.toMeters(stops[to].lat, stops[to].lng, lat0)
            val dx = cx - ax
            val dy = cy - ay
            val lengthSq = dx * dx + dy * dy
            if (lengthSq == 0.0) continue
            val t = (((bx - ax) * dx + (by - ay) * dy) / lengthSq).coerceIn(0.0, 1.0)
            val candidate = hypot(bx - (ax + t * dx), by - (ay + t * dy))
            if (candidate < off) {
                off = candidate
                along = cumulative[from] + t * (cumulative[to] - cumulative[from])
            }
        }
        if (off > offRouteMeters) return null
        return Placement(stops[chosen], along, off, undecided)
    }

    /** Whether [located] is the announced stop itself, just before it, or one or two stops past it. */
    private fun isAround(located: Int, announced: Int): Boolean =
        if (isLoop) hops(announced, located) <= BEHIND_STOPS || hops(located, announced) <= AHEAD_STOPS
        else abs(located - announced) <= BEHIND_STOPS

    /** Stops passed from [fromOrder] to [toOrder], going round when the line is a loop. */
    fun hops(fromOrder: Int, toOrder: Int): Int {
        val span = count - 1
        return (((toOrder - 1) % span) - ((fromOrder - 1) % span) + span) % span
    }

    private companion object {
        const val NEAR_METERS = 150.0
        const val NEAR_FACTOR = 1.5
        const val WINDOW_STOPS = 3
        /** The announced stop may be this far behind the vehicle. */
        const val BEHIND_STOPS = 2
        /** ... or this far ahead of it. */
        const val AHEAD_STOPS = 1
    }
}
