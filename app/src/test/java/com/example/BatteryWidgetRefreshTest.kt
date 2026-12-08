package com.example

import com.example.model.BatteryStatus
import com.example.model.BatteryTelemetry
import com.example.model.PlugType
import com.example.widget.needsWidgetRefresh
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryWidgetRefreshTest {
    @Test
    fun chargeTransitionsUpdateImmediatelyWhileTemperatureNoiseWaits() {
        val start = BatteryTelemetry(percentage = 64, status = BatteryStatus.DISCHARGING, timestamp = 0)
        val reading = start.copy(timestamp = 3_000, temperatureC = 29f)
        assertFalse(needsWidgetRefresh(start, reading))
        assertTrue(needsWidgetRefresh(start, reading.copy(percentage = 63)))
        assertTrue(needsWidgetRefresh(start, reading.copy(plugType = PlugType.USB)))
        assertTrue(needsWidgetRefresh(start, reading.copy(timestamp = 300_000)))
        assertTrue(needsWidgetRefresh(start, start.copy(timestamp = 1_800_000)))
    }
}
