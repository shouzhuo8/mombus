package com.mom.bus.data

import com.mom.bus.core.BusJson
import com.mom.bus.core.ConfigJson
import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File

class JsonTest {
    private fun interfaceAnswer(): String = javaClass.getResource("/route-102.json")!!.readText()

    private fun bundledConfig(): String = File("src/main/assets/config.json").readText()

    @Test
    fun `the interface's answer is read, numbers written as strings included`() {
        val snapshot = BusJson.parse(interfaceAnswer())
        assertEquals(49, snapshot.stops.size)
        assertEquals(8, snapshot.buses.size)
        assertEquals("溪城", snapshot.stops.first().name)
        assertEquals(27.823346, snapshot.stops.first().lat, 1e-9)
        val bus = snapshot.buses.first { it.id == "009235" }
        assertEquals(17, bus.order)
        assertEquals(27.799294, bus.lat, 1e-9)
    }

    @Test
    fun `an answer that is not a success is refused`() {
        for (text in listOf(
            """{"code":306,"msg":"该线路为环形线路，不允许换向。","info":null}""",
            """{"code":200,"info":{"stations":[],"buses":[]}}""",
            """{"code":200,"info":{"stations":[{"order":"1","sn":"x","lat":"","lng":""}],"buses":[]}}""",
            "not json",
        )) {
            try {
                BusJson.parse(text)
                fail("should refuse: $text")
            } catch (expected: JSONException) {
                // as it should be
            }
        }
    }

    @Test
    fun `the bundled configuration describes route 102 with its two directions`() {
        val config = ConfigJson.parse(bundledConfig())
        assertEquals(1, config.lines.size)
        val line = config.lines.single()
        assertEquals("102", line.id)
        assertTrue(line.isLoop)
        assertEquals(listOf("袁河", "凯光"), line.directions.map { it.name })
        assertEquals(1, line.directions[0].firstOrder)
        assertEquals(25, line.directions[0].lastOrder)
        assertEquals(26, line.directions[1].firstOrder)
        assertEquals(49, line.directions[1].lastOrder)
        // 长林路口, on the side of each direction, is the stop to name when the position is of no use.
        assertEquals(9, line.directions[0].defaultStop)
        assertEquals(41, line.directions[1].defaultStop)
        assertEquals(0xFF1565C0.toInt(), line.directions[0].color)
        assertEquals(16.0, config.eta.speedKmh, 0.0)
        assertTrue(config.configUrl.startsWith("https://"))
        assertTrue(config.apiUrl.startsWith("http://"))
    }

    @Test
    fun `a line without a model tells nothing and leaves everything to the plain values`() {
        val model = ConfigJson.parse(bundledConfig()).lines.single().model
        assertEquals(0.0, model.segmentSeconds("everyday.allday", 0), 0.0)
        assertEquals(6.0, model.layoverMinutes("everyday.allday", 6.0), 0.0)
        assertNull(model.headwayMinutes("everyday.allday"))
        assertTrue(model.inService("everyday", 3 * 60))
    }

    @Test
    fun `the fitted model is read by day type, stretch of the day and segment`() {
        val fitted = bundledConfig().replace(
            "\"loop\": true,",
            "\"loop\": true, \"etaModel\": {" +
                "\"dayTypes\": {\"workday\": [1, 2, 3, 4, 5], \"restday\": [6, 7]}, " +
                "\"periods\": [{\"key\": \"peak_am\", \"from\": \"07:00\", \"to\": \"09:00\"}, {\"key\": \"peak_pm\", \"from\": \"17:00\", \"to\": \"19:00\"}], " +
                "\"segments\": {\"workday.peak_pm\": [null, 90.5, 0]}, " +
                "\"segmentsPooled\": [60, 0, 45.25], " +
                "\"layoverMinutes\": {\"workday.peak_pm\": 4.5}, " +
                "\"headwayMinutes\": {\"workday.peak_pm\": 12.5}, \"corrections\": {\"workday.peak_pm\": 1.08}, " +
                "\"service\": {\"workday\": {\"first\": \"06:10\", \"last\": \"21:30\"}}},",
        )
        val model = ConfigJson.parse(fitted).lines.single().model
        assertEquals("restday", model.dayType(7))
        assertEquals("peak_pm", model.period(18 * 60))
        assertEquals("offpeak", model.period(12 * 60))
        assertEquals("workday.offpeak", model.cell(3, 12 * 60))
        assertEquals(90.5, model.segmentSeconds("workday.peak_pm", 1), 0.0)
        assertEquals(60.0, model.segmentSeconds("workday.peak_pm", 0), 0.0)
        assertEquals(45.25, model.segmentSeconds("restday.offpeak", 2), 0.0)
        assertEquals(0.0, model.segmentSeconds("restday.offpeak", 3), 0.0)
        assertEquals(4.5, model.layoverMinutes("workday.peak_pm", 6.0), 0.0)
        assertEquals(13, model.headwayMinutes("workday.peak_pm"))
        assertNull(model.headwayMinutes("workday.offpeak"))
        assertEquals(1.08, model.correction("workday.peak_pm"), 0.0)
        assertEquals(1.0, model.correction("workday.offpeak"), 0.0)
        assertFalse(model.inService("workday", 5 * 60 + 59))
        assertTrue(model.inService("workday", 6 * 60 + 10))
        assertFalse(model.inService("workday", 21 * 60 + 30))
        assertTrue(model.inService("restday", 2 * 60))
    }

    @Test
    fun `a published app version is read, and a bundled configuration publishes none`() {
        assertNull(ConfigJson.parse(bundledConfig()).release)
        val published = ConfigJson.parse(
            bundledConfig().replace("\"lines\": [", "\"app\": {\"versionCode\": 7, \"url\": \"https://config.example.com/MomBus-7.apk\", \"sha256\": \"ABCD\"}, \"lines\": ["),
        ).release
        assertEquals(7L, published?.versionCode)
        assertEquals("https://config.example.com/MomBus-7.apk", published?.url)
        assertEquals("ABCD", published?.sha256)
        // A published version without an address is no version.
        assertNull(ConfigJson.parse(bundledConfig().replace("\"lines\": [", "\"app\": {\"versionCode\": 7}, \"lines\": [")).release)
    }

    @Test
    fun `a configuration without lines is refused`() {
        for (text in listOf("""{"version": 2, "apiUrl": "http://x", "lines": []}""", """{"version": 2, "apiUrl": "http://x"}""")) {
            try {
                ConfigJson.parse(text)
                fail("lines may not be missing: $text")
            } catch (expected: JSONException) {
                // as it should be
            }
        }
    }
}
