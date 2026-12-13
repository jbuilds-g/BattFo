package com.example.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.os.SystemClock
import android.util.Log
import com.example.BattFoApplication
import com.example.model.BatteryTelemetry
import com.example.model.UserSettings
import com.example.model.WidgetRefreshInterval
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

/** Only observes the existing pipeline while at least one widget is installed. */
class BatteryWidgetUpdates(private val app: BattFoApplication) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val publishLock = Mutex()
    private val provider = ComponentName(app, BatteryWidgetReceiver::class.java)

    private val cache = WidgetSampleCache(app)
    private var previous: BatteryTelemetry? = null
    private var renderedSettings: UserSettings? = null
    private var lastPublishedAt = 0L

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
        renderedSettings = settings
        lastPublishedAt = SystemClock.elapsedRealtime()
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
            combine(repository.currentTelemetry, repository.preferences.settings, ::Pair).collectLatest { (reading, settings) ->
                try {
                    val waitMillis = publishLock.withLock { refreshDelayMillis(reading, settings) }
                        ?: return@collectLatest
                    if (waitMillis > 0L) delay(waitMillis)

                    publishLock.withLock {
                        if (refreshDelayMillis(reading, settings) != 0L) return@withLock
                        val ids = AppWidgetManager.getInstance(app).getAppWidgetIds(provider)
                        val sample = if (styleChanged(settings)) readSample() else reading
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

    private fun styleChanged(settings: UserSettings): Boolean = renderedSettings?.let {
        it.themeMode != settings.themeMode || it.amoledMode != settings.amoledMode ||
            it.useDynamicColor != settings.useDynamicColor || it.temperatureUnit != settings.temperatureUnit ||
            it.enhancedRuntimeEstimation != settings.enhancedRuntimeEstimation
    } == true

    private fun refreshDelayMillis(reading: BatteryTelemetry?, settings: UserSettings): Long? {
        if (styleChanged(settings)) return 0L
        if (reading == null || (previous?.timestamp ?: Long.MIN_VALUE) > reading.timestamp) return null
        return widgetRefreshDelayMillis(previous, reading, SystemClock.elapsedRealtime() - lastPublishedAt)
    }

    fun stop() {
        job?.cancel()
        job = null
        WidgetRefreshWorker.schedule(app, WidgetRefreshInterval.OFF)
    }
}

/**
 * Level and charge state changes are immediate. Other sensor changes share a one-minute
 * interval so a stream of small fluctuations does not keep rendering the launcher widget.
 */
internal fun widgetRefreshDelayMillis(
    previous: BatteryTelemetry?,
    next: BatteryTelemetry,
    millisSincePublish: Long
): Long? {
    if (previous == null || next.percentage != previous.percentage ||
        next.status != previous.status || next.plugType != previous.plugType ||
        next.health != previous.health || next.thermalStatus != previous.thermalStatus
    ) return 0L

    val changed = changedBy(previous.temperatureC, next.temperatureC, 0.3) ||
        changedBy(previous.powerWatts, next.powerWatts, 0.2) ||
        changedBy(previous.voltageMv, next.voltageMv, 10.0) ||
        changedBy(
            previous.currentNowMa ?: previous.currentAverageMa,
            next.currentNowMa ?: next.currentAverageMa,
            25.0
        ) ||
        changedBy(previous.chargeCounterMah, next.chargeCounterMah, 5.0) ||
        next.cycleCount != previous.cycleCount ||
        next.estimatedTimeRemainingSeconds?.div(60) != previous.estimatedTimeRemainingSeconds?.div(60)
    return if (changed) (60_000L - millisSincePublish).coerceAtLeast(0L) else null
}

private fun changedBy(previous: Number?, next: Number?, threshold: Double): Boolean =
    if (previous == null || next == null) previous != next
    else abs(next.toDouble() - previous.toDouble()) >= threshold
