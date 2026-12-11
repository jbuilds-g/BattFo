package com.example

import com.example.model.BatteryStatus
import com.example.model.BatteryTelemetry
import com.example.model.PlugType
import com.example.widget.WidgetPowerChanges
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

    @Test
    fun powerNeedsTwoSeparatedSamplesAndAOneMinuteCooldown() {
        val detector = WidgetPowerChanges()
        val base = BatteryTelemetry(timestamp = 0, powerWatts = 5.0)
        fun sample(time: Long, watts: Double) = detector.isSustained(base, base.copy(timestamp = time, powerWatts = watts))
        assertFalse(sample(2_000, 7.0))
        assertFalse(sample(20_000, 7.0))
        assertFalse(sample(58_000, 5.2))
        assertFalse(sample(60_000, 3.0))
        assertFalse(sample(70_000, 3.0))
        assertTrue(sample(75_000, 3.0))
    }
}
