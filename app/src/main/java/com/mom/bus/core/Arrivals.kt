package com.mom.bus.core

import kotlin.math.abs

data class Arrival(
    val bus: Bus,
    /** Stops still to pass before reaching the target, the target included; 0 when the vehicle is at it. */
    val remainingStops: Int,
    /** Metres still to travel before reaching the target. */
    val metres: Double,
    val minutes: Double,
    /** The vehicle is at the target stop right now. */
    val atStop: Boolean,
    /** The vehicle first stands at the first stop before it comes. */
    val fromTerminus: Boolean,
    /** The vehicle is standing at the first stop right now. */
    val atTerminus: Boolean,
    /** Name of the stop the vehicle reaches next. */
    val nextStop: String,
)

/**
 * Estimates when vehicles reach a stop.
 *
 * The interface gives no arrival times, so they are worked out from where the vehicles are: the
 * recorded time of each stretch of the line still ahead of the vehicle, the rest of the stretch it
 * is on in proportion, plus the wait at the first stop of a loop when the vehicle still has to call
 * there. Where nothing was recorded about a stretch, its distance at a plain speed stands in.
 * Nearest first.
 */
object Arrivals {
    /** A vehicle this close to the stop, measured along the line, counts as being at it. */
    const val AT_STOP_METERS = 100.0
    private const val AT_TERMINUS_METERS = 250.0

    fun compute(route: Route, target: Stop, buses: List<Bus>, params: EtaParams): List<Arrival> {
        val found = ArrayList<Arrival>()
        val targetIndex = route.indexOf(target.order) ?: return found
        for (bus in buses) {
            val placement = route.place(bus, params.offRouteMeters) ?: continue
            if (placement.undecided) continue
            val targetMetres = route.metresOf(target.order)
            val atStop: Boolean
            var passesTerminus = false
            if (route.isLoop) {
                val distance = positiveModulo(targetMetres - placement.metres, route.length)
                atStop = distance <= AT_STOP_METERS || distance >= route.length - AT_STOP_METERS
                // Past the target, a vehicle only comes back by way of the first stop.
                passesTerminus = !atStop && placement.metres > targetMetres
            } else {
                val signed = targetMetres - placement.metres
                if (signed < -AT_STOP_METERS) continue
                atStop = abs(signed) <= AT_STOP_METERS
            }
            val ahead = if (atStop) 0.0 else route.metresAhead(target.order, placement.metres)
            val atTerminus = route.isLoop && !atStop &&
                (placement.metres <= AT_TERMINUS_METERS || placement.metres >= route.length - AT_TERMINUS_METERS)

            var minutes = if (atStop) 0.0 else travelMinutes(route, placement.metres, targetIndex, params)
            if (passesTerminus) minutes += params.layoverMinutes
            else if (atTerminus) minutes += params.layoverMinutes / 2

            // Count the stops up to the target and take the first of them as the one reached next.
            var remainingStops = 0
            var nextStop = target.name
            if (!atStop) {
                var nearest = Double.MAX_VALUE
                for (stop in route.callingStops) {
                    val offset = route.metresAhead(stop.order, placement.metres)
                    if (offset > 0.0 && offset <= ahead + 0.5) {
                        remainingStops++
                        if (offset < nearest) {
                            nearest = offset
                            nextStop = stop.name
                        }
                    }
                }
            }
            found.add(
                Arrival(
                    bus = bus,
                    remainingStops = remainingStops,
                    metres = ahead,
                    minutes = minutes,
                    atStop = atStop,
                    fromTerminus = passesTerminus || atTerminus,
                    atTerminus = atTerminus,
                    nextStop = nextStop,
                ),
            )
        }
        return found.filter { it.minutes <= params.lookAheadMinutes }.sortedBy { it.minutes }
    }

    /** Minutes a vehicle at [from] metres needs to reach the stop at [targetIndex]. */
    private fun travelMinutes(route: Route, from: Double, targetIndex: Int, params: EtaParams): Double {
        val segments = route.segmentCount
        if (segments == 0) return 0.0
        val recorded = params.segmentSeconds
        if (recorded == null) {
            return route.metresAhead(route.stops[targetIndex].order, from) / (params.speedKmh * 1000.0 / 60.0)
        }

        val start = route.segmentAt(from)
        var legs = if (route.isLoop) (targetIndex - start + segments) % segments else targetIndex - start
        if (legs <= 0) legs = if (route.isLoop) segments else return 0.0
        val metresPerSecond = params.speedKmh * 1000.0 / 3600.0
        var seconds = 0.0
        for (leg in 0 until legs) {
            val index = (start + leg) % segments
            var piece = recorded(index)
            if (piece <= 0.0) piece = route.segmentLength(index) / metresPerSecond
            if (leg == 0) piece *= 1.0 - route.segmentFraction(from, start)
            seconds += piece
        }
        return seconds / 60.0 * params.correction
    }

    private fun positiveModulo(value: Double, modulus: Double): Double {
        val result = value % modulus
        return if (result < 0) result + modulus else result
    }
}
