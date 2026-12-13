package com.example.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.util.Log
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import com.example.BattFoApplication
import com.example.model.BatteryTelemetry
import com.example.model.UserSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import com.example.model.WidgetRefreshInterval
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Only observes the existing pipeline while at least one widget is installed. */
class BatteryWidgetUpdates(private val app: BattFoApplication) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val publishLock = Mutex()
    private val provider = ComponentName(app, BatteryWidgetReceiver::class.java)

    private val cache = WidgetSampleCache(app)
    private var previous: BatteryTelemetry? = null
    private val powerChanges = WidgetPowerChanges()

    private suspend fun readSample(): BatteryTelemetry? = try {
        withTimeoutOrNull(3_000L) { app.batteryRepository.readWidgetSample() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.w("BatteryOverview", "Battery reading unavailable", e)
        null
    }

    private fun publish(ids: IntArray, sample: BatteryTelemetry?, settings: UserSettings) {
        if (ids.isEmpty()) return
        val reading = sample ?: previous ?: cache.load()
        BatteryOverviewWidget.publish(app, ids, reading, settings)
        if (sample != null && sample != previous) cache.save(sample)
        previous = reading
        powerChanges.reset()
    }

    internal suspend fun refreshNow(ids: IntArray) = publishLock.withLock {
        val sample = readSample()
        // A fresh reading advances the shared throttle baseline for every installed instance.
        val targets = if (sample != null && sample != previous) {
            (ids + AppWidgetManager.getInstance(app).getAppWidgetIds(provider)).distinct().toIntArray()
        } else ids
        publish(targets, sample, app.batteryRepository.preferences.settings.value)
    }

    fun refresh(ids: IntArray, finished: () -> Unit) {
        scope.launch {
            try {
                refreshNow(ids)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("BatteryOverview", "Could not publish widget", e)
            } finally {
                finished()
            }
        }
    }

    private var job: Job? = null

    fun restore() {
        if (AppWidgetManager.getInstance(app).getAppWidgetIds(provider).isNotEmpty()) start()
    }

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            val repository = app.batteryRepository
            launch(Dispatchers.Main.immediate) {
                repository.preferences.settings.map { it.effectiveWidgetRefreshInterval }.distinctUntilChanged().collect {
                    WidgetRefreshWorker.schedule(app, it)
                }
            }
            var previousSettings: UserSettings? = null
            combine(repository.currentTelemetry, repository.preferences.settings, ::Pair).collect { (reading, settings) ->
                val themeOrUnitChanged = previousSettings?.let {
                    it.themeMode != settings.themeMode || it.amoledMode != settings.amoledMode ||
                        it.useDynamicColor != settings.useDynamicColor || it.temperatureUnit != settings.temperatureUnit ||
                        it.enhancedRuntimeEstimation != settings.enhancedRuntimeEstimation
                } == true
                previousSettings = settings
                try {
                    publishLock.withLock {
                        if (!themeOrUnitChanged) {
                            if (reading == null || (previous?.timestamp ?: Long.MIN_VALUE) > reading.timestamp) return@withLock
                            if (!needsWidgetRefresh(previous, reading) && !powerChanges.isSustained(previous, reading)) return@withLock
                        }
                        val ids = AppWidgetManager.getInstance(app).getAppWidgetIds(provider)
                        val sample = if (themeOrUnitChanged) readSample() else reading
                        publish(ids, sample, settings)
                    }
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
        WidgetRefreshWorker.schedule(app, WidgetRefreshInterval.OFF)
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

/** Compare against the displayed value using samples the monitor already collected. */
internal class WidgetPowerChanges {
    private var direction = 0
    private var since = 0L

    fun reset() { direction = 0 }

    fun isSustained(previous: BatteryTelemetry?, next: BatteryTelemetry): Boolean {
        val watts = next.powerWatts
        val baseline = previous?.powerWatts
        if (previous == null || watts == null || baseline == null) {
            reset()
            return previous != null && watts != baseline && next.timestamp - previous.timestamp >= 60_000L
        }
        val delta = watts - baseline
        val change = when {
            delta >= 1.0 -> 1
            delta <= -1.0 -> -1
            else -> 0
        }
        if (change != direction) {
            direction = change
            since = next.timestamp
        }
        return change != 0 && next.timestamp - since >= 15_000L && next.timestamp - previous.timestamp >= 60_000L
    }
}
