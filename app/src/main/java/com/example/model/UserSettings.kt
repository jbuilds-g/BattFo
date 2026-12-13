package com.example.model

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK
}

enum class TemperatureUnit {
    CELSIUS,
    FAHRENHEIT
}

enum class WidgetRefreshInterval(val minutes: Int) {
    OFF(0), FIFTEEN_MINUTES(15), THIRTY_MINUTES(30), HOURLY(60);

    companion object {
        fun fromMinutes(minutes: Int) = entries.firstOrNull { it.minutes == minutes } ?: HOURLY
    }
}

data class UserSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val useDynamicColor: Boolean = true,
    val amoledMode: Boolean = false,
    val temperatureUnit: TemperatureUnit = TemperatureUnit.CELSIUS,
    val configuredCapacityMah: Int = 4500,
    val dataRetentionDays: Int = 7,
    val samplingIntervalSeconds: Int = 30,
    val enhancedRuntimeEstimation: Boolean = false,
    val lowBatteryAlertEnabled: Boolean = false,
    val lowBatteryThreshold: Int = 20,
    val fullChargeAlertEnabled: Boolean = false,
    val fullChargeThreshold: Int = 80,
    val highTempAlertEnabled: Boolean = false,
    val highTempThresholdC: Float = 42.0f,
    val slowChargingAlertEnabled: Boolean = false,
    val unusualDrainAlertEnabled: Boolean = false,
    val backgroundMonitoringEnabled: Boolean = false,
    val widgetRefreshInterval: WidgetRefreshInterval = WidgetRefreshInterval.HOURLY
) {
    val effectiveWidgetRefreshInterval: WidgetRefreshInterval
        get() = if (backgroundMonitoringEnabled) WidgetRefreshInterval.OFF else widgetRefreshInterval
}
