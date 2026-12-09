package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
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
        val low = reading != null && reading.percentage <= 15 && !plugged
        val accent = when {
            low -> colors.error
            reading?.isCharging == true -> colors.tertiary
            else -> colors.primary
        }
        val container = when {
            low -> colors.errorContainer
            reading?.isCharging == true -> colors.tertiaryContainer
            else -> colors.primaryContainer
        }
        val onContainer = when {
            low -> colors.onErrorContainer
            reading?.isCharging == true -> colors.onTertiaryContainer
            else -> colors.onPrimaryContainer
        }
        val coloredPill = !medium && !(dark && settings.amoledMode)
        val ink = if (coloredPill) onContainer else accent
        return RemoteViews(context.packageName, if (medium) R.layout.widget_medium else R.layout.widget_small).apply {
            setOnClickPendingIntent(R.id.widget_root, PendingIntent.getActivity(context, 0, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            setInt(R.id.widget_surface, "setColorFilter", (if (coloredPill) container else colors.surface).toArgb())
            setTextViewText(R.id.widget_level, reading?.let { "${it.percentage}%" } ?: "—")
            setTextColor(R.id.widget_level, ink.toArgb())
            setTextViewText(R.id.widget_status, status)
            setTextColor(R.id.widget_status, (if (medium || coloredPill) onContainer else colors.onSurface).toArgb())
            setImageViewResource(R.id.widget_icon, if (reading?.isCharging == true) R.drawable.widget_bolt else R.drawable.widget_cell)
            setInt(R.id.widget_icon, "setColorFilter", ink.toArgb())
            val track = ink.copy(alpha = 0.20f)
            setImageViewBitmap(R.id.widget_dial, gauge(reading?.percentage, ink.toArgb(), track.toArgb(), medium))
            if (medium) {
                setInt(R.id.widget_chip, "setColorFilter", container.toArgb())
            }
            if (medium && reading == null) {
                for (id in listOf(R.id.widget_estimate, R.id.widget_temperature, R.id.widget_time)) {
                    setViewVisibility(id, View.GONE)
                }
            }
            if (medium && reading != null) {
                val estimate = reading.estimatedTimeRemainingSeconds?.takeIf {
                    reading.isCharging || (!plugged && settings.enhancedRuntimeEstimation)
                }?.let {
                    val duration = BatteryCalculator.formatEstimatedDuration(it)
                    if (reading.isCharging) "Full in ~$duration" else "Active use  ~$duration"
                }
                val temperature = reading.temperatureC?.let {
                    val fahrenheit = settings.temperatureUnit == TemperatureUnit.FAHRENHEIT
                    String.format(Locale.getDefault(), "%.1f °%s",
                        if (fahrenheit) it * 9f / 5f + 32f else it, if (fahrenheit) "F" else "C")
                }
                for ((id, value) in listOf(R.id.widget_estimate to estimate, R.id.widget_temperature to temperature)) {
                    setViewVisibility(id, if (value == null) View.GONE else View.VISIBLE)
                    setTextViewText(id, value)
                    setTextColor(id, colors.onSurface.toArgb())
                }
                setContentDescription(R.id.widget_temperature, temperature?.let { "Battery temperature $it" })
                setTextViewText(R.id.widget_time, "Updated " + DateFormat.getTimeFormat(context).format(Date(reading.timestamp)))
                setTextColor(R.id.widget_time, colors.onSurfaceVariant.toArgb())
                setViewVisibility(R.id.widget_time, View.VISIBLE)
            }
        }
    }

    // Render only when the widget receives a reading. The launcher displays a static image.
    private fun gauge(level: Int?, accent: Int, track: Int, medium: Boolean): Bitmap {
        val pixels = if (medium) 192 else 80
        val bitmap = Bitmap.createBitmap(pixels, pixels, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(pixels / 100f, pixels / 100f)
        val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 6f
            strokeCap = Paint.Cap.ROUND
        }
        val filled = (level ?: 0).coerceIn(0, 100) * 12f / 100f
        for (segment in 0 until 12) {
            val start = 120f + segment * 26f
            pen.color = track
            canvas.drawArc(7f, 7f, 93f, 93f, start, 18f, false, pen)
            val fraction = (filled - segment).coerceIn(0f, 1f)
            if (fraction > 0f) {
                pen.color = accent
                canvas.drawArc(7f, 7f, 93f, 93f, start, fraction * 18f, false, pen)
            }
        }
        return bitmap
    }

}
