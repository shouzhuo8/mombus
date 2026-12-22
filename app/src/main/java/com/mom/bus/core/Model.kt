package com.mom.bus.core

import java.util.Calendar
import kotlin.math.roundToInt

/** A stop of a line. [order] is the 1-based position in the list the interface returns. */
data class Stop(val order: Int, val name: String, val lat: Double, val lng: Double)

/**
 * A vehicle as the interface reports it.
 * [order] is the stop the vehicle announces, which is the one it is heading to or has just left,
 * so it really is one or two stops around that.
 */
data class Bus(val id: String, val lat: Double, val lng: Double, val order: Int, val state: String)

data class Direction(
    val key: String,
    val name: String,
    val color: Int,
    val emoji: String,
    val iconUrl: String,
    /** Value for the interface's `direction` parameter. */
    val apiDirection: String,
    /** Stops served in this direction, as a range of orders, both ends included. */
    val firstOrder: Int,
    val lastOrder: Int,
    /** Stop to use when the position is unknown; 0 for none. */
    val defaultStop: Int,
)

data class LineConfig(
    val id: String,
    val cityId: String,
    val name: String,
    /** The line comes back to its first stop and vehicles keep going round. */
    val isLoop: Boolean,
    val directions: List<Direction>,
    /** What recorded traffic says about the line; tells nothing until there is any. */
    val model: EtaModel = EtaModel(),
)

data class EtaParams(
    /** Speed assumed for a stretch of the line nothing was recorded about. */
    val speedKmh: Double,
    /** How long a vehicle stands at the first stop before setting off again. */
    val layoverMinutes: Double,
    /** A vehicle further than this from the line is not in service (in its garage, say). */
    val offRouteMeters: Double,
    val lookAheadMinutes: Int,
    /** Seconds recorded for driving a segment of the line (stop i to stop i + 1); 0 or null for none. */
    val segmentSeconds: ((Int) -> Double)? = null,
    /** Factor the server's evaluation found the estimates of this cell to be off by; 1 for none. */
    val correction: Double = 1.0,
)

/** A named stretch of the day, such as the evening peak. [fromMinutes] and [toMinutes] count from midnight. */
data class Period(val key: String, val fromMinutes: Int, val toMinutes: Int)

/**
 * What recorded traffic says about the line.
 *
 * The line is cut into segments, one per stop-to-stop stretch, and for each segment the time a
 * vehicle needs is recorded per *cell*: a type of day (a working day or a day off) and a stretch of
 * the day (the peaks, or any other time). Short stretches between stops and long ones, the turn at
 * the far end and the start at the first stop each get their own figure, and the figures sharpen as
 * more days are recorded.
 *
 * Where a figure is missing the next coarser one is used: the segment over all cells, then distance
 * at the plain speed.
 */
class EtaModel(
    /** Days of the week (1 = Monday ... 7 = Sunday) that make up each type of day. */
    val dayTypes: Map<String, List<Int>> = emptyMap(),
    val periods: List<Period> = emptyList(),
    /** Cell key (`"<day type>.<period>"`) to the seconds per segment; 0 for nothing recorded. */
    val segments: Map<String, DoubleArray> = emptyMap(),
    /** Seconds per segment over all cells; 0 for nothing recorded. */
    val segmentsPooled: DoubleArray = DoubleArray(0),
    val layoverMinutes: Map<String, Double> = emptyMap(),
    val headwayMinutes: Map<String, Double> = emptyMap(),
    /** Cell key to the factor its estimates are to be multiplied by, as the server's evaluation found. */
    val corrections: Map<String, Double> = emptyMap(),
    /** Day type to the first and last minute of the day at which vehicles run. */
    val service: Map<String, Pair<Int, Int>> = emptyMap(),
) {
    /** The type of the day; [ANY_DAY] when the model does not tell. */
    fun dayType(weekday: Int): String = dayTypes.entries.firstOrNull { weekday in it.value }?.key ?: ANY_DAY

    /**
     * The stretch of the day: the named one that holds this minute, else [REST] when the model names
     * stretches at all and this minute is in none of the peaks, else [ANY_PERIOD].
     */
    fun period(minutesOfDay: Int): String =
        periods.firstOrNull { minutesOfDay in it.fromMinutes until it.toMinutes }?.key
            ?: if (periods.isEmpty()) ANY_PERIOD else REST

    fun cell(weekday: Int, minutesOfDay: Int): String = "${dayType(weekday)}.${period(minutesOfDay)}"

    /** Seconds for driving segment [index] in [cell], falling back to the figure over all cells; 0 for neither. */
    fun segmentSeconds(cell: String, index: Int): Double {
        val recorded = segments[cell]?.getOrNull(index) ?: 0.0
        return if (recorded > 0) recorded else segmentsPooled.getOrNull(index) ?: 0.0
    }

    fun layoverMinutes(cell: String, fallback: Double): Double = layoverMinutes[cell]?.takeIf { it > 0 } ?: fallback

    /** Minutes between one vehicle and the next in [cell], when recorded. */
    fun headwayMinutes(cell: String): Int? = headwayMinutes[cell]?.takeIf { it > 0 }?.roundToInt()

    /** Travel time in [cell] is multiplied by this; 1 when the server's evaluation found no bias. */
    fun correction(cell: String): Double = corrections[cell]?.takeIf { it > 0 } ?: 1.0

    /** Whether vehicles run at this time; true when the model does not tell. */
    fun inService(dayType: String, minutesOfDay: Int): Boolean {
        val hours = service[dayType] ?: return true
        return minutesOfDay in hours.first until hours.second
    }

    companion object {
        const val ANY_DAY = "everyday"

        /** The one stretch of a model that names none. */
        const val ANY_PERIOD = "allday"

        /** Every minute outside the named stretches, the peaks usually. */
        const val REST = "offpeak"
    }
}

/** A newer version of the app itself, published with the configuration. */
data class Release(
    val versionCode: Long,
    val url: String,
    /** SHA-256 of the file, in hex; empty for no check. */
    val sha256: String,
)

data class AppConfig(
    val version: Int,
    val configUrl: String,
    val apiUrl: String,
    val appId: String,
    val eta: EtaParams,
    val release: Release? = null,
    /** Media volume is raised to this share of the maximum while the app is used. */
    val minVolumePercent: Double,
    val lines: List<LineConfig>,
)

/** Clock readings in the shape the model is keyed by. */
object Schedule {
    /** Day of the week as in [EtaModel]: Monday = 1 ... Sunday = 7. */
    fun weekday(calendar: Calendar): Int = (calendar.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1

    fun minutesOfDay(calendar: Calendar): Int =
        calendar.get(Calendar.HOUR_OF_DAY) * 60 + calendar.get(Calendar.MINUTE)
}
