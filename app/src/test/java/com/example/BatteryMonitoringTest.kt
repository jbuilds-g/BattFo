package com.example

import android.content.Context
import android.content.Intent
import android.os.BatteryManager
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.data.telemetry.BatteryTelemetryCollector
import com.example.model.BatteryTelemetry
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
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
}
