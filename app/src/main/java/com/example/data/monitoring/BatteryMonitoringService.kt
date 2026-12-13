package com.example.data.monitoring

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.BattFoApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class BatteryMonitoringService : Service() {
    private val serviceScope = CoroutineScope(Dispatchers.Main.immediate)
    private val repository by lazy { (application as BattFoApplication).batteryRepository }

    override fun onCreate() {
        super.onCreate()
        serviceScope.launch {
            repository.preferences.settings.collect { settings ->
                if (!settings.backgroundMonitoringEnabled) stopSelf()
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val preferences = repository.preferences
        if (intent?.action == ACTION_STOP) {
            preferences.updateSettings(preferences.settings.value.copy(backgroundMonitoringEnabled = false))
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (!preferences.settings.value.backgroundMonitoringEnabled) {
            stopSelf(startId)
            return START_NOT_STICKY
        }
        if (!repository.isBackgroundMonitoringActive) {
            createChannel()
            startForeground(NOTIFICATION_ID, buildNotification())
            repository.setBackgroundMonitoringActive(true)
        }
        return START_STICKY
    }

    private fun buildNotification(): Notification {
        val stop = PendingIntent.getService(
            this, 0, Intent(this, BatteryMonitoringService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_charging)
            .setContentTitle("BattFo is monitoring your battery")
            .setContentText("Battery alerts and usage history stay active in the background.")
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, "Stop monitoring", stop)
            .build()
    }

    override fun onDestroy() {
        serviceScope.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        repository.setBackgroundMonitoringActive(false)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Background Battery Monitoring", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Ongoing notification while BattFo monitors battery status."
                setShowBadge(false)
            })
        }
    }

    companion object {
        internal const val ACTION_STOP = "com.jbuilds.battfo.action.STOP_MONITORING"
        const val CHANNEL_ID = "battfo_background_monitoring"
        const val NOTIFICATION_ID = 1000
    }
}
