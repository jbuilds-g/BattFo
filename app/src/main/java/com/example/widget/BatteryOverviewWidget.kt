package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.text.format.DateFormat
import android.util.SizeF
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import com.example.BattFoApplication
import com.example.MainActivity
import com.example.data.telemetry.BatteryCalculator
import com.example.model.BatteryHealth
import com.example.model.BatteryStatus
import com.example.model.BatteryTelemetry
import com.example.model.PlugType
import com.example.model.TemperatureUnit
import com.example.model.ThemeMode
import com.example.model.UserSettings
import com.example.ui.theme.battFoColors
import com.jbuilds.battfo.R
import java.util.Date
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.roundToInt

internal const val OPEN_CHARGING = "com.jbuilds.battfo.widget.CHARGING"
internal const val OPEN_DASHBOARD = "com.jbuilds.battfo.widget.DASHBOARD"
internal const val ACTION_REFRESH = "com.jbuilds.battfo.widget.REFRESH"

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
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED || intent.action == ACTION_REFRESH) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = intent.getIntArrayExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS)
                ?.takeIf { it.isNotEmpty() }
                ?: manager.getAppWidgetIds(ComponentName(context, javaClass))
            if (ids.isNotEmpty()) refresh(context, ids)
        } else {
            super.onReceive(context, intent)
        }
    }

    private fun refresh(context: Context, ids: IntArray) {
        val pending = goAsync()
        (context.applicationContext as BattFoApplication).widgetUpdates.refresh(ids) { pending?.finish() }
    }

    override fun onEnabled(context: Context) {
        (context.applicationContext as BattFoApplication).widgetUpdates.start()
    }

    override fun onDisabled(context: Context) {
        (context.applicationContext as BattFoApplication).widgetUpdates.stop()
    }
}

internal object BatteryOverviewWidget {
    private val minimum = SizeF(48f, 40f)

    @Suppress("DEPRECATION")
    fun publish(context: Context, ids: IntArray, reading: BatteryTelemetry?, settings: UserSettings) {
        val manager = AppWidgetManager.getInstance(context)
        val layouts = mutableMapOf<SizeF, RemoteViews>()
        val dials = mutableMapOf<Triple<Int, Int, Int>, Bitmap>()
        fun render(size: SizeF) = layouts.getOrPut(size) { layout(context, reading, settings, size, dials) }

        for (id in ids) {
            val options = manager.getAppWidgetOptions(id)
            val sizes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                options.getParcelableArrayList<SizeF>(AppWidgetManager.OPTION_APPWIDGET_SIZES)
                    .orEmpty().distinct().filter { it.width > 0 && it.height > 0 }
            } else emptyList()
            val views = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && sizes.size in 1..16) {
                RemoteViews(sizes.associateWith(::render))
            } else {
                fun reportedSize(widthKey: String, heightKey: String) = SizeF(
                    options.getInt(widthKey).takeIf { it > 0 }?.toFloat() ?: minimum.width,
                    options.getInt(heightKey).takeIf { it > 0 }?.toFloat() ?: minimum.height
                )
                val portrait = reportedSize(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
                val landscape = reportedSize(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
                if (portrait == landscape) render(portrait) else RemoteViews(render(landscape), render(portrait))
            }
            manager.updateAppWidget(id, views)
        }
    }

