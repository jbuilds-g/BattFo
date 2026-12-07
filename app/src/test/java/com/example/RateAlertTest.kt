package com.example

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import androidx.test.core.app.ApplicationProvider
import com.example.model.BatteryStatus
import com.example.model.BatteryTelemetry
import com.example.model.PlugType
import com.example.model.UserSettings
import com.example.notification.BatteryAlertManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RateAlertTest {
    @Test
    fun rateAlertsRespectConsentObservationWindowAndChargingState() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val notifications = app.getSystemService(NotificationManager::class.java)
        val alerts = BatteryAlertManager(app)
        val settings = UserSettings(slowChargingAlertEnabled = true, unusualDrainAlertEnabled = true)
        val charging = BatteryTelemetry(percentage = 30, status = BatteryStatus.CHARGING,
            plugType = PlugType.AC, drainRatePerHour = 2.0)
        val drain = charging.copy(status = BatteryStatus.DISCHARGING, plugType = PlugType.UNPLUGGED, drainRatePerHour = -16.0)
        val window = 15 * 60_000L
        fun posted(id: Int) = notifications.activeNotifications.any { it.id == id }

        shadowOf(app).denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
        alerts.checkAndNotify(charging, settings, window)
        assertFalse(posted(BatteryAlertManager.NOTIFICATION_ID_SLOW))
        shadowOf(app).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        alerts.checkAndNotify(charging, settings, window - 1)
        assertFalse(posted(BatteryAlertManager.NOTIFICATION_ID_SLOW))
        alerts.checkAndNotify(charging, settings, window)
        assertTrue(posted(BatteryAlertManager.NOTIFICATION_ID_SLOW))
        alerts.checkAndNotify(drain, settings.copy(unusualDrainAlertEnabled = false), window)
        assertFalse(posted(BatteryAlertManager.NOTIFICATION_ID_DRAIN))
        alerts.checkAndNotify(drain, settings, window)
        assertTrue(posted(BatteryAlertManager.NOTIFICATION_ID_DRAIN))
    }
}
