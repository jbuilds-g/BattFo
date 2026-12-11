package com.example.widget

import android.content.Context
import com.example.model.BatteryHealth
import com.example.model.BatteryStatus
import com.example.model.BatteryTelemetry
import com.example.model.PlugType
import org.json.JSONObject

/** Keep one successful widget reading across launcher and app process restarts. */
internal class WidgetSampleCache(context: Context) {
    private val prefs = context.getSharedPreferences("widget_sample", Context.MODE_PRIVATE)

    fun save(sample: BatteryTelemetry) {
        val json = JSONObject().apply {
            put("timestamp", sample.timestamp)
            put("percentage", sample.percentage)
            put("status", sample.status.name)
            put("plug", sample.plugType.name)
            put("health", sample.health.name)
            put("voltage", sample.voltageMv)
            put("temperature", sample.temperatureC?.toDouble())
            put("current", sample.currentNowMa)
            put("average", sample.currentAverageMa)
            put("power", sample.powerWatts)
            put("charge", sample.chargeCounterUah)
            put("cycles", sample.cycleCount)
            put("thermal", sample.thermalStatus)
            put("estimate", sample.estimatedTimeRemainingSeconds)
        }
        prefs.edit().putString("reading", json.toString()).apply()
    }

    fun load(): BatteryTelemetry? {
        val data = prefs.getString("reading", null) ?: return null
        return runCatching {
            with(JSONObject(data)) {
                BatteryTelemetry(
                    timestamp = getLong("timestamp"), percentage = getInt("percentage"),
                    status = BatteryStatus.valueOf(getString("status")), plugType = PlugType.valueOf(getString("plug")),
                    health = BatteryHealth.valueOf(getString("health")),
                    voltageMv = if (has("voltage")) getInt("voltage") else null,
                    temperatureC = if (has("temperature")) getDouble("temperature").toFloat() else null,
                    currentNowMa = if (has("current")) getInt("current") else null,
                    currentAverageMa = if (has("average")) getInt("average") else null,
                    powerWatts = if (has("power")) getDouble("power") else null,
                    chargeCounterUah = if (has("charge")) getLong("charge") else null,
                    cycleCount = if (has("cycles")) getInt("cycles") else null,
                    thermalStatus = if (has("thermal")) getString("thermal") else null,
                    estimatedTimeRemainingSeconds = if (has("estimate")) getLong("estimate") else null
                )
            }
        }.getOrNull()
    }
}
