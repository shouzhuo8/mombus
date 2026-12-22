package com.mom.bus.core

import kotlin.math.roundToInt

/** What the app says. Written to be spoken, in plain words and short sentences. */
object Announcer {
    fun greeting(): String = "打开啦。点一下要去的地方，会告诉你车多久到。"

    fun choose(): String = "请点要去的地方。"

    fun searching(lineName: String, directionName: String): String =
        "正在查${lineName}路，${directionName}方向的车，请稍等。"

    /**
     * The answer to one ask, for example:
     * "102路，袁河方向。最近一趟去袁河的车，即将到达三粮库站，预计5分钟后到达长林路口站。"
     * The vehicle after the nearest one follows, and [headwayMinutes] tells what to say when none is coming.
     */
    fun result(
        lineName: String,
        directionName: String,
        stopName: String,
        walkMeters: Int?,
        arrivals: List<Arrival>,
        headwayMinutes: Int? = null,
    ): String {
        val text = StringBuilder()
        text.append(lineName).append("路，").append(directionName).append("方向。")
        if (walkMeters != null) text.append("车站离你大约").append(tens(walkMeters)).append("米。")
        val first = arrivals.firstOrNull()
        if (first == null) {
            text.append(noVehicle(headwayMinutes))
        } else {
            text.append("最近一趟去").append(directionName).append("的车，").append(where(first, stopName))
            arrivals.getOrNull(1)?.let {
                text.append("后面还有一趟，预计").append(minutesShown(it.minutes)).append("分钟后到达").append(stopName).append("站。")
            }
        }
        return text.toString()
    }

    /**
     * Where a vehicle is and when it reaches the stop [stopName]:
     * "即将到达三粮库站，预计5分钟后到达长林路口站。"
     * A vehicle waiting at the first stop says so; one a stop away is simply about to arrive.
     */
    fun where(arrival: Arrival, stopName: String): String = when {
        arrival.atStop -> "现在到达${stopName}站，请准备上车。"
        arrival.atTerminus -> "在起点站准备发车，预计${minutesShown(arrival.minutes)}分钟后到达${stopName}站。"
        arrival.remainingStops <= 1 -> "即将到达${stopName}站，${minutesPhrase(arrival.minutes)}"
        else -> "即将到达${arrival.nextStop}站，预计${minutesShown(arrival.minutes)}分钟后到达${stopName}站。"
    }

    /** No vehicle is on its way. [headwayMinutes] is what traffic usually shows for this time. */
    fun noVehicle(headwayMinutes: Int?): String =
        if (headwayMinutes != null) {
            "现在没有车过来。平时这个时间，大约每${headwayMinutes}分钟有一班车。车一出现我会告诉你。"
        } else {
            "现在没有车过来。请过一会儿再按一次。"
        }

    fun outOfService(): String = "现在已经收班了，没有车了。"

    fun arrived(): String = "车到站了，请上车。"

    fun arriving(): String = "车快到了，请准备上车。"

    /** The vehicle that was announced has gone without us; [next] is the one after it, if any. */
    fun missed(next: Arrival?, stopName: String): String {
        if (next == null) return "刚才那班车已经开走了。现在没有车过来。"
        return StringBuilder("刚才那班车已经开走了。下一趟车").append(where(next, stopName)).toString()
    }

    fun noPosition(): String = "不知道你在哪里。请走到室外空旷的地方，再按一次。"

    fun noNetwork(): String = "网络没有连上，没有查到。请稍后再按一次。"

    /** What a refreshed answer leaves to say, and whether "arriving" has been said for the vehicle. */
    class FollowUp(val speech: String?, val saidArriving: Boolean)

    /**
     * What to say when the answer on screen has been refreshed, with the answer as it was [before]
     * and as it is [now]. The screen always follows; the voice speaks only on news: a vehicle
     * appeared, the announced one is gone, one reached the stop, one is about to, or the phone moved
     * to another stop ([moved]). Returns no speech otherwise.
     */
    fun followUp(
        lineName: String,
        directionName: String,
        stopName: String,
        walkMeters: Int?,
        before: List<Arrival>,
        now: List<Arrival>,
        moved: Boolean,
        saidArriving: Boolean,
        headwayMinutes: Int?,
    ): FollowUp {
        val previous = before.firstOrNull()
        val first = now.firstOrNull()
        val left = previous != null && now.none { it.bus.id == previous.bus.id }
        // "Arriving" is said once per vehicle at a stop: a new vehicle, or another stop, starts over.
        val fresh = previous == null || left || moved
        val arriving = first != null && !first.atStop && (if (fresh) isArriving(first) else saidArriving || isArriving(first))
        val speech = when {
            first == null -> if (previous != null) missed(null, stopName) else null
            previous == null || moved -> result(lineName, directionName, stopName, walkMeters, now, headwayMinutes)
            left -> missed(first, stopName)
            first.atStop && !previous.atStop -> arrived()
            !saidArriving && isArriving(first) -> arriving()
            else -> null
        }
        return FollowUp(speech, arriving)
    }

    /** "about 7 minutes away", or "arriving at once" for under a minute. */
    fun minutesPhrase(minutes: Double): String =
        if (minutes < 0.75) "马上就到。" else "大约${minutes.roundToInt()}分钟到。"

    /** Minutes to show on screen; 1 for anything under a minute. */
    fun minutesShown(minutes: Double): Int = minutes.roundToInt().coerceAtLeast(1)

    /** Close enough to get ready. */
    fun isArriving(arrival: Arrival): Boolean =
        !arrival.atStop && (arrival.remainingStops <= 1 || arrival.minutes <= 2.0)

    private fun tens(meters: Int): Int = ((meters / 10.0).roundToInt() * 10).coerceAtLeast(10)
}
