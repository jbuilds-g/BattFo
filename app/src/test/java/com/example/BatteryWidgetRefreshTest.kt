package com.example

import com.example.model.BatteryHealth
import com.example.model.BatteryStatus
import com.example.model.BatteryTelemetry
import com.example.model.PlugType
import com.example.widget.widgetRefreshDelayMillis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BatteryWidgetRefreshTest {
    private val reading = BatteryTelemetry(
        percentage = 64, status = BatteryStatus.DISCHARGING, timestamp = 0,
        temperatureC = 29f, powerWatts = 5.0, voltageMv = 4000, currentNowMa = -1250,
        chargeCounterUah = 3_000_000, health = BatteryHealth.GOOD, thermalStatus = "Nominal",
        cycleCount = 210, estimatedTimeRemainingSeconds = 1200
    )

    @Test
    fun primaryAndThermalChangesUpdateImmediately() {
        for (next in listOf(
            reading.copy(percentage = 63),
            reading.copy(plugType = PlugType.USB),
            reading.copy(status = BatteryStatus.CHARGING),
            reading.copy(health = BatteryHealth.OVERHEAT),
            reading.copy(thermalStatus = "Moderate")
        )) {
            assertEquals(0L, widgetRefreshDelayMillis(reading, next, 2000))
        }
        assertEquals(0L, widgetRefreshDelayMillis(null, reading, 0))
    }

    @Test
    fun allWidgetMetricsCanUpdateAtAnUnchangedPercentage() {
        for (next in listOf(
            reading.copy(temperatureC = 30f),
            reading.copy(powerWatts = 5.3),
            reading.copy(voltageMv = 4020),
            reading.copy(currentNowMa = -1300),
            reading.copy(chargeCounterUah = 2_990_000),
            reading.copy(cycleCount = 211),
            reading.copy(estimatedTimeRemainingSeconds = 1140),
            reading.copy(powerWatts = null)
        )) {
            assertEquals(58_000L, widgetRefreshDelayMillis(reading, next, 2000))
            assertEquals(0L, widgetRefreshDelayMillis(reading, next, 60_000))
        }
    }

    @Test
    fun identicalSamplesAndSmallFluctuationsDoNotRedraw() {
        assertNull(widgetRefreshDelayMillis(reading, reading.copy(timestamp = 1_800_000), 1_800_000))
        assertNull(widgetRefreshDelayMillis(reading, reading.copy(powerWatts = 5.05, temperatureC = 29.1f), 60_000))
    }
}
