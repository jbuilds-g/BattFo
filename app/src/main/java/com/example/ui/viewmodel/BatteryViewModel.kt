package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import com.example.BattFoApplication
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.local.entity.BatterySnapshotEntity
import com.example.data.local.entity.ChargingSessionEntity
import com.example.model.BatteryTelemetry
import com.example.model.TemperatureUnit
import com.example.model.UserSettings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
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
            flow {
                while (true) {
                    emit(System.currentTimeMillis() - range.durationMs)
                    delay(60_000L)
                }
            }.flatMapLatest(repository::getSnapshotsSince)
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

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

    fun clearAllHistory() {
        viewModelScope.launch {
            repository.clearAllHistory()
        }
    }

    suspend fun createBackupJson(): String = repository.createBackupJson()

    suspend fun restoreBackupJson(jsonString: String): Boolean = repository.restoreBackupJson(jsonString)

    suspend fun exportBackupToUri(uri: Uri): Boolean = repository.exportBackupToUri(uri)

    suspend fun restoreBackupFromUri(uri: Uri): Boolean = repository.restoreBackupFromUri(uri)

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
