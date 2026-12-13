package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import com.example.BattFoApplication
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.entity.BatterySnapshotEntity
import com.example.data.local.entity.ChargingSessionEntity
import com.example.data.repository.PreparedBackup
import com.example.data.telemetry.DetailsHistory
import com.example.data.telemetry.summarizeDetailsHistory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import com.example.model.BatteryTelemetry
import com.example.model.TemperatureUnit
import com.example.model.UserSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class HistoryRange(val label: String, val durationMs: Long) {
    ONE_HOUR("1h", 1L * 60 * 60 * 1000),
    SIX_HOURS("6h", 6L * 60 * 60 * 1000),
    TWELVE_HOURS("12h", 12L * 60 * 60 * 1000),
    TWENTY_FOUR_HOURS("24h", 24L * 60 * 60 * 1000),
    SEVEN_DAYS("7d", 7L * 24 * 60 * 60 * 1000)
}

enum class HistoryMetric(val label: String) {
    PERCENTAGE("Battery %"),
    TEMPERATURE("Temperature"),
    VOLTAGE("Voltage"),
    CURRENT("Current"),
    POWER("Power")
}

class BatteryViewModel(application: Application) : AndroidViewModel(application) {
    val repository = (application as BattFoApplication).batteryRepository

    val currentTelemetry: StateFlow<BatteryTelemetry?> = repository.currentTelemetry

    val settings: StateFlow<UserSettings> = repository.preferences.settings

    private val _selectedRange = MutableStateFlow(HistoryRange.TWELVE_HOURS)
    val selectedRange: StateFlow<HistoryRange> = _selectedRange.asStateFlow()

    private val _selectedMetric = MutableStateFlow(HistoryMetric.PERCENTAGE)
    val selectedMetric: StateFlow<HistoryMetric> = _selectedMetric.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val historySnapshots: StateFlow<List<BatterySnapshotEntity>> = _selectedRange
        .flatMapLatest { range ->
            repository.getSnapshotsInRange(range.durationMs)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    internal val detailsHistory = combine(
        repository.getSnapshotsInRange(HistoryRange.TWENTY_FOUR_HOURS.durationMs),
        flow {
            while (true) {
                emit(Unit)
                delay(60_000L)
            }
        }
    ) { snapshots, _ ->
        summarizeDetailsHistory(snapshots, System.currentTimeMillis())
    }.flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), DetailsHistory())

    val latestFullCharge = repository.observeLatestFullCharge()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), null)

    val chargingSessions: StateFlow<List<ChargingSessionEntity>> = repository.getAllChargingSessions()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    fun setHistoryRange(range: HistoryRange) {
        _selectedRange.value = range
    }

    fun setHistoryMetric(metric: HistoryMetric) {
        _selectedMetric.value = metric
    }

    fun updateSettings(newSettings: UserSettings) {
        repository.preferences.updateSettings(newSettings)
    }

    fun resetSettings() {
        repository.preferences.resetSettings()
    }

    suspend fun clearAllHistory(): Boolean = try {
        repository.clearAllHistory()
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }

    private val _backupState = MutableStateFlow<BackupState>(BackupState.Idle)
    internal val backupState = _backupState.asStateFlow()

    fun exportBackup(uri: Uri) {
        runBackupOperation("Saving backup…") {
            if (repository.exportBackupToUri(uri)) BackupState.Message("Backup saved")
            else BackupState.Message("Couldn't save the backup. Choose a writable location.", error = true)
        }
    }

    fun previewBackup(uri: Uri) {
        runBackupOperation("Checking backup…") {
            repository.readBackup(uri)?.let { BackupState.Preview(it) }
                ?: BackupState.Message("Couldn't read this file as a BattFo backup.", error = true)
        }
    }

    fun confirmRestore() {
        val preview = _backupState.value as? BackupState.Preview ?: return
        runBackupOperation("Restoring backup…") {
            if (repository.restoreBackup(preview.backup)) BackupState.Message("Backup restored")
            else BackupState.Message("Couldn't restore the backup.", error = true)
        }
    }

    fun dismissBackupState() {
        if (_backupState.value !is BackupState.Working) _backupState.value = BackupState.Idle
    }

    private fun runBackupOperation(label: String, operation: suspend () -> BackupState) {
        if (_backupState.value is BackupState.Working) return
        _backupState.value = BackupState.Working(label)
        viewModelScope.launch { _backupState.value = operation() }
    }

    fun formatTemperature(tempC: Float?): String {
        if (tempC == null) return "Unavailable"
        return when (settings.value.temperatureUnit) {
            TemperatureUnit.CELSIUS -> String.format("%.1f °C", tempC)
            TemperatureUnit.FAHRENHEIT -> {
                val f = (tempC * 9f / 5f) + 32f
                String.format("%.1f °F", f)
            }
        }
    }
}

internal sealed interface BackupState {
    data object Idle : BackupState
    data class Working(val label: String) : BackupState
    data class Preview(val backup: PreparedBackup) : BackupState
    data class Message(val text: String, val error: Boolean = false) : BackupState
}
