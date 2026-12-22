package com.mom.bus.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EtaModelTest {
    private val model = EtaModel(
        dayTypes = mapOf("workday" to listOf(1, 2, 3, 4, 5), "restday" to listOf(6, 7)),
        periods = listOf(Period("peak_am", 7 * 60, 9 * 60), Period("peak_pm", 17 * 60, 19 * 60)),
        segments = mapOf("workday.peak_pm" to doubleArrayOf(0.0, 90.0, 0.0)),
        segmentsPooled = doubleArrayOf(60.0, 0.0, 45.0),
        layoverMinutes = mapOf("workday.peak_pm" to 4.5),
        headwayMinutes = mapOf("workday.peak_pm" to 12.5, "workday.offpeak" to 0.0),
        corrections = mapOf("workday.peak_pm" to 1.08),
        service = mapOf("workday" to (6 * 60 + 10 to 21 * 60 + 30)),
    )

    @Test
    fun `a cell is corrected only where the evaluation found it off`() {
        assertEquals(1.08, model.correction("workday.peak_pm"), 0.0)
        assertEquals(1.0, model.correction("workday.offpeak"), 0.0)
        assertEquals(1.0, model.correction("restday.allday"), 0.0)
        assertEquals(1.0, EtaModel(corrections = mapOf("x" to 0.0)).correction("x"), 0.0)
    }

    @Test
    fun `days and times of day fall into cells`() {
        assertEquals("workday", model.dayType(3))
        assertEquals("restday", model.dayType(7))
        assertEquals("peak_am", model.period(7 * 60))
        assertEquals("peak_am", model.period(8 * 60 + 59))
        assertEquals("peak_pm", model.period(18 * 60))
        assertEquals("offpeak", model.period(12 * 60))
        assertEquals("workday.offpeak", model.cell(2, 12 * 60))
        assertEquals("restday.peak_pm", model.cell(6, 17 * 60 + 1))
    }

    @Test
    fun `a model without days and stretches has one cell for everything`() {
        val plain = EtaModel()
        assertEquals("everyday", plain.dayType(5))
        assertEquals("allday", plain.period(8 * 60))
        assertEquals("everyday.allday", plain.cell(5, 8 * 60))
    }

    @Test
    fun `a figure comes from the cell, else from all cells pooled, else from nowhere`() {
        assertEquals(90.0, model.segmentSeconds("workday.peak_pm", 1), 0.0)
        assertEquals(60.0, model.segmentSeconds("workday.peak_pm", 0), 0.0)
        assertEquals(45.0, model.segmentSeconds("workday.offpeak", 2), 0.0)
        assertEquals(0.0, model.segmentSeconds("workday.offpeak", 9), 0.0)
        assertEquals(4.5, model.layoverMinutes("workday.peak_pm", 6.0), 0.0)
        assertEquals(6.0, model.layoverMinutes("restday.offpeak", 6.0), 0.0)
    }

    @Test
    fun `headway is only told where it was recorded`() {
        assertEquals(13, model.headwayMinutes("workday.peak_pm"))
        assertNull(model.headwayMinutes("workday.offpeak"))
        assertNull(model.headwayMinutes("restday.allday"))
    }

    @Test
    fun `service hours hold per type of day, and anything runs when they are unknown`() {
        assertTrue(model.inService("workday", 20 * 60))
        assertFalse(model.inService("workday", 5 * 60 + 59))
        assertFalse(model.inService("workday", 21 * 60 + 30))
        assertTrue(model.inService("restday", 3 * 60))
        assertTrue(EtaModel().inService("workday", 3 * 60))
    }
}
