package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.SettingsPreferences
import com.example.model.BatteryHealth
import com.example.model.BatteryStatus
import com.example.model.BatteryTelemetry
import com.example.model.PlugType
import com.example.model.WidgetRefreshInterval
import com.example.widget.WidgetSampleCache
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class WidgetPreferencesTest {
    @Test
    fun intervalSurvivesRestartAndResetRestoresHourly() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = SettingsPreferences(context)
        assertEquals(WidgetRefreshInterval.HOURLY, preferences.settings.value.widgetRefreshInterval)
        for (interval in WidgetRefreshInterval.entries) {
            preferences.updateSettings(preferences.settings.value.copy(widgetRefreshInterval = interval))
            assertEquals(interval, SettingsPreferences(context).settings.value.widgetRefreshInterval)
        }
        preferences.resetSettings()
        assertEquals(WidgetRefreshInterval.HOURLY, preferences.settings.value.widgetRefreshInterval)
        assertEquals(WidgetRefreshInterval.HOURLY, WidgetRefreshInterval.fromMinutes(-1))
    }

    @Test
    fun lastWidgetSampleKeepsItsOriginalTimeAndMissingSensorsAcrossRestarts() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val sample = BatteryTelemetry(percentage = 72, timestamp = 1234, status = BatteryStatus.CHARGING,
            plugType = PlugType.USB, health = BatteryHealth.GOOD, powerWatts = 6.5, temperatureC = 27.1f)
        val cache = WidgetSampleCache(context)
        assertNull(cache.load())
        cache.save(sample)
        assertEquals(sample, WidgetSampleCache(context).load())
    }
}
