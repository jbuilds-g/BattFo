package com.example.widget

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.text.format.DateFormat
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Alignment
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.example.BattFoApplication
import com.example.MainActivity
import com.example.data.telemetry.BatteryCalculator
import com.example.model.BatteryStatus
import com.example.model.TemperatureUnit
import com.example.model.ThemeMode
import com.example.ui.theme.battFoColors
import java.util.Date
import java.util.Locale

internal const val OPEN_CHARGING = "com.jbuilds.battfo.widget.CHARGING"
internal const val OPEN_DASHBOARD = "com.jbuilds.battfo.widget.DASHBOARD"

internal fun widgetIntent(context: Context, medium: Boolean, plugged: Boolean): Intent =
    Intent(context, MainActivity::class.java)
        .setAction(if (medium && plugged) OPEN_CHARGING else OPEN_DASHBOARD)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)

class BatteryWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = BatteryOverviewWidget()

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        (context.applicationContext as BattFoApplication).widgetUpdates.start()
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        (context.applicationContext as BattFoApplication).widgetUpdates.stop()
    }
}

class BatteryOverviewWidget : GlanceAppWidget() {
    private val mediumSize = DpSize(210.dp, 110.dp)
    override val sizeMode = SizeMode.Responsive(setOf(DpSize(110.dp, 48.dp), mediumSize))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.applicationContext as BattFoApplication
        val repository = app.batteryRepository
        val initial = repository.readWidgetSample()
        provideContent {
            val settings by repository.preferences.settings.collectAsState()
            val live by app.widgetUpdates.sample.collectAsState()
            val reading = live?.takeIf { initial == null || it.timestamp >= initial.timestamp } ?: initial
            val size = LocalSize.current
            val medium = size.width >= mediumSize.width && size.height >= mediumSize.height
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
            val body = TextStyle(color = ColorProvider(colors.onSurface), fontSize = if (medium) 14.sp else 12.sp)
            Column(
                modifier = GlanceModifier.fillMaxSize().appWidgetBackground().cornerRadius(20.dp)
                    .background(ColorProvider(colors.surface)).clickable(actionStartActivity(intent))
                    .padding(horizontal = if (medium) 14.dp else 8.dp, vertical = if (medium) 6.dp else 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(reading?.let { "${it.percentage}%" } ?: "—",
                        style = TextStyle(color = ColorProvider(colors.primary), fontSize = if (medium) 30.sp else 21.sp,
                            fontWeight = FontWeight.Bold), maxLines = 1)
                    if (medium) Text(status, GlanceModifier.padding(start = 8.dp), style = body, maxLines = 1)
                }
                if (!medium) Text(status, style = body, maxLines = 1)
                if (reading != null) {
                    androidx.glance.appwidget.LinearProgressIndicator(
                        progress = reading.percentage / 100f,
                        modifier = GlanceModifier.fillMaxWidth().height(3.dp),
                        color = ColorProvider(colors.primary),
                        backgroundColor = ColorProvider(colors.surfaceVariant)
                    )
                    if (medium) {
                        reading.estimatedTimeRemainingSeconds?.takeIf {
                            reading.isCharging || (!plugged && settings.enhancedRuntimeEstimation)
                        }?.let {
                            val duration = BatteryCalculator.formatEstimatedDuration(it)
                            Text(if (reading.isCharging) "Full in ~$duration" else "Active use  ~$duration", style = body)
                        }
                        reading.temperatureC?.let {
                            val fahrenheit = settings.temperatureUnit == TemperatureUnit.FAHRENHEIT
                            val temp = if (fahrenheit) it * 9f / 5f + 32f else it
                            Text(String.format(Locale.getDefault(), "Battery temperature  %.1f °%s", temp,
                                if (fahrenheit) "F" else "C"), style = body)
                        }
                        val time = DateFormat.getTimeFormat(context).format(Date(reading.timestamp))
                        Text("Updated $time", style = TextStyle(color = ColorProvider(colors.onSurfaceVariant), fontSize = 12.sp))
                    }
                }
            }
        }
    }
}
