package com.example.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.util.Log
import androidx.glance.appwidget.updateAll
import com.example.BattFoApplication
import com.example.model.BatteryTelemetry
import com.example.model.UserSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Only observes the existing pipeline while at least one widget is installed. */
class BatteryWidgetUpdates(private val app: BattFoApplication) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val samples = MutableStateFlow<BatteryTelemetry?>(null)
    val sample = samples.asStateFlow()
    private var job: Job? = null

    fun restore() {
        val provider = ComponentName(app, BatteryWidgetReceiver::class.java)
        if (AppWidgetManager.getInstance(app).getAppWidgetIds(provider).isNotEmpty()) start()
    }

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            val repository = app.batteryRepository
            var previousSettings: UserSettings? = null
            combine(repository.currentTelemetry, repository.preferences.settings, ::Pair).collect { (reading, settings) ->
                val previous = samples.value
                val themeOrUnitChanged = previousSettings?.let {
                    it.themeMode != settings.themeMode || it.amoledMode != settings.amoledMode ||
                        it.useDynamicColor != settings.useDynamicColor || it.temperatureUnit != settings.temperatureUnit ||
                        it.enhancedRuntimeEstimation != settings.enhancedRuntimeEstimation
                } == true
                previousSettings = settings
                if (!themeOrUnitChanged && (reading == null || !needsWidgetRefresh(previous, reading))) return@collect
                samples.value = reading
                try {
                    BatteryOverviewWidget().updateAll(app)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("BatteryOverview", "Widget update failed", e)
                }
            }
        }
    }

    fun stop() {
        job?.cancel()
        job = null
        samples.value = null
    }
}

internal fun needsWidgetRefresh(previous: BatteryTelemetry?, next: BatteryTelemetry): Boolean {
    if (previous == null || next.percentage != previous.percentage ||
        next.status != previous.status || next.plugType != previous.plugType) return true
    val age = next.timestamp - previous.timestamp
    if (age !in 0L until 30 * 60_000L) return true
    return age >= 5 * 60_000L && (next.temperatureC != previous.temperatureC ||
        next.estimatedTimeRemainingSeconds?.div(60) != previous.estimatedTimeRemainingSeconds?.div(60))
}
