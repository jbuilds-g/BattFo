package com.example.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.BattFoApplication
import com.example.model.WidgetRefreshInterval
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException

class WidgetRefreshWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val app = applicationContext as BattFoApplication
        val ids = AppWidgetManager.getInstance(app).getAppWidgetIds(ComponentName(app, BatteryWidgetReceiver::class.java))
        val settings = app.batteryRepository.preferences.settings.value
        if (ids.isEmpty() || settings.effectiveWidgetRefreshInterval == WidgetRefreshInterval.OFF) {
            return Result.success()
        }
        return try {
            app.widgetUpdates.refreshNow(ids)
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val WORK_NAME = "battfo-widget-refresh"

        fun schedule(context: Context, interval: WidgetRefreshInterval) {
            val manager = WorkManager.getInstance(context)
            if (interval == WidgetRefreshInterval.OFF) {
                manager.cancelUniqueWork(WORK_NAME)
                return
            }
            val minutes = interval.minutes.toLong()
            val request = PeriodicWorkRequestBuilder<WidgetRefreshWorker>(minutes, TimeUnit.MINUTES)
                .setInitialDelay(minutes, TimeUnit.MINUTES)
                .build()
            manager.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }
}