    internal fun layout(
        context: Context,
        reading: BatteryTelemetry?,
        settings: UserSettings,
        size: SizeF,
        dials: MutableMap<Triple<Int, Int, Int>, Bitmap> = mutableMapOf()
    ): RemoteViews {
        val dark = when (settings.themeMode) {
            ThemeMode.SYSTEM -> context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
            ThemeMode.DARK -> true
            ThemeMode.LIGHT -> false
        }
        val colors = battFoColors(context, dark, settings.useDynamicColor, settings.amoledMode)
        val plugged = reading?.isPluggedIn == true
        val status = when {
            reading == null -> "No reading"
            reading.status == BatteryStatus.FULL -> "Full"
            reading.isCharging -> "Charging"
            plugged -> "Plugged in"
            else -> "Unplugged"
        }
        val plugLabel = when (reading?.plugType) {
            PlugType.AC -> "AC"
            PlugType.USB -> "USB"
            PlugType.WIRELESS -> "Wireless"
            PlugType.DOCK -> "Dock"
            PlugType.UNPLUGGED, null -> null
        }
        val detailedStatus = when {
            reading?.isCharging == true && plugLabel != null -> "Charging · $plugLabel"
            plugged && reading?.status != BatteryStatus.FULL && plugLabel != null -> "Plugged · $plugLabel"
            else -> status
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
        val metrics = context.resources.displayMetrics
        fun dp(value: Float) = (metrics.density * value).roundToInt()
        fun sp(value: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value.toFloat(), metrics)
        // Leave a rounding allowance between the launcher's dp options and the inflated views.
        val width = dp(size.width) - dp(8f) - 2
        val height = dp(size.height) - dp(4f) - 2
        val strip = size.height < 80 && (size.width >= size.height || size.height < 56)
        val side = !strip && height >= dp(72f) && size.width >= 176 && size.width >= size.height * 1.45f
        val ring = !strip && width >= dp(72f) && height >= dp(72f)
        val row = strip || side
        val showRefresh = !strip && (side || ring) && width >= dp(140f) && height >= dp(120f)
        val topPad = if (showRefresh) dp(18f) else 0
        val usableHeight = height - topPad
        val largeFace = if (side) minOf(size.height - 16, size.width * 0.38f)
            else minOf(size.width - 12, size.height * 0.48f)
        val dialDp = if (Build.VERSION.SDK_INT >= 31) largeFace.coerceIn(72f, 136f) else 72f
        val dial = dp(dialDp)
        val level = reading?.let { "${it.percentage}%" } ?: "—"
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            fontFeatureSettings = "tnum"
        }
        val condensed = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        fun measure(text: String, textPx: Float, face: Typeface): Pair<Int, Int> {
            paint.typeface = face
            paint.textSize = textPx
            val font = paint.fontMetricsInt
            return ceil(paint.measureText(text)).toInt() + dp(2f) to (font.bottom - font.top + 2)
        }

        val levelWidth = if (ring) (dial * .68f).toInt() else width
        val levelHeight = if (ring) dial / 2 else usableHeight
        val levelSp = (if (ring) 32 else 23) downTo 8
        val levelSize = levelSp.firstOrNull {
            val (w, h) = measure(level, sp(it), condensed)
            w <= levelWidth && h <= levelHeight
        } ?: 8
        val (numberWidth, numberHeight) = measure(level, sp(levelSize), condensed)
        val miniIcon = !ring && numberWidth + dp(24f) <= width && dp(24f) <= usableHeight
        val faceWidth = if (ring) dial else numberWidth + (if (miniIcon) dp(24f) else 0)
        val faceHeight = if (ring) dial else maxOf(numberHeight, if (miniIcon) dp(24f) else 0)
        val gap = dp(6f)
        var freeWidth = if (row) width - faceWidth - gap else width
        var freeHeight = if (row) usableHeight else usableHeight - faceHeight - gap

        val amoledDark = dark && settings.amoledMode
        val coloredPill = strip && !amoledDark
        val heroCard = ring && !amoledDark
        val ink = if (coloredPill) onContainer else accent
        val faceInk = if (heroCard) onContainer else ink
        val bodyInk = if (coloredPill) onContainer else colors.onSurface
        val cardSurface = if (amoledDark) colors.surface else colors.surfaceContainerLow
        val tileSurface = if (amoledDark) colors.surfaceVariant else colors.surfaceContainerHigh
        val dialTrack = when {
            coloredPill || heroCard -> onContainer.copy(alpha = 0.22f)
            amoledDark -> colors.surfaceVariant
            else -> colors.surfaceContainerHighest
        }
        val resource = when {
            strip -> R.layout.widget_small
            side -> R.layout.widget_medium
            ring -> R.layout.widget_stack
            else -> R.layout.widget_narrow
        }
        return RemoteViews(context.packageName, resource).apply {
            val intent = widgetIntent(context, !strip, plugged)
            setOnClickPendingIntent(
                R.id.widget_root,
                PendingIntent.getActivity(
                    context,
                    0,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            setViewPadding(R.id.widget_body, dp(4f), dp(2f) + topPad, dp(4f), dp(2f))
            setInt(android.R.id.background, "setColorFilter", (if (coloredPill) container else cardSurface).toArgb())
            if (ring) {
                setInt(R.id.widget_face_bg, "setColorFilter", (if (amoledDark) colors.surfaceVariant else container).toArgb())
            }
            if (side || ring) {
                setViewVisibility(R.id.widget_refresh, if (showRefresh) View.VISIBLE else View.GONE)
                if (showRefresh) {
                    val refreshBg = if (amoledDark) colors.surfaceVariant else colors.surfaceContainerHighest
                    setInt(R.id.widget_refresh_bg, "setColorFilter", refreshBg.toArgb())
                    setInt(R.id.widget_refresh_icon, "setColorFilter", colors.onSurfaceVariant.toArgb())
                    val refreshIntent = Intent(context, BatteryWidgetReceiver::class.java).setAction(ACTION_REFRESH)
                    setOnClickPendingIntent(
                        R.id.widget_refresh,
                        PendingIntent.getBroadcast(
                            context,
                            1,
                            refreshIntent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                        )
                    )
                }
            }
            setTextViewText(R.id.widget_level, level)
            setTextColor(R.id.widget_level, faceInk.toArgb())
            setTextViewTextSize(R.id.widget_level, TypedValue.COMPLEX_UNIT_PX, sp(levelSize))
            setImageViewResource(R.id.widget_icon, if (reading?.isCharging == true) R.drawable.widget_bolt else R.drawable.widget_cell)
            setInt(R.id.widget_icon, "setColorFilter", faceInk.toArgb())
            if (!ring) setViewVisibility(R.id.widget_mini_gauge, if (miniIcon) View.VISIBLE else View.GONE)
            if (ring || miniIcon) {
                if (ring && Build.VERSION.SDK_INT >= 31) {
                    setViewLayoutWidth(R.id.widget_face, dialDp, TypedValue.COMPLEX_UNIT_DIP)
                    setViewLayoutHeight(R.id.widget_face, dialDp, TypedValue.COMPLEX_UNIT_DIP)
                }
                val pixels = if (ring) 192 else 64
                val dialImage = dials.getOrPut(Triple(faceInk.toArgb(), dialTrack.toArgb(), pixels)) {
                    gauge(reading?.percentage, faceInk.toArgb(), dialTrack.toArgb(), pixels)
                }
                setImageViewBitmap(R.id.widget_dial, dialImage)
            }
            setViewPadding(R.id.widget_details, if (row) gap else 0, if (row) 0 else gap, 0, 0)
            removeAllViews(R.id.widget_details)
            var count = 0
            fun addMetric(text: String, textSp: Int, color: Int, description: String = text, chip: Boolean = false): Boolean {
                val (w, h) = measure(text, sp(textSp), Typeface.DEFAULT)
                val horizontalGap = if (strip && count > 0) dp(8f) else 0
                val verticalGap = if (!strip && count > 0) dp(3f) else 0
                val insetX = if (chip) dp(8f) else 0
                val insetY = if (chip) dp(2f) else 0
                val usedWidth = w + horizontalGap + 2 * insetX
                val usedHeight = h + verticalGap + 2 * insetY
                if (usedWidth > freeWidth || usedHeight > freeHeight) return false
                val metric = RemoteViews(context.packageName, if (chip) R.layout.widget_state_chip else R.layout.widget_metric)
                if (chip) metric.setInt(R.id.widget_chip, "setColorFilter", container.toArgb())
                metric.setTextViewText(R.id.widget_value, text)
                metric.setTextViewTextSize(R.id.widget_value, TypedValue.COMPLEX_UNIT_PX, sp(textSp))
                metric.setTextColor(R.id.widget_value, color)
                metric.setContentDescription(R.id.widget_value, description)
                metric.setViewPadding(R.id.widget_value, horizontalGap + insetX, verticalGap + insetY, insetX, insetY)
                addView(R.id.widget_details, metric)
                if (strip) freeWidth -= usedWidth else freeHeight -= usedHeight
                count++
                return true
            }

            if (strip) {
                if (detailedStatus == status || !addMetric(detailedStatus, 13, ink.toArgb())) {
                    addMetric(status, 13, ink.toArgb())
                }
            } else {
                val chipAdded = (detailedStatus != status && addMetric(detailedStatus, 13, onContainer.toArgb(), chip = true)) ||
                    addMetric(status, 13, onContainer.toArgb(), chip = true)
                if (!chipAdded) addMetric(status, 13, ink.toArgb())
            }
            if (reading != null) {
                reading.estimatedTimeRemainingSeconds?.takeIf {
                    reading.isCharging || (!plugged && settings.enhancedRuntimeEstimation)
                }?.let {
                    val duration = BatteryCalculator.formatEstimatedDuration(it)
                    addMetric(if (reading.isCharging) "Full in ~$duration" else "Active use ~$duration", 13, bodyInk.toArgb())
                }
                val tempText = reading.temperatureC?.let {
                    val fahrenheit = settings.temperatureUnit == TemperatureUnit.FAHRENHEIT
                    String.format(
                        Locale.getDefault(),
                        "%.1f °%s",
                        if (fahrenheit) it * 9f / 5f + 32f else it,
                        if (fahrenheit) "F" else "C"
                    )
                }
                if (strip) {
                    tempText?.let { addMetric(it, 13, bodyInk.toArgb(), "Battery temperature $it") }
                    reading.voltageMv?.let {
                        val volts = String.format(Locale.getDefault(), "%.2f V", it / 1000.0)
                        addMetric(volts, 13, bodyInk.toArgb(), "Battery voltage $volts")
                    }
                } else {
                    val time = DateFormat.getTimeFormat(context).format(Date(reading.timestamp))
                    val timestampText = "Updated $time"
                    val (tsWidth, tsHeight) = measure(timestampText, sp(11), Typeface.DEFAULT)
                    val timestampFitsWidth = tsWidth <= freeWidth

                    val tileGap = dp(6f)
                    val rowGap = dp(4f)
                    val colWidth = (freeWidth - tileGap) / 2
                    val tilePadX = dp(8f)
                    val tilePadY = dp(4f)
                    val labelSp = 11
                    val mediumFace = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    val boldFace = Typeface.create("sans-serif-medium", Typeface.BOLD)
                    val labelH = measure("TEMP", sp(labelSp), mediumFace).second
                    val valueH = measure("88.8 °F", sp(13), boldFace).second
                    val tileHeight = labelH + dp(2f) + valueH + 2 * tilePadY
                    val tsReserved = if (timestampFitsWidth) tsHeight + dp(4f) else 0

                    val canUseTiles = freeWidth >= dp(156f) && colWidth >= dp(74f) &&
                        freeHeight >= tileHeight + rowGap + tsReserved

                    if (canUseTiles) {
                        val tiles = buildDetailTiles(
                            reading = reading,
                            tempText = tempText,
                            includePower = !reading.isCharging || timestampFitsWidth,
                            colors = colors,
                            amoledDark = amoledDark
                        ).filter { tile ->
                            measure(tile.label, sp(labelSp), mediumFace).first + 2 * tilePadX <= colWidth &&
                                measure(tile.value, sp(13), boldFace).first + 2 * tilePadX <= colWidth
                        }
                        var rowsAdded = 0
                        for (pair in tiles.chunked(2)) {
                            val neededH = tileHeight + rowGap
                            if (freeHeight - tsReserved < neededH) break
                            val rowViews = RemoteViews(context.packageName, R.layout.widget_tile_row).apply {
                                setViewPadding(R.id.widget_tile_row, 0, rowGap, 0, 0)
                            }
                            pair.forEachIndexed { index, tile ->
                                val tileView = RemoteViews(context.packageName, R.layout.widget_tile).apply {
                                    if (tile.pill) {
                                        setImageViewResource(R.id.widget_tile_bg, R.drawable.widget_pill)
                                    }
                                    setInt(R.id.widget_tile_bg, "setColorFilter", tile.bgColor ?: tileSurface.toArgb())
                                    setTextViewText(R.id.widget_tile_label, tile.label)
                                    setTextViewTextSize(R.id.widget_tile_label, TypedValue.COMPLEX_UNIT_PX, sp(labelSp))
                                    setTextColor(R.id.widget_tile_label, tile.labelColor ?: colors.onSurfaceVariant.toArgb())
                                    setTextViewText(R.id.widget_value, tile.value)
                                    setTextViewTextSize(R.id.widget_value, TypedValue.COMPLEX_UNIT_PX, sp(13))
                                    setTextColor(R.id.widget_value, tile.valueColor ?: bodyInk.toArgb())
                                    setContentDescription(R.id.widget_value, tile.description)
                                    setViewPadding(R.id.widget_tile_content, tilePadX, tilePadY, tilePadX, tilePadY)
                                }
                                rowViews.addView(R.id.widget_tile_row, tileView)
                                if (index == 0 && pair.size == 2) {
                                    rowViews.addView(R.id.widget_tile_row, RemoteViews(context.packageName, R.layout.widget_tile_spacer_gap))
                                } else if (pair.size == 1) {
                                    rowViews.addView(R.id.widget_tile_row, RemoteViews(context.packageName, R.layout.widget_tile_spacer_gap))
                                    rowViews.addView(R.id.widget_tile_row, RemoteViews(context.packageName, R.layout.widget_tile_spacer))
                                }
                            }
                            addView(R.id.widget_details, rowViews)
                            freeHeight -= neededH
                            rowsAdded++
                            count++
                        }
                        if (rowsAdded > 0 || timestampFitsWidth) {
                            addMetric(timestampText, 11, colors.onSurfaceVariant.toArgb())
                        }
                    } else {
                        tempText?.let { addMetric(it, 13, bodyInk.toArgb(), "Battery temperature $it") }
                        val timestampFits = addMetric(timestampText, 11, colors.onSurfaceVariant.toArgb())
                        if (timestampFits && reading.isCharging) reading.powerWatts?.let {
                            val watts = String.format(Locale.getDefault(), "%.1f W", it)
                            addMetric(watts, 13, bodyInk.toArgb(), "Charging power $watts at $time")
                        }
                        reading.voltageMv?.let {
                            val volts = String.format(Locale.getDefault(), "%.2f V", it / 1000.0)
                            addMetric(volts, 12, colors.onSurfaceVariant.toArgb(), "Battery voltage $volts")
                        }
                        (reading.currentNowMa ?: reading.currentAverageMa)?.let { ma ->
                            val formatted = String.format(Locale.getDefault(), "%+d mA", ma)
                            addMetric(formatted, 12, colors.onSurfaceVariant.toArgb(), "Battery current $formatted")
                        }
                        reading.chargeCounterMah?.let { mah ->
                            val formatted = String.format(Locale.getDefault(), "%,d mAh", mah)
                            addMetric(formatted, 12, colors.onSurfaceVariant.toArgb(), "Remaining charge $formatted")
                        }
                        formatHealth(reading.health)?.let { healthLabel ->
                            addMetric("Health: $healthLabel", 12, colors.onSurfaceVariant.toArgb())
                        }
                    }
                }
            }
            setViewVisibility(R.id.widget_details, if (count > 0) View.VISIBLE else View.GONE)
            setContentDescription(R.id.widget_level, "$level, $status")
        }
    }

    // Render only when the widget receives a reading. The launcher displays a static image.
    private fun gauge(level: Int?, accent: Int, track: Int, pixels: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(pixels, pixels, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(pixels / 100f, pixels / 100f)
        val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 10.5f
            strokeCap = Paint.Cap.ROUND
        }
        val filled = (level ?: 0).coerceIn(0, 100) * 12f / 100f
        for (segment in 0 until 12) {
            val start = 120f + segment * 26f
            pen.color = track
            canvas.drawArc(9f, 9f, 91f, 91f, start, 18f, false, pen)
            val fraction = (filled - segment).coerceIn(0f, 1f)
            if (fraction > 0f) {
                pen.color = accent
                canvas.drawArc(9f, 9f, 91f, 91f, start, fraction * 18f, false, pen)
            }
        }
        return bitmap
    }

    private data class MetricTile(
        val label: String,
        val value: String,
        val description: String,
        val bgColor: Int? = null,
        val valueColor: Int? = null,
        val labelColor: Int? = null,
        val pill: Boolean = false
    )

    private fun buildDetailTiles(
        reading: BatteryTelemetry,
        tempText: String?,
        includePower: Boolean,
        colors: androidx.compose.material3.ColorScheme,
        amoledDark: Boolean
    ): List<MetricTile> {
        val tiles = mutableListOf<MetricTile>()
        val tempAlert = !amoledDark && reading.temperatureC != null && (reading.temperatureC >= 40f || reading.temperatureC <= 5f)
        val highlightTemp = !amoledDark && !reading.isCharging
        tempText?.let {
            tiles += MetricTile(
                label = "TEMP",
                value = it,
                description = "Battery temperature $it",
                bgColor = when {
                    tempAlert -> colors.errorContainer.toArgb()
                    highlightTemp -> colors.secondaryContainer.toArgb()
                    else -> null
                },
                valueColor = when {
                    tempAlert -> colors.onErrorContainer.toArgb()
                    highlightTemp -> colors.onSecondaryContainer.toArgb()
                    else -> null
                },
                labelColor = when {
                    tempAlert -> colors.onErrorContainer.toArgb()
                    highlightTemp -> colors.onSecondaryContainer.toArgb()
                    else -> null
                },
                pill = tempAlert || highlightTemp
            )
        }
        if (includePower) {
            reading.powerWatts?.let {
                val watts = String.format(Locale.getDefault(), "%.1f W", it)
                val highlightPower = !amoledDark && reading.isCharging
                tiles += MetricTile(
                    label = "POWER",
                    value = watts,
                    description = if (reading.isCharging) "Charging power $watts" else "Power draw $watts",
                    bgColor = if (highlightPower) colors.secondaryContainer.toArgb() else null,
                    valueColor = if (highlightPower) colors.onSecondaryContainer.toArgb() else null,
                    labelColor = if (highlightPower) colors.onSecondaryContainer.toArgb() else null,
                    pill = highlightPower
                )
            }
        }
        (reading.currentNowMa ?: reading.currentAverageMa)?.let { ma ->
            val current = String.format(Locale.getDefault(), "%+d mA", ma)
            tiles += MetricTile("CURRENT", current, "Battery current $current")
        }
        reading.voltageMv?.let { mv ->
            val volts = String.format(Locale.getDefault(), "%.2f V", mv / 1000.0)
            tiles += MetricTile("VOLTAGE", volts, "Battery voltage $volts")
        }
        reading.chargeCounterMah?.let { mah ->
            val charge = String.format(Locale.getDefault(), "%,d mAh", mah)
            tiles += MetricTile("CHARGE", charge, "Remaining charge $charge")
        }
        formatHealth(reading.health)?.let { healthLabel ->
            tiles += MetricTile("HEALTH", healthLabel, "Battery health $healthLabel")
        }
        reading.cycleCount?.let { cycles ->
            val text = "$cycles"
            tiles += MetricTile("CYCLES", text, "Battery cycle count $cycles")
        }
        reading.thermalStatus?.takeIf { it.isNotBlank() }?.let { thermal ->
            tiles += MetricTile("THERMAL", thermal, "Thermal status $thermal")
        }
        return tiles
    }

    private fun formatHealth(health: BatteryHealth): String? = when (health) {
        BatteryHealth.GOOD -> "Good"
        BatteryHealth.OVERHEAT -> "Overheat"
        BatteryHealth.COLD -> "Cold"
        BatteryHealth.OVER_VOLTAGE -> "Over voltage"
        BatteryHealth.DEAD -> "Dead"
        BatteryHealth.UNSPECIFIED_FAILURE -> "Failure"
        BatteryHealth.UNKNOWN -> null
    }
}