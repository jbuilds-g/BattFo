package com.example.data.repository

import android.content.Context
import android.os.SystemClock
import com.example.model.WidgetRefreshInterval
import com.example.model.PlugType
import kotlin.math.roundToInt
import android.net.Uri
import androidx.room.withTransaction
import com.example.data.local.BattFoDatabase
import com.example.data.local.SettingsPreferences
import com.example.data.local.entity.BatterySnapshotEntity
import com.example.data.local.entity.ChargingSessionEntity
import com.example.data.telemetry.BatteryCalculator
import com.example.data.telemetry.BatteryTelemetryCollector
import com.example.model.BatteryTelemetry
import com.example.model.UserSettings
import com.example.notification.BatteryAlertManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.max

internal class PreparedBackup(
    val exportedAt: Long?,
    val settings: UserSettings,
    val snapshots: List<BatterySnapshotEntity>,
    val sessions: List<ChargingSessionEntity>
)

class BatteryRepository(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val database = BattFoDatabase.getInstance(context)
    private val snapshotDao = database.batterySnapshotDao()
    private val sessionDao = database.chargingSessionDao()
    private val collector = BatteryTelemetryCollector(context)
    private val alertManager = BatteryAlertManager(context)
    val preferences = SettingsPreferences(context)

    private val _currentTelemetry = MutableStateFlow<BatteryTelemetry?>(null)
    val currentTelemetry: StateFlow<BatteryTelemetry?> = _currentTelemetry.asStateFlow()

    private var lastSnapshotTimeMs: Long = 0
    private var lastSnapshot: BatteryTelemetry? = null
    private var rateBaseline: BatteryTelemetry? = null
    private val stateMutex = Mutex()

    private val visibleActivities = MutableStateFlow(0)
    private val backgroundMonitoringActive = MutableStateFlow(false)
    private val liveScreens = MutableStateFlow(0)
    private var rateCacheValid = false
    private var cachedActiveRate: Double? = null
    private var lastPruneElapsed = 0L

    init {
        scope.launch { collectTelemetry() }
        scope.launch {
            preferences.settings.map { it.dataRetentionDays }.distinctUntilChanged().collectLatest { days ->
                stateMutex.withLock { if (days > 0) pruneAccordingToRetention(days) }
            }
        }
    }

    fun setActivityVisible(visible: Boolean) {
        visibleActivities.update { count -> if (visible) count + 1 else (count - 1).coerceAtLeast(0) }
    }

    fun setLiveScreenActive(active: Boolean) {
        liveScreens.update { count -> if (active) count + 1 else (count - 1).coerceAtLeast(0) }
    }

    val isBackgroundMonitoringActive: Boolean
        get() = backgroundMonitoringActive.value

    fun setBackgroundMonitoringActive(active: Boolean) {
        backgroundMonitoringActive.value = active
    }

    private enum class MonitoringMode { OFF, BACKGROUND, VISIBLE, LIVE }

    private suspend fun collectTelemetry() {
        var observingContinuously = false
        combine(visibleActivities, liveScreens, backgroundMonitoringActive, preferences.settings) { activities, live, monitoring, settings ->
            when {
                activities > 0 && live > 0 -> MonitoringMode.LIVE
                activities > 0 -> MonitoringMode.VISIBLE
                monitoring && settings.backgroundMonitoringEnabled -> MonitoringMode.BACKGROUND
                else -> MonitoringMode.OFF
            }
        }.distinctUntilChanged().collectLatest { mode ->
            if (mode == MonitoringMode.OFF) {
                observingContinuously = false
                return@collectLatest
            }
            val background = mode == MonitoringMode.BACKGROUND
            val readings = collector.telemetryFlow(refreshLiveReadings = mode == MonitoringMode.LIVE, background = background)
            var previous: BatteryTelemetry? = null
            var previousSettings: UserSettings? = null
            readings.collect { telemetry ->
                val settings = preferences.settings.value
                val last = previous
                if (background && last != null && settings == previousSettings &&
                    redundantBackgroundReading(last, telemetry, settings)
                ) {
                    // The widget can use fresh sensor values even when history and alerts need no update.
                    val enriched = _currentTelemetry.value
                    _currentTelemetry.value = if (telemetry.isCharging) {
                        estimate(telemetry, settings, enriched?.drainRatePerHour)
                    } else telemetry.copy(
                        drainRatePerHour = enriched?.drainRatePerHour,
                        estimatedTimeRemainingSeconds = enriched?.estimatedTimeRemainingSeconds,
                        estimateSource = enriched?.estimateSource
                    )
                    return@collect
                }
                processTelemetry(telemetry, observingContinuously, background)
                previous = telemetry
                previousSettings = settings
                observingContinuously = true
            }
        }
    }

    private fun redundantBackgroundReading(last: BatteryTelemetry, next: BatteryTelemetry, settings: UserSettings): Boolean {
        val interval = if (next.isCharging && next.plugType == PlugType.AC) 3_000L else 60_000L
        // Keep exact temperature transitions when a threshold alert is armed.
        val sameTemperature = if (settings.highTempAlertEnabled) last.temperatureC == next.temperatureC
            else last.temperatureC?.roundToInt() == next.temperatureC?.roundToInt()
        return next.timestamp - last.timestamp in 0L until interval &&
            last.percentage == next.percentage && last.status == next.status &&
            last.plugType == next.plugType && last.isScreenOn == next.isScreenOn &&
            (last.fullChargeCapacityMah != null) == (next.fullChargeCapacityMah != null) && sameTemperature
    }

    private suspend fun processTelemetry(raw: BatteryTelemetry, observingContinuously: Boolean, background: Boolean) = stateMutex.withLock {
        val settings = preferences.settings.value
        val baseline = rateBaseline
        if (!observingContinuously || baseline == null || baseline.status != raw.status ||
            baseline.plugType != raw.plugType || raw.timestamp <= baseline.timestamp
        ) {
            rateBaseline = raw
        }
        val start = requireNotNull(rateBaseline)
        val elapsed = raw.timestamp - start.timestamp
        val ratePerHour = if (elapsed >= 60_000L) {
            (raw.percentage - start.percentage) * 3_600_000.0 / elapsed
        } else null
        val enriched = estimate(raw, settings, ratePerHour)

        _currentTelemetry.value = enriched
        alertManager.checkAndNotify(enriched, settings, elapsed)

        val now = System.currentTimeMillis()
        val percentChanged = lastSnapshot?.percentage != enriched.percentage
        val interval = if (background && !raw.isScreenOn && !raw.isCharging && !raw.isPluggedIn) 15 * 60_000L else 60_000L
        val intervalPassed = now - lastSnapshotTimeMs !in 0L until interval
        val stateChanged = lastSnapshot?.status != raw.status || lastSnapshot?.plugType != raw.plugType

        val screenChanged = lastSnapshot?.isScreenOn != enriched.isScreenOn
        val fullChargeReadingAppeared = enriched.fullChargeCapacityMah != null && lastSnapshot?.fullChargeCapacityMah == null
        val snapshotDue = percentChanged || stateChanged || screenChanged || intervalPassed ||
            fullChargeReadingAppeared || !observingContinuously
        val chargingChanged = lastSnapshot?.isCharging != enriched.isCharging
        if (!snapshotDue && !chargingChanged) return@withLock

        database.withTransaction {
            recordSnapshot(enriched, observingContinuously && lastSnapshot != null)
            if (enriched.isCharging || chargingChanged || !observingContinuously) {
                handleChargingSessionTracking(enriched, now, observingContinuously)
            }
        }
        rateCacheValid = false
        lastSnapshot = enriched
        if (settings.dataRetentionDays > 0 && SystemClock.elapsedRealtime() - lastPruneElapsed >= 3_600_000L) {
            pruneAccordingToRetention(settings.dataRetentionDays)
        }
        lastSnapshotTimeMs = now
    }

    suspend fun readWidgetSample(): BatteryTelemetry? = withContext(Dispatchers.IO) {
        stateMutex.withLock {
            val recent = currentTelemetry.value
            if (recent != null && System.currentTimeMillis() - recent.timestamp in 0L..5_000L) recent
            else collector.readOnce()?.let { estimate(it, preferences.settings.value, null) }
        }
    }

    private suspend fun estimate(raw: BatteryTelemetry, settings: UserSettings, ratePerHour: Double?): BatteryTelemetry {
        val activeRatePerHour = if (settings.enhancedRuntimeEstimation && !raw.isPluggedIn && !raw.isCharging && raw.percentage > 0) {
            if (!rateCacheValid) {
                cachedActiveRate = BatteryCalculator.calculateActiveDischargeRatePerHour(snapshotDao.getRecentSnapshots(120))
                rateCacheValid = true
            }
            cachedActiveRate
        } else {
            null
        }

        val timeRemaining = BatteryCalculator.calculateTimeEstimate(
            telemetry = raw,
            configuredCapacityMah = settings.configuredCapacityMah,
            recentRatePerHour = ratePerHour,
            activeDischargeRatePerHour = activeRatePerHour
        )

        return raw.copy(
            drainRatePerHour = ratePerHour,
            estimatedTimeRemainingSeconds = timeRemaining?.seconds,
            estimateSource = timeRemaining?.source
        )
    }

    private suspend fun recordSnapshot(telemetry: BatteryTelemetry, continuesObservation: Boolean) {
        val entity = BatterySnapshotEntity(
            timestamp = System.currentTimeMillis(),
            percentage = telemetry.percentage,
            status = telemetry.status.name,
            plugType = telemetry.plugType.name,
            voltageMv = telemetry.voltageMv,
            temperatureC = telemetry.temperatureC,
            currentNowMa = telemetry.currentNowMa,
            currentAverageMa = telemetry.currentAverageMa,
            powerWatts = telemetry.powerWatts,
            isScreenOn = telemetry.isScreenOn,
            fullChargeCapacityMah = telemetry.fullChargeCapacityMah,
            continuesObservation = continuesObservation
        )
        snapshotDao.insert(entity)
    }

    private suspend fun handleChargingSessionTracking(telemetry: BatteryTelemetry, now: Long, observingContinuously: Boolean) {
        val previous = sessionDao.getActiveSession()
        val activeSession = previous?.takeIf { session ->
            observingContinuously || session.lastSampleTime?.let { now - it in 0L..120_000L } == true
        }
        if (previous != null && activeSession == null) {
            sessionDao.update(previous.copy(
                endTime = previous.lastSampleTime ?: snapshotDao.lastChargingTime(previous.startTime, now) ?: previous.startTime,
                isCompleted = true
            ))
        }

        if (telemetry.isCharging) {
            val session = activeSession ?: ChargingSessionEntity(
                startTime = now,
                startPercentage = telemetry.percentage,
                endPercentage = telemetry.percentage,
                plugType = telemetry.plugType.name
            )
            val current = (telemetry.currentNowMa ?: telemetry.currentAverageMa)?.let { abs(it) }
            val power = when (current) {
                null -> null
                0 -> telemetry.voltageMv?.let { 0.0 }
                else -> BatteryCalculator.calculatePowerWatts(telemetry.voltageMv, current)
            }
            val currentCount = session.currentSampleCount + if (current != null) 1 else 0
            val currentTotal = session.currentTotalMa + (current ?: 0)
            val powerCount = session.powerSampleCount + if (power != null) 1 else 0
            val powerTotal = session.powerTotalWatts + (power ?: 0.0)
            val updatedSession = session.copy(
                endPercentage = telemetry.percentage,
                peakCurrentMa = max(session.peakCurrentMa, current ?: 0),
                avgCurrentMa = if (currentCount > 0) (currentTotal / currentCount).toInt() else session.avgCurrentMa,
                peakWattage = max(session.peakWattage, power ?: 0.0),
                avgWattage = if (powerCount > 0) powerTotal / powerCount else session.avgWattage,
                maxTemperatureC = telemetry.temperatureC?.let { max(session.maxTemperatureC, it) }
                    ?: session.maxTemperatureC,
                currentSampleCount = currentCount,
                currentTotalMa = currentTotal,
                powerSampleCount = powerCount,
                powerTotalWatts = powerTotal,
                lastSampleTime = now
            )
            if (activeSession == null) {
                sessionDao.insert(updatedSession)
            } else if (updatedSession != activeSession) {
                sessionDao.update(updatedSession)
            }
        } else if (activeSession != null) {
            sessionDao.update(
                activeSession.copy(
                    endTime = now,
                    endPercentage = telemetry.percentage,
                    isCompleted = true
                )
            )
        }
    }

    fun observeLatestFullCharge() = snapshotDao.observeLatestFullCharge()

    fun getSnapshotsInRange(durationMs: Long): Flow<List<BatterySnapshotEntity>> =
        snapshotDao.getSnapshotsInRange(durationMs)

    fun getAllChargingSessions(): Flow<List<ChargingSessionEntity>> =
        sessionDao.getAllSessions()

    private suspend fun pruneAccordingToRetention(days: Int) {
        val cutoff = System.currentTimeMillis() - (days * 24L * 60L * 60L * 1000L)
        database.withTransaction {
            snapshotDao.deleteOlderThan(cutoff)
            sessionDao.deleteOlderThan(cutoff)
        }
        rateCacheValid = false
        lastPruneElapsed = SystemClock.elapsedRealtime()
    }

    suspend fun clearAllHistory() = stateMutex.withLock {
        database.withTransaction {
            snapshotDao.deleteAll()
            sessionDao.deleteAll()
        }
        resetTrackingState()
    }

    private fun resetTrackingState() {
        lastSnapshotTimeMs = 0
        lastSnapshot = null
        rateCacheValid = false
        rateBaseline = null
    }

    suspend fun createBackupJson(): String = withContext(Dispatchers.IO) {
        val (snapshots, sessions) = stateMutex.withLock {
            database.withTransaction {
                snapshotDao.getAllSnapshotsList() to sessionDao.getAllSessionsList()
            }
        }
        val currentSettings = preferences.settings.value

        val settingsJson = JSONObject().apply {
            put("themeMode", currentSettings.themeMode.name)
            put("useDynamicColor", currentSettings.useDynamicColor)
            put("amoledMode", currentSettings.amoledMode)
            put("temperatureUnit", currentSettings.temperatureUnit.name)
            put("configuredCapacityMah", currentSettings.configuredCapacityMah)
            put("dataRetentionDays", currentSettings.dataRetentionDays)
            put("widgetRefreshMinutes", currentSettings.widgetRefreshInterval.minutes)
            put("samplingIntervalSeconds", currentSettings.samplingIntervalSeconds)
            put("enhancedRuntimeEstimation", currentSettings.enhancedRuntimeEstimation)
            put("lowBatteryAlertEnabled", currentSettings.lowBatteryAlertEnabled)
            put("lowBatteryThreshold", currentSettings.lowBatteryThreshold)
            put("fullChargeAlertEnabled", currentSettings.fullChargeAlertEnabled)
            put("fullChargeThreshold", currentSettings.fullChargeThreshold)
            put("highTempAlertEnabled", currentSettings.highTempAlertEnabled)
            put("highTempThresholdC", currentSettings.highTempThresholdC.toDouble())
            put("slowChargingAlertEnabled", currentSettings.slowChargingAlertEnabled)
            put("unusualDrainAlertEnabled", currentSettings.unusualDrainAlertEnabled)
            put("backgroundMonitoringEnabled", currentSettings.backgroundMonitoringEnabled)
        }

        val snapshotArray = JSONArray()
        snapshots.forEach { snapshot ->
            snapshotArray.put(JSONObject().apply {
                put("timestamp", snapshot.timestamp)
                put("percentage", snapshot.percentage)
                put("status", snapshot.status)
                put("plugType", snapshot.plugType)
                put("voltageMv", snapshot.voltageMv ?: JSONObject.NULL)
                put("temperatureC", snapshot.temperatureC?.toDouble() ?: JSONObject.NULL)
                put("currentNowMa", snapshot.currentNowMa ?: JSONObject.NULL)
                put("currentAverageMa", snapshot.currentAverageMa ?: JSONObject.NULL)
                put("powerWatts", snapshot.powerWatts ?: JSONObject.NULL)
                put("isScreenOn", snapshot.isScreenOn)
                put("fullChargeCapacityMah", snapshot.fullChargeCapacityMah ?: JSONObject.NULL)
                put("continuesObservation", snapshot.continuesObservation ?: JSONObject.NULL)
            })
        }

        val sessionArray = JSONArray()
        sessions.forEach { session ->
            sessionArray.put(JSONObject().apply {
                put("startTime", session.startTime)
                put("endTime", session.endTime ?: JSONObject.NULL)
                put("startPercentage", session.startPercentage)
                put("endPercentage", session.endPercentage)
                put("plugType", session.plugType)
                put("peakCurrentMa", session.peakCurrentMa)
                put("avgCurrentMa", session.avgCurrentMa)
                put("peakWattage", session.peakWattage)
                put("avgWattage", session.avgWattage)
                put("maxTemperatureC", session.maxTemperatureC.toDouble())
                put("isCompleted", session.isCompleted)
                put("currentSampleCount", session.currentSampleCount)
                put("currentTotalMa", session.currentTotalMa)
                put("powerSampleCount", session.powerSampleCount)
                put("powerTotalWatts", session.powerTotalWatts)
                put("lastSampleTime", session.lastSampleTime ?: JSONObject.NULL)
            })
        }

        JSONObject().apply {
            put("backupType", "battfo-backup")
            put("schemaVersion", 1)
            put("appName", "BattFo")
            put("appVersion", com.jbuilds.battfo.BuildConfig.VERSION_NAME)
            put("exportTime", System.currentTimeMillis())
            put("settings", settingsJson)
            put("batteryHistory", JSONObject().apply {
                put("snapshots", snapshotArray)
                put("chargingSessions", sessionArray)
            })
        }.toString(2)
    }

    suspend fun exportBackupToUri(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            val json = createBackupJson()
            context.contentResolver.openOutputStream(uri)?.use { output ->
                output.write(json.toByteArray(Charsets.UTF_8))
            } ?: return@withContext false
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
    }

    internal suspend fun readBackup(uri: Uri): PreparedBackup? = withContext(Dispatchers.IO) {
        try {
            val json = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                ?: return@withContext null
            parseBackup(json)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }

    suspend fun restoreBackupFromUri(uri: Uri): Boolean =
        readBackup(uri)?.let { restoreBackup(it) } ?: false

    suspend fun restoreBackupJson(jsonString: String): Boolean {
        val backup = withContext(Dispatchers.IO) {
            try {
                parseBackup(jsonString)
            } catch (_: org.json.JSONException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        }
        return backup?.let { restoreBackup(it) } ?: false
    }

    private fun parseBackup(jsonString: String): PreparedBackup {
        val root = JSONObject(jsonString)
        require(root.optString("backupType") == "battfo-backup")
        require(root.optInt("schemaVersion", -1) == 1)

        val settingsJson = root.getJSONObject("settings")
        val historyJson = root.getJSONObject("batteryHistory")
        val snapshotArray = historyJson.getJSONArray("snapshots")
        val sessionArray = historyJson.getJSONArray("chargingSessions")

        val themeMode = runCatching {
            com.example.model.ThemeMode.valueOf(
                settingsJson.optString("themeMode", com.example.model.ThemeMode.SYSTEM.name)
            )
        }.getOrDefault(com.example.model.ThemeMode.SYSTEM)

        val temperatureUnit = runCatching {
            com.example.model.TemperatureUnit.valueOf(
                settingsJson.optString("temperatureUnit", com.example.model.TemperatureUnit.CELSIUS.name)
            )
        }.getOrDefault(com.example.model.TemperatureUnit.CELSIUS)

        val restoredSettings = com.example.model.UserSettings(
            themeMode = themeMode,
            useDynamicColor = settingsJson.optBoolean("useDynamicColor", true),
            amoledMode = settingsJson.optBoolean("amoledMode", false),
            temperatureUnit = temperatureUnit,
            configuredCapacityMah = settingsJson.optInt("configuredCapacityMah", 4500),
            dataRetentionDays = settingsJson.optInt("dataRetentionDays", 7),
            widgetRefreshInterval = WidgetRefreshInterval.fromMinutes(settingsJson.optInt("widgetRefreshMinutes", 60)),
            samplingIntervalSeconds = settingsJson.optInt("samplingIntervalSeconds", 30),
            enhancedRuntimeEstimation = settingsJson.optBoolean("enhancedRuntimeEstimation", false),
            lowBatteryAlertEnabled = settingsJson.optBoolean("lowBatteryAlertEnabled", false),
            lowBatteryThreshold = settingsJson.optInt("lowBatteryThreshold", 20),
            fullChargeAlertEnabled = settingsJson.optBoolean("fullChargeAlertEnabled", false),
            fullChargeThreshold = settingsJson.optInt("fullChargeThreshold", 80),
            highTempAlertEnabled = settingsJson.optBoolean("highTempAlertEnabled", false),
            highTempThresholdC = settingsJson.optDouble("highTempThresholdC", 42.0).toFloat(),
            slowChargingAlertEnabled = settingsJson.optBoolean("slowChargingAlertEnabled", false),
            unusualDrainAlertEnabled = settingsJson.optBoolean("unusualDrainAlertEnabled", false),
            backgroundMonitoringEnabled = settingsJson.optBoolean("backgroundMonitoringEnabled", false)
        )

        val restoredSnapshots = buildList {
            for (i in 0 until snapshotArray.length()) {
                val obj = snapshotArray.getJSONObject(i)
                add(
                    BatterySnapshotEntity(
                        timestamp = obj.getLong("timestamp"),
                        percentage = obj.getInt("percentage").also { require(it in 0..100) },
                        status = obj.optString("status", "UNKNOWN"),
                        plugType = obj.optString("plugType", "UNPLUGGED"),
                        voltageMv = if (obj.isNull("voltageMv")) null else obj.getInt("voltageMv"),
                        temperatureC = if (obj.isNull("temperatureC")) null else obj.getDouble("temperatureC").toFloat(),
                        currentNowMa = if (obj.isNull("currentNowMa")) null else obj.getInt("currentNowMa"),
                        currentAverageMa = if (obj.isNull("currentAverageMa")) null else obj.getInt("currentAverageMa"),
                        powerWatts = if (obj.isNull("powerWatts")) null else obj.getDouble("powerWatts"),
                        isScreenOn = obj.optBoolean("isScreenOn", true),
                        fullChargeCapacityMah = obj.optLong("fullChargeCapacityMah").takeIf { it > 0 },
                        continuesObservation = if (obj.isNull("continuesObservation")) null else obj.getBoolean("continuesObservation")
                    )
                )
            }
        }

        val restoredSessions = buildList {
            for (i in 0 until sessionArray.length()) {
                val obj = sessionArray.getJSONObject(i)
                val startTime = obj.getLong("startTime")
                val lastSampleTime = if (obj.isNull("lastSampleTime")) null else obj.getLong("lastSampleTime")
                val endTime = if (obj.isNull("endTime")) null else obj.getLong("endTime")
                add(
                    ChargingSessionEntity(
                        startTime = startTime,
                        endTime = endTime ?: lastSampleTime ?: startTime,
                        startPercentage = obj.getInt("startPercentage").also { require(it in 0..100) },
                        endPercentage = obj.getInt("endPercentage").also { require(it in 0..100) },
                        plugType = obj.optString("plugType", "AC"),
                        peakCurrentMa = obj.optInt("peakCurrentMa", 0),
                        avgCurrentMa = obj.optInt("avgCurrentMa", 0),
                        peakWattage = obj.optDouble("peakWattage", 0.0),
                        avgWattage = obj.optDouble("avgWattage", 0.0),
                        maxTemperatureC = obj.optDouble("maxTemperatureC", 0.0).toFloat(),
                        isCompleted = true,
                        lastSampleTime = lastSampleTime,
                        currentSampleCount = obj.optLong("currentSampleCount", 0).also { require(it in 0..Int.MAX_VALUE.toLong()) },
                        currentTotalMa = obj.optLong("currentTotalMa", 0).also { require(it in 0..Int.MAX_VALUE.toLong() * 20_000) },
                        powerSampleCount = obj.optLong("powerSampleCount", 0).also { require(it in 0..Int.MAX_VALUE.toLong()) },
                        powerTotalWatts = obj.optDouble("powerTotalWatts", 0.0).also { require(it in 0.0..Int.MAX_VALUE * 200.0) }
                    )
                )
            }
        }

        return PreparedBackup(
            root.optLong("exportTime").takeIf { it > 0 },
            restoredSettings,
            restoredSnapshots,
            restoredSessions
        )
    }

    internal suspend fun restoreBackup(backup: PreparedBackup): Boolean = withContext(Dispatchers.IO) {
        try {
            stateMutex.withLock {
                database.withTransaction {
                    snapshotDao.deleteAll()
                    sessionDao.deleteAll()
                    if (backup.snapshots.isNotEmpty()) snapshotDao.insertAll(backup.snapshots)
                    if (backup.sessions.isNotEmpty()) sessionDao.insertAll(backup.sessions)
                }
                resetTrackingState()
                preferences.updateSettings(backup.settings)
            }
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
    }
}
