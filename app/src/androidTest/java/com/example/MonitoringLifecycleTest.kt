package com.example

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.data.monitoring.BatteryMonitoringService
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MonitoringLifecycleTest {
    @Test
    fun monitoringSurvivesLeavingActivityAndStopsWhenDisabled() {
        val app = ApplicationProvider.getApplicationContext<BattFoApplication>()
        val preferences = app.batteryRepository.preferences
        val original = preferences.settings.value
        ActivityScenario.launch(MainActivity::class.java).use { activity ->
            try {
                preferences.updateSettings(original.copy(backgroundMonitoringEnabled = true))
                awaitMonitoring(app, true)
                activity.moveToState(Lifecycle.State.CREATED)
                awaitMonitoring(app, true)
                activity.moveToState(Lifecycle.State.RESUMED)
                app.stopService(Intent(app, BatteryMonitoringService::class.java))
                awaitMonitoring(app, false)
                activity.recreate()
                awaitMonitoring(app, true)
                preferences.updateSettings(original.copy(backgroundMonitoringEnabled = false))
                awaitMonitoring(app, false)
                preferences.updateSettings(original.copy(backgroundMonitoringEnabled = true))
                awaitMonitoring(app, true)
                app.startService(Intent(app, BatteryMonitoringService::class.java)
                    .setAction(BatteryMonitoringService.ACTION_STOP))
                awaitMonitoring(app, false)
                assertEquals(false, preferences.settings.value.backgroundMonitoringEnabled)
                activity.moveToState(Lifecycle.State.CREATED)
                activity.moveToState(Lifecycle.State.RESUMED)
                assertEquals(false, preferences.settings.value.backgroundMonitoringEnabled)
                awaitMonitoring(app, false)
            } finally {
                preferences.updateSettings(original)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun awaitMonitoring(context: Context, expected: Boolean) {
        val manager = context.getSystemService(ActivityManager::class.java)
        val deadline = SystemClock.elapsedRealtime() + 5_000
        fun running() = manager.getRunningServices(Int.MAX_VALUE).any {
            it.service.className == BatteryMonitoringService::class.java.name && it.foreground
        }
        while (running() != expected && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(100)
        assertEquals(expected, running())
    }
}
