package com.example

import android.app.Application
import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.BattFoDatabase
import com.example.data.repository.BatteryRepository
import com.example.data.telemetry.BatteryTelemetryCollector
import com.example.model.BatteryTelemetry
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BatteryMonitoringTest {
    @Test
    fun backgroundWaitsForBatteryChangesAndVisibleModeRefreshes() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val collector = BatteryTelemetryCollector(context)
        val readings = mutableListOf<BatteryTelemetry>()
        val background = launch { collector.telemetryFlow(false).collect { readings.add(it) } }
        runCurrent()

        val battery = Intent(Intent.ACTION_BATTERY_CHANGED)
            .putExtra(BatteryManager.EXTRA_CYCLE_COUNT, 123)
            .putExtra(BatteryManager.EXTRA_LEVEL, 65)
            .putExtra(BatteryManager.EXTRA_SCALE, 100)
        context.sendStickyBroadcast(battery)
        shadowOf(Looper.getMainLooper()).idle()
        runCurrent()
        assertEquals(65, readings.last().percentage)
        assertEquals(123, readings.last().cycleCount)
        val baseline = readings.size
        context.sendStickyBroadcast(Intent(battery).apply { removeExtra(BatteryManager.EXTRA_SCALE) })
        shadowOf(Looper.getMainLooper()).idle()
        runCurrent()
        assertEquals(baseline, readings.size)
        advanceTimeBy(300_001)
        runCurrent()
        assertEquals(baseline, readings.size)

        context.sendStickyBroadcast(Intent(battery).putExtra(BatteryManager.EXTRA_LEVEL, 64))
        shadowOf(Looper.getMainLooper()).idle()
        runCurrent()
        assertEquals(64, readings.last().percentage)
        background.cancelAndJoin()

        val visible = launch { collector.telemetryFlow(true).collect { readings.add(it) } }
        runCurrent()
        shadowOf(Looper.getMainLooper()).idle()
        runCurrent()
        val beforeRefresh = readings.size
        advanceTimeBy(3_001)
        runCurrent()
        assertTrue(readings.size > beforeRefresh)
        visible.cancelAndJoin()
    }

    @Suppress("DEPRECATION")
    @Test
    @Config(application = Application::class)
    fun backgroundForwardsSensorChangesAtTheSamePercentageWithoutAnExtraSnapshot() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repository = BatteryRepository(context)
        repository.clearAllHistory()
        val snapshots = BattFoDatabase.getInstance(context).batterySnapshotDao()
        val manager = shadowOf(context.getSystemService(BatteryManager::class.java))
        val battery = Intent(Intent.ACTION_BATTERY_CHANGED)
            .putExtra(BatteryManager.EXTRA_LEVEL, 65)
            .putExtra(BatteryManager.EXTRA_SCALE, 100)
            .putExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_CHARGING)
            .putExtra(BatteryManager.EXTRA_PLUGGED, BatteryManager.BATTERY_PLUGGED_USB)
            .putExtra(BatteryManager.EXTRA_TEMPERATURE, 290)
            .putExtra(BatteryManager.EXTRA_VOLTAGE, 4000)

        suspend fun awaitReading(currentMa: Int) = withTimeout(5_000) {
            while (repository.currentTelemetry.value?.currentNowMa != currentMa) {
                shadowOf(Looper.getMainLooper()).idle()
                delay(10)
            }
        }

        manager.setIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW, 1_000_000)
        context.sendStickyBroadcast(battery)
        repository.preferences.updateSettings(repository.preferences.settings.value.copy(backgroundMonitoringEnabled = true))
        repository.setBackgroundMonitoringActive(true)
        try {
            awaitReading(1000)
            val initialEstimate = requireNotNull(repository.currentTelemetry.value?.estimatedTimeRemainingSeconds)
            manager.setIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW, 1_500_000)
            context.sendStickyBroadcast(Intent(battery).putExtra(BatteryManager.EXTRA_VOLTAGE, 3980))
            awaitReading(1500)

            val latest = requireNotNull(repository.currentTelemetry.value)
            assertEquals(65, latest.percentage)
            assertEquals(3980, latest.voltageMv)
            assertEquals(5.97, requireNotNull(latest.powerWatts), 0.01)
            assertTrue(requireNotNull(latest.estimatedTimeRemainingSeconds) < initialEstimate)
            val recorded = snapshots.getAllSnapshotsList()
            assertTrue(recorded.any { it.voltageMv == 4000 })
            assertFalse("Redundant sensor-only update was persisted: $recorded", recorded.any { it.voltageMv == 3980 })
        } finally {
            repository.setBackgroundMonitoringActive(false)
            repository.clearAllHistory()
        }
    }
}
