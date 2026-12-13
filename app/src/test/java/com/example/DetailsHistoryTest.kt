package com.example

import com.example.data.local.entity.BatterySnapshotEntity
import com.example.data.telemetry.BatteryCalculator
import com.example.data.telemetry.summarizeDetailsHistory
import com.example.model.BatteryEstimateSource
import com.example.model.BatteryStatus
import com.example.model.BatteryTelemetry
import com.example.model.PlugType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DetailsHistoryTest {
    @Test
    fun peakUsesOnlyValidReadingsFromTheLastHour() {
        val now = 120L * MINUTE
        val snapshots = listOf(
            snapshot(59, 85, temperature = 58f),
            snapshot(60, 85, temperature = 39f),
            snapshot(89, 81, temperature = Float.NaN),
            snapshot(90, 81, temperature = 41f),
            snapshot(120, 77, temperature = 35f),
            snapshot(121, 77, temperature = 65f)
        )
        assertEquals(snapshots[3], summarizeDetailsHistory(snapshots, now).peakTemperature)
        assertNull(summarizeDetailsHistory(snapshots.take(1), now).peakTemperature)
    }

    @Test
    fun drainUsesUnpluggedIntervalsWithMatchingScreenStateAndKnownContinuity() {
        val screenOn = (0L..15L).map { minute ->
            snapshot(minute, if (minute == 15L) 96 else 98, screenOn = true)
        }
        val offStart = snapshot(16, 96)
        val offEnd = snapshot(31, 95, continuesObservation = true)
        val gap = snapshot(46, 92, continuesObservation = false)
        val plugged = snapshot(47, 92).copy(plugType = "AC")
        val later = snapshot(60, 91)
        val history = summarizeDetailsHistory(screenOn + listOf(offStart, offEnd, gap, plugged, later), 60 * MINUTE)
        assertEquals(15 * MINUTE, history.screenOnDrain?.observedMillis)
        assertEquals(8.0, requireNotNull(history.screenOnDrain).percentagePointsPerHour, 0.001)
        assertEquals(15 * MINUTE, history.screenOffDrain?.observedMillis)
        assertEquals(4.0, requireNotNull(history.screenOffDrain).percentagePointsPerHour, 0.001)

        val legacyGap = summarizeDetailsHistory(listOf(offStart, offEnd.copy(continuesObservation = null)), 31 * MINUTE)
        assertNull(legacyGap.screenOffDrain)
        val oldWindow = summarizeDetailsHistory(screenOn, 26 * 60 * MINUTE)
        assertNull(oldWindow.screenOnDrain)
    }

    @Test
    fun estimateSourceMatchesTheCalculationAndCapacityRequiresAFullGaugeReading() {
        val charging = BatteryTelemetry(percentage = 50, status = BatteryStatus.CHARGING, plugType = PlugType.AC,
            currentNowMa = 1_000, computedChargeTimeRemainingMs = 1_800_000, chargeCounterUah = 4_200_000)
        val android = BatteryCalculator.calculateTimeEstimate(charging, 4_000, recentRatePerHour = 10.0)
        assertEquals(BatteryEstimateSource.ANDROID, android?.source)
        assertEquals(1_800L, android?.seconds)
        val withoutAndroid = charging.copy(computedChargeTimeRemainingMs = null)
        assertEquals(BatteryEstimateSource.CHARGING_SESSION,
            BatteryCalculator.calculateTimeEstimate(withoutAndroid, 4_000, recentRatePerHour = 10.0)?.source)
        assertEquals(BatteryEstimateSource.CHARGING_CURRENT,
            BatteryCalculator.calculateTimeEstimate(withoutAndroid, 4_000, recentRatePerHour = null)?.source)
        val discharging = withoutAndroid.copy(status = BatteryStatus.DISCHARGING, plugType = PlugType.UNPLUGGED)
        assertEquals(BatteryEstimateSource.SCREEN_ON_HISTORY,
            BatteryCalculator.calculateTimeEstimate(discharging, 4_000, null, 5.0)?.source)
        val full = charging.copy(percentage = 100, status = BatteryStatus.FULL)
        assertEquals(4_200L, full.fullChargeCapacityMah)
        assertNull(full.copy(percentage = 80).fullChargeCapacityMah)
        assertNull(full.copy(chargeCounterUah = null).fullChargeCapacityMah)
        assertNull(charging.fullChargeCapacityMah)
    }

    private fun snapshot(
        minute: Long,
        percentage: Int,
        screenOn: Boolean = false,
        temperature: Float? = null,
        continuesObservation: Boolean? = null
    ) = BatterySnapshotEntity(
        timestamp = minute * MINUTE,
        percentage = percentage,
        status = "DISCHARGING",
        plugType = "UNPLUGGED",
        voltageMv = null,
        temperatureC = temperature,
        currentNowMa = null,
        currentAverageMa = null,
        powerWatts = null,
        isScreenOn = screenOn,
        continuesObservation = continuesObservation
    )

    private companion object {
        const val MINUTE = 60_000L
    }
}
