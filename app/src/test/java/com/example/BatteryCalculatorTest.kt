package com.example

import com.example.data.local.entity.BatterySnapshotEntity
import com.example.data.telemetry.BatteryCalculator
import com.example.model.BatteryStatus
import com.example.model.BatteryTelemetry
import com.example.model.PlugType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class BatteryCalculatorTest {

    @Test
    fun testCalculatePowerWatts_validValues() {
        // 4000 mV and 1000 mA -> 4.0 W
        val power = BatteryCalculator.calculatePowerWatts(voltageMv = 4000, currentMa = 1000)
        assertNotNull(power)
        assertEquals(4.0, power!!, 0.01)

        // Negative current (discharging): 3800 mV and -500 mA -> 1.9 W
        val dischargePower = BatteryCalculator.calculatePowerWatts(voltageMv = 3800, currentMa = -500)
        assertNotNull(dischargePower)
        assertEquals(1.9, dischargePower!!, 0.01)
    }

    @Test
    fun testCalculatePowerWatts_nullOrZero() {
        assertNull(BatteryCalculator.calculatePowerWatts(voltageMv = null, currentMa = 500))
        assertNull(BatteryCalculator.calculatePowerWatts(voltageMv = 4000, currentMa = null))
        assertNull(BatteryCalculator.calculatePowerWatts(voltageMv = 0, currentMa = 500))
        assertNull(BatteryCalculator.calculatePowerWatts(voltageMv = 4000, currentMa = 0))
    }

    @Test
    fun testFormatEstimatedDuration() {
        assertEquals("Calculating...", BatteryCalculator.formatEstimatedDuration(null))
        assertEquals("Calculating...", BatteryCalculator.formatEstimatedDuration(-10L))
        assertEquals("< 1m", BatteryCalculator.formatEstimatedDuration(45L))
        assertEquals("12m", BatteryCalculator.formatEstimatedDuration(750L))
        assertEquals("2h 15m", BatteryCalculator.formatEstimatedDuration(8100L))
    }

    @Test
    fun testCalculateRatePerHourFromSnapshots() {
        val now = 1700000000000L
        val oneHourAgo = now - 3600000L

        // 80% to 70% in 1 hour -> -10.0 %/hr
        val newest = BatterySnapshotEntity(
            id = 1,
            timestamp = now,
            percentage = 70,
            status = "DISCHARGING",
            plugType = "NONE",
            voltageMv = 3800,
            temperatureC = 30f,
            currentNowMa = -400,
            currentAverageMa = -400,
            powerWatts = 1.52,
            isScreenOn = true
        )
        val oldest = BatterySnapshotEntity(
            id = 2,
            timestamp = oneHourAgo,
            percentage = 80,
            status = "DISCHARGING",
            plugType = "NONE",
            voltageMv = 3900,
            temperatureC = 30f,
            currentNowMa = -400,
            currentAverageMa = -400,
            powerWatts = 1.56,
            isScreenOn = true
        )

        val rate = BatteryCalculator.calculateRatePerHourFromSnapshots(listOf(newest, oldest))
        assertNotNull(rate)
        assertEquals(-10.0, rate!!, 0.01)

        // Too short window (< 1 minute) should return null
        val shortOldest = oldest.copy(timestamp = now - 30_000L)
        val shortRate = BatteryCalculator.calculateRatePerHourFromSnapshots(listOf(newest, shortOldest))
        assertNull(shortRate)
    }

    @Test
    fun convertsSignedMicroampsAtLowCurrent() {
        assertEquals(-5, BatteryCalculator.normalizeCurrentToMa(-5_000))
        assertEquals(5, BatteryCalculator.normalizeCurrentToMa(5_000))
        assertNull(BatteryCalculator.normalizeCurrentToMa(Int.MIN_VALUE))
        assertEquals(0.02, BatteryCalculator.calculatePowerWatts(4000, -5)!!, 0.00001)
    }

    @Test
    fun pausedAndFullBatteriesHaveNoChargingEstimate() {
        for (status in listOf(BatteryStatus.NOT_CHARGING, BatteryStatus.FULL)) {
            val telemetry = BatteryTelemetry(percentage = 80, status = status, plugType = PlugType.AC, currentNowMa = -200)
            assertFalse(telemetry.isCharging)
            assertNull(BatteryCalculator.calculateEstimatedTimeRemaining(telemetry, 4500, 3.0, 4.0))
        }
    }

    @Test
    fun activeDischargeExcludesScreenOffAndUnobservedTime() {
        val snapshots = (0..20).map { minute ->
            BatterySnapshotEntity(
                timestamp = minute * 60_000L,
                percentage = if (minute < 15) 80 else 79,
                status = "DISCHARGING",
                plugType = "UNPLUGGED",
                voltageMv = null,
                temperatureC = null,
                currentNowMa = null,
                currentAverageMa = null,
                powerWatts = null,
                isScreenOn = true
            )
        }
        assertEquals(3.0, BatteryCalculator.calculateActiveDischargeRatePerHour(snapshots)!!, 0.001)

        val shortPeriods = snapshots.take(5) + snapshots.takeLast(5).map {
            it.copy(timestamp = it.timestamp + 60 * 60_000L)
        }
        assertNull(BatteryCalculator.calculateActiveDischargeRatePerHour(shortPeriods))
        assertNull(BatteryCalculator.calculateActiveDischargeRatePerHour(snapshots.mapIndexed { index, snapshot ->
            snapshot.copy(isScreenOn = index !in 6..15)
        }))
    }
}
