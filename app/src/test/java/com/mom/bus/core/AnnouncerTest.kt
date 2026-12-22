package com.mom.bus.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class AnnouncerTest {
    private val vehicle = Bus("009631", 27.8, 114.8, 5, "1")

    private fun arrival(stops: Int, minutes: Double, atStop: Boolean = false, atTerminus: Boolean = false, next: String = "里木塘") =
        Arrival(vehicle, stops, minutes * 300.0, minutes, atStop, atTerminus, atTerminus, next)

    @Test
    fun `the answer names the line and direction, where the vehicle is, and when it reaches the stop`() {
        val text = Announcer.result(
            "102", "袁河", "紫燕路口", 120, listOf(arrival(6, 10.4, next = "天麓广场"), arrival(9, 27.2, atTerminus = true)),
        )
        assertEquals(
            "102路，袁河方向。车站离你大约120米。最近一趟去袁河的车，即将到达天麓广场站，预计10分钟后到达紫燕路口站。" +
                "后面还有一趟，预计27分钟后到达紫燕路口站。",
            text,
        )
    }

    @Test
    fun `a vehicle one stop away is about to arrive`() {
        val text = Announcer.result("102", "袁河", "紫燕路口", null, listOf(arrival(1, 1.2)))
        assertEquals("102路，袁河方向。最近一趟去袁河的车，即将到达紫燕路口站，大约1分钟到。", text)
        assertEquals("即将到达紫燕路口站，马上就到。", Announcer.where(arrival(1, 0.4), "紫燕路口"))
    }

    @Test
    fun `a vehicle under a minute away is announced as arriving at once`() {
        assertEquals("马上就到。", Announcer.minutesPhrase(0.5))
        assertEquals(1, Announcer.minutesShown(0.2))
        assertEquals("大约23分钟到。", Announcer.minutesPhrase(23.4))
    }

    @Test
    fun `a vehicle waiting at the first stop says so`() {
        assertEquals("在起点站准备发车，预计25分钟后到达魁星阁站。", Announcer.where(arrival(10, 25.0, atTerminus = true), "魁星阁"))
    }

    @Test
    fun `a vehicle at the stop`() {
        val text = Announcer.result("102", "凯光", "三粮库", null, listOf(arrival(0, 0.0, atStop = true)))
        assertEquals("102路，凯光方向。最近一趟去凯光的车，现在到达三粮库站，请准备上车。", text)
    }

    @Test
    fun `no vehicle, with and without a known headway`() {
        val known = Announcer.result("102", "袁河", "魁星阁", null, emptyList(), headwayMinutes = 12)
        assertEquals("102路，袁河方向。现在没有车过来。平时这个时间，大约每12分钟有一班车。车一出现我会告诉你。", known)
        val unknown = Announcer.result("102", "袁河", "魁星阁", null, emptyList())
        assertEquals("102路，袁河方向。现在没有车过来。请过一会儿再按一次。", unknown)
    }

    @Test
    fun `the vehicle that left without us`() {
        assertEquals("刚才那班车已经开走了。现在没有车过来。", Announcer.missed(null, "三粮库"))
        assertEquals(
            "刚才那班车已经开走了。下一趟车现在到达三粮库站，请准备上车。",
            Announcer.missed(arrival(0, 0.0, atStop = true), "三粮库"),
        )
        assertEquals(
            "刚才那班车已经开走了。下一趟车即将到达里木塘站，预计9分钟后到达三粮库站。",
            Announcer.missed(arrival(4, 9.0), "三粮库"),
        )
    }

    @Test
    fun `only a vehicle that is close counts as arriving`() {
        assertTrue(Announcer.isArriving(arrival(3, 1.5)))
        assertTrue(Announcer.isArriving(arrival(1, 4.0)))
        assertFalse(Announcer.isArriving(arrival(2, 3.0)))
        assertFalse(Announcer.isArriving(arrival(0, 0.0, atStop = true)))
    }

    @Test
    fun `walking distances are rounded`() {
        val text = Announcer.result("102", "袁河", "魁星阁", 4, listOf(arrival(1, 2.0)))
        assertTrue(text.contains("车站离你大约10米。"))
    }

    private fun other(stops: Int, minutes: Double, next: String): Arrival =
        Arrival(Bus("009657", 27.8, 114.8, 8, "1"), stops, minutes * 300.0, minutes, false, false, false, next)

    private fun follow(
        before: List<Arrival>,
        now: List<Arrival>,
        moved: Boolean = false,
        said: Boolean = false,
        headway: Int? = 12,
    ) = Announcer.followUp("102", "袁河", "紫燕路口", 50, before, now, moved, said, headway)

    @Test
    fun `a refresh without news is nothing to say`() {
        assertEquals(null, follow(listOf(arrival(6, 10.0)), listOf(arrival(6, 9.6))).speech)
        assertEquals(null, follow(emptyList(), emptyList()).speech)
    }

    @Test
    fun `a vehicle appearing is a whole answer`() {
        assertEquals(
            "102路，袁河方向。车站离你大约50米。最近一趟去袁河的车，即将到达天麓广场站，预计10分钟后到达紫燕路口站。",
            follow(emptyList(), listOf(arrival(6, 10.0, next = "天麓广场"))).speech,
        )
        assertTrue(follow(listOf(arrival(6, 10.0)), listOf(arrival(6, 10.0)), moved = true).speech!!.startsWith("102路，袁河方向。"))
    }

    @Test
    fun `the last vehicle going leaves nothing coming`() {
        assertEquals("刚才那班车已经开走了。现在没有车过来。", follow(listOf(arrival(6, 10.0)), emptyList()).speech)
    }

    @Test
    fun `the vehicle behind the one that left takes over`() {
        val first = arrival(2, 3.0, next = "里木塘")
        val second = other(5, 9.0, "江工二校")
        assertEquals(
            "刚才那班车已经开走了。下一趟车即将到达江工二校站，预计9分钟后到达紫燕路口站。",
            follow(listOf(first, second), listOf(second)).speech,
        )
    }

    @Test
    fun `reaching the stop`() {
        assertEquals("车到站了，请上车。", follow(listOf(arrival(1, 0.6)), listOf(arrival(0, 0.0, atStop = true))).speech)
    }

    @Test
    fun `about to arrive is said once per vehicle`() {
        val close = follow(listOf(arrival(6, 10.0)), listOf(arrival(1, 1.5)))
        assertEquals("车快到了，请准备上车。", close.speech)
        assertTrue(close.saidArriving)
        val again = follow(listOf(arrival(1, 1.5)), listOf(arrival(1, 1.2)), said = true)
        assertEquals(null, again.speech)
        assertTrue(again.saidArriving)
    }

    @Test
    fun `the reminder starts over for the next vehicle and for another stop`() {
        // The vehicle that was about to arrive is gone; the one behind it is not close yet.
        val next = follow(listOf(arrival(1, 1.5)), listOf(other(4, 8.0, "里木塘")), said = true)
        assertTrue(next.speech!!.startsWith("刚才那班车已经开走了。下一趟车"))
        assertFalse(next.saidArriving)
        // ... and when that one gets close, it is said.
        assertTrue(follow(listOf(other(4, 8.0, "里木塘")), listOf(other(1, 1.0, "紫燕路口")), said = false).speech == "车快到了，请准备上车。")
        // Another vehicle taking over while already close is told of as taking over, arrival included.
        val swapped = follow(listOf(arrival(6, 10.0)), listOf(other(1, 1.0, "紫燕路口")), said = false)
        assertEquals("刚才那班车已经开走了。下一趟车即将到达紫燕路口站，大约1分钟到。", swapped.speech)
        assertTrue(swapped.saidArriving)
        // The phone moved on to another stop: the whole answer, and the reminder starts over.
        val movedOn = follow(listOf(arrival(1, 1.5)), listOf(arrival(5, 8.0)), moved = true, said = true)
        assertTrue(movedOn.speech!!.startsWith("102路，袁河方向。"))
        assertFalse(movedOn.saidArriving)
    }

    @Test
    fun `weekdays are counted from Monday`() {
        fun weekday(year: Int, month: Int, day: Int): Int = Calendar.getInstance().apply { set(year, month - 1, day) }
            .let(Schedule::weekday)
        assertEquals(2, weekday(2026, 12, 22))   // Tuesday
        assertEquals(7, weekday(2026, 12, 20))   // Sunday
        assertEquals(1, weekday(2026, 12, 21))   // Monday
    }
}
