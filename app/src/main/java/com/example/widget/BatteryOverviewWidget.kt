package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.text.format.DateFormat
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import com.example.BattFoApplication
import com.example.MainActivity
import com.example.data.telemetry.BatteryCalculator
import com.example.model.BatteryStatus
import com.example.model.BatteryTelemetry
import com.example.model.TemperatureUnit
import com.example.model.ThemeMode
import com.example.model.UserSettings
import com.example.ui.theme.battFoColors
import com.jbuilds.battfo.R
import java.util.Date
import java.util.Locale

internal const val OPEN_CHARGING = "com.jbuilds.battfo.widget.CHARGING"
internal const val OPEN_DASHBOARD = "com.jbuilds.battfo.widget.DASHBOARD"

internal fun widgetIntent(context: Context, medium: Boolean, plugged: Boolean): Intent =
    Intent(context, MainActivity::class.java)
        .setAction(if (medium && plugged) OPEN_CHARGING else OPEN_DASHBOARD)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

class BatteryWidgetReceiver : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        refresh(context, ids)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        refresh(context, intArrayOf(id))
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(android.content.ComponentName(context, javaClass))
            if (ids.isNotEmpty()) refresh(context, ids)
        } else super.onReceive(context, intent)
    }

    private fun refresh(context: Context, ids: IntArray) {
        val pending = goAsync()
        (context.applicationContext as BattFoApplication).widgetUpdates.refresh(ids) { pending.finish() }
    }

    override fun onEnabled(context: Context) {
        (context.applicationContext as BattFoApplication).widgetUpdates.start()
    }

    override fun onDisabled(context: Context) {
        (context.applicationContext as BattFoApplication).widgetUpdates.stop()
    }
}

internal object BatteryOverviewWidget {
    fun publish(context: Context, ids: IntArray, reading: BatteryTelemetry?, settings: UserSettings) {
        if (ids.isEmpty()) return
        val manager = AppWidgetManager.getInstance(context)
        val small = layout(context, reading, settings, false)
        val medium = layout(context, reading, settings, true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            manager.updateAppWidget(ids, RemoteViews(mapOf(SizeF(110f, 40f) to small, SizeF(210f, 110f) to medium)))
        } else {
            for (id in ids) {
                val options = manager.getAppWidgetOptions(id)
                fun fits(widthKey: String, heightKey: String) =
                    options.getInt(widthKey) >= 210 && options.getInt(heightKey) >= 110
                val portrait = fits(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
                val landscape = fits(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
                manager.updateAppWidget(id, RemoteViews(if (landscape) medium else small, if (portrait) medium else small))
            }
        }
    }

    internal fun layout(context: Context, reading: BatteryTelemetry?, settings: UserSettings, medium: Boolean): RemoteViews {
        val dark = when (settings.themeMode) {
            ThemeMode.SYSTEM -> context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            ThemeMode.DARK -> true
            ThemeMode.LIGHT -> false
        }
        val colors = battFoColors(context, dark, settings.useDynamicColor, settings.amoledMode)
        val plugged = reading?.isPluggedIn == true
        val intent = widgetIntent(context, medium, plugged)
        val status = when {
            reading == null -> "No reading"
            reading.status == BatteryStatus.FULL -> "Full"
            reading.isCharging -> "Charging"
            plugged -> "Plugged in"
            else -> "Unplugged"
        }
        return RemoteViews(context.packageName, if (medium) R.layout.widget_medium else R.layout.widget_small).apply {
            setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivity(context, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            setInt(R.id.widget_surface, "setColorFilter", colors.surface.toArgb())
            setTextViewText(R.id.widget_level, reading?.let { "${it.percentage}%" } ?: "—")
            setTextColor(R.id.widget_level, colors.primary.toArgb())
            setTextViewText(R.id.widget_status, status)
            setTextColor(R.id.widget_status, colors.onSurface.toArgb())
            setViewVisibility(R.id.widget_progress, if (reading == null) View.GONE else View.VISIBLE)
            setProgressBar(R.id.widget_progress, 100, reading?.percentage ?: 0, false)
            if (medium && reading != null) {
                val estimate = reading.estimatedTimeRemainingSeconds?.takeIf {
                    reading.isCharging || (!plugged && settings.enhancedRuntimeEstimation)
                }?.let {
                    val duration = BatteryCalculator.formatEstimatedDuration(it)
                    if (reading.isCharging) "Full in ~$duration" else "Active use  ~$duration"
                }
                val temperature = reading.temperatureC?.let {
                    val fahrenheit = settings.temperatureUnit == TemperatureUnit.FAHRENHEIT
                    String.format(Locale.getDefault(), "Battery temperature  %.1f °%s",
                        if (fahrenheit) it * 9f / 5f + 32f else it, if (fahrenheit) "F" else "C")
                }
                for ((id, value) in listOf(R.id.widget_estimate to estimate, R.id.widget_temperature to temperature)) {
                    setViewVisibility(id, if (value == null) View.GONE else View.VISIBLE)
                    setTextViewText(id, value)
                    setTextColor(id, colors.onSurface.toArgb())
                }
                setTextViewText(R.id.widget_time, "Updated " + DateFormat.getTimeFormat(context).format(Date(reading.timestamp)))
                setTextColor(R.id.widget_time, colors.onSurfaceVariant.toArgb())
                setViewVisibility(R.id.widget_time, View.VISIBLE)
            }
        }
    }
}
