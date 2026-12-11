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
import android.graphics.Path
import android.graphics.RectF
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
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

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
        val totalW = dp(size.width) - 4
        val totalH = dp(size.height) - 4
        val level = reading?.let { "${it.percentage}%" } ?: "—"
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { fontFeatureSettings = "tnum" }
        val condensed = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        val mediumFace = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        val boldFace = Typeface.create("sans-serif-medium", Typeface.BOLD)
        fun measure(text: String, sizeSp: Int, face: Typeface): Pair<Int, Int> {
            paint.typeface = face
            paint.textSize = sp(sizeSp)
            val font = paint.fontMetricsInt
            // The widget TextViews disable font padding. Top/bottom include padding
            // above ascent and below descent, which adds up across stacked cards.
            val lineHeight = maxOf(font.descent - font.ascent + dp(3f).coerceAtLeast(4), font.bottom - font.top)
            return ceil(paint.measureText(text)).toInt() + dp(2f) to lineHeight
        }

        val amoledDark = dark && settings.amoledMode
        val cardSurface = if (amoledDark) colors.surface else colors.surfaceContainerLow
        val trackSurface = if (amoledDark) colors.surfaceVariant else colors.surfaceContainerHighest
        val tileSurface = if (amoledDark) colors.surfaceVariant else colors.surfaceContainerHigh
        val ink = accent
        val bodyInk = colors.onSurface
        val detailedStatusWidth = measure(detailedStatus, 13, Typeface.DEFAULT).first
        val levelMetrics = (8..40).associateWith { measure(level, it, condensed) }
        val details = mutableListOf<Detail>()
        fun line(value: String, description: String = value, font: Int = 13, tile: MetricTile? = null) {
            val (w, h) = measure(value, font, Typeface.DEFAULT)
            val tw = tile?.let {
                val labelWidth = measure(it.label, 11, mediumFace).first
                maxOf(labelWidth, measure(it.value, 13, boldFace).first) + 2 * dp(8f)
            } ?: 0
            details += Detail(value, description, font, w, h, tile, tw)
        }
        line(status)
        if (reading != null) {
            val time = DateFormat.getTimeFormat(context).format(Date(reading.timestamp))
            val fullDate = DateFormat.getDateFormat(context).format(Date(reading.timestamp))
            val sampledAt = if (android.text.format.DateUtils.isToday(reading.timestamp)) time else "$fullDate $time"
            val tempText = reading.temperatureC?.let {
                val fahrenheit = settings.temperatureUnit == TemperatureUnit.FAHRENHEIT
                String.format(Locale.getDefault(), "%.1f °%s", if (fahrenheit) it * 9f / 5f + 32f else it, if (fahrenheit) "F" else "C")
            }
            reading.estimatedTimeRemainingSeconds?.takeIf {
                reading.isCharging || (!plugged && settings.enhancedRuntimeEstimation)
            }?.let {
                val duration = BatteryCalculator.formatEstimatedDuration(it)
                line(if (reading.isCharging) "Full in ~$duration" else "Active use ~$duration")
            }
            for (tile in buildDetailTiles(reading, tempText, sampledAt, colors, amoledDark)) {
                line(tile.value, tile.description, tile = tile)
            }
            line("Updated $sampledAt", font = 11)
        }
        val minTileHeight = measure("Temperature", 11, mediumFace).second + dp(2f) +
            measure("88.8 °F", 13, boldFace).second + 2 * dp(6f)
        val gap = dp(6f)
        val refreshSize = dp(48f)
        val canShowRefresh = totalW >= dp(140f) && totalH >= dp(120f)
        val preferredStrip = size.height < 80 && (size.width >= size.height || size.height < 56)
        val preferredSide = size.width >= size.height * 1.45f
        var best: Fit? = null
        fun consider(shape: Shape, dialDp: Float, showRefresh: Boolean, mini: Boolean) {
            val row = shape == Shape.STRIP || shape == Shape.SIDE
            val ring = shape == Shape.SIDE || shape == Shape.STACK
            val padX = if (ring) dp(8f) else dp(4f)
            val padY = if (ring) dp(8f) else dp(2f)
            val dial = dp(dialDp)
            val topReserve = if (showRefresh && shape == Shape.STACK && dial > totalW - 2 * refreshSize) {
                (refreshSize - padY).coerceAtLeast(0)
            } else 0
            val usableWidth = totalW - 2 * padX
            val usableHeight = totalH - 2 * padY - topReserve
            if (usableWidth <= 0 || usableHeight <= 0) return
            if (ring && (dial > usableWidth || dial > usableHeight)) return
            val numberWidth = if (ring) (dial * .68f).toInt() else usableWidth - dp(if (mini) 30f else 4f)
            val numberHeight = if (ring) dial / 2 else usableHeight
            val levelSize = ((if (ring) 40 else 23) downTo 8).firstOrNull {
                val (w, h) = levelMetrics.getValue(it)
                w <= numberWidth && h <= numberHeight
            } ?: return
            val (w, h) = levelMetrics.getValue(levelSize)
            val faceWidth = if (ring) dial else w + dp(if (mini) 30f else 4f)
            val faceHeight = if (ring) dial else maxOf(h, if (mini) dp(26f) else 0)
            if (faceHeight > usableHeight) return
            val spaceW = if (row) usableWidth - faceWidth - gap else usableWidth
            var spaceH = if (row) usableHeight else usableHeight - faceHeight - gap
            var remainingW = spaceW
            var usedH = 0
            val rows = mutableListOf<DetailRow>()
            // A higher-priority reading outweighs every combination of lower-priority readings.
            var score = 0
            var showsSampleTime = false
            val strip = shape == Shape.STRIP
            for ((index, detail) in details.withIndex()) {
                val tile = detail.tile
                val rowGap = if (!strip && rows.isNotEmpty()) gap else 0
                val inCorner = showRefresh && shape == Shape.SIDE && (padY + usedH + rowGap) < refreshSize
                val rowSpaceW = if (inCorner) (spaceW - refreshSize).coerceAtLeast(0) else spaceW
                val rowHalfW = (rowSpaceW - gap) / 2
                // In a one-line widget the level, state and optional estimate are enough.
                if (tile != null && (strip || detail.tileWidth > rowSpaceW)) continue
                if (detail.font == 11 && (strip || showsSampleTime)) continue
                val previousRow = rows.lastOrNull()
                val pairInCorner = previousRow?.tiles == true && previousRow.items.size == 1 && previousRow.endReserved
                val pairHalfW = if (pairInCorner) ((spaceW - refreshSize).coerceAtLeast(0) - gap) / 2 else rowHalfW
                val pair = tile != null && detail.tileWidth <= pairHalfW && previousRow?.tiles == true &&
                    previousRow.items.size == 1 && previousRow.items.first().tileWidth <= pairHalfW &&
                    (!inCorner || previousRow.endReserved)
                val stripGap = if (strip && rows.isNotEmpty()) dp(8f) else 0
                val chip = index == 0 && shape != Shape.STRIP
                val insetX = if (chip) dp(8f) else 0
                val insetY = if (chip) dp(2f) else 0
                val itemH = if (tile != null) minTileHeight else detail.height + 2 * insetY
                if (!pair && (itemH + rowGap > spaceH ||
                    (tile == null && detail.width + 2 * insetX + stripGap > (if (strip) remainingW else rowSpaceW)))) continue
                if (pair) {
                    rows.last().items.add(detail)
                } else {
                    rows += DetailRow(mutableListOf(detail), tile != null, chip, rowGap, stripGap, inCorner)
                    if (shape == Shape.STRIP) remainingW -= detail.width + stripGap
                    else {
                        spaceH -= itemH + rowGap
                        usedH += itemH + rowGap
                    }
                }
                if (tile != null && tile.showsSampleTime) showsSampleTime = true
                score = score or (1 shl (details.lastIndex - index))
            }
            val statusRow = rows.firstOrNull()
            if (detailedStatus != status && statusRow != null && statusRow.items.first() == details.first()) {
                val rowAvail = if (statusRow.endReserved) (spaceW - refreshSize).coerceAtLeast(0) else spaceW
                val widthAvailable = if (shape == Shape.STRIP) remainingW + details.first().width
                    else rowAvail - 2 * dp(8f)
                if (detailedStatusWidth <= widthAvailable) {
                    statusRow.items[0] = details.first().copy(value = detailedStatus, description = detailedStatus, width = detailedStatusWidth)
                }
            }
            val preferred = when (shape) {
                Shape.STRIP -> preferredStrip
                Shape.SIDE -> !preferredStrip && preferredSide
                Shape.STACK -> !preferredStrip && !preferredSide
                Shape.NARROW -> !preferredStrip && totalW < dp(72f)
            }
            val candidate = Fit(shape, dialDp, padX, padY, topReserve, usableWidth, usableHeight, showRefresh, mini, levelSize, rows, score,
                (if (showRefresh) 100 else 0) + (if (preferred) 40 else 0) +
                    (if (ring) 20 else 0) + (if (rows.any { it.tiles }) 10 else 0) + (if (mini) 1 else 0))
            val old = best
            if (old == null || candidate.score > old.score || (candidate.score == old.score &&
                    (candidate.style > old.style || (candidate.style == old.style && candidate.dialDp > old.dialDp)))) {
                best = candidate
            }
        }
        for (shape in Shape.entries) {
            if (preferredStrip && shape != Shape.STRIP) continue
            if (shape == Shape.SIDE || shape == Shape.STACK) {
                if (totalW < dp(72f) || totalH < dp(72f)) continue
                val usableWidthDp = (totalW - 2 * dp(8f)) / metrics.density
                val usableHeightDp = (totalH - 2 * dp(8f)) / metrics.density
                val ideal = if (shape == Shape.SIDE) minOf(usableHeightDp, usableWidthDp * .40f)
                    else minOf(usableWidthDp, usableHeightDp * .48f)
                val dialsDp = if (Build.VERSION.SDK_INT >= 31) {
                    buildList {
                        add(72f)
                        add(ideal.coerceIn(72f, 220f))
                        if (shape == Shape.STACK && canShowRefresh) {
                            val clearCornerDp = ((totalW - 2 * refreshSize) / metrics.density).coerceIn(72f, 220f)
                            add(minOf(ideal.coerceIn(72f, 220f), clearCornerDp))
                        }
                    }.distinct()
                } else listOf(72f)
                val refreshOptions = if (canShowRefresh) listOf(true, false) else listOf(false)
                for (dial in dialsDp) for (refresh in refreshOptions) {
                    consider(shape, dial, refresh, mini = false)
                }
            } else {
                consider(shape, 0f, false, mini = true)
                consider(shape, 0f, false, mini = false)
            }
        }
        val fit = best ?: Fit(Shape.STRIP, 0f, dp(4f), dp(2f), 0, totalW - 2 * dp(4f), totalH - 2 * dp(2f), false, false, 8, emptyList(), 0, 0)
        val side = fit.shape == Shape.SIDE
        val strip = fit.shape == Shape.STRIP
        val ring = side || fit.shape == Shape.STACK
        val row = side || strip
        val showRefresh = fit.showRefresh
        val tileRowCount = fit.rows.count { it.tiles }
        val baseDetailsH = fit.rows.sumOf { metricRow ->
            (if (metricRow.tiles) minTileHeight else metricRow.items.single().height + if (metricRow.chip) 2 * dp(2f) else 0) + metricRow.gapY
        }
        // Use the same face height as consider(): compact vertical layouts have
        // a percentage/mini-gauge face even though their dialDp is zero.
        val faceHeight = if (ring) dp(fit.dialDp) else maxOf(
            levelMetrics.getValue(fit.levelSize).second,
            if (fit.mini) dp(26f) else 0
        )
        val availDetailsH = if (row) fit.usableHeight else
            (fit.usableHeight - faceHeight - gap).coerceAtLeast(0)
        val extraDetailsH = (availDetailsH - baseDetailsH - dp(4f) - fit.rows.size * 2).coerceAtLeast(0)
        val actualTileHeight = if (Build.VERSION.SDK_INT >= 31 && tileRowCount > 0) {
            val maxTileH = minOf(dp(84f), minTileHeight * 2)
            (minTileHeight + extraDetailsH / tileRowCount).coerceAtMost(maxTileH)
        } else minTileHeight
        val actualDetailsH = fit.rows.sumOf { metricRow ->
            (if (metricRow.tiles) actualTileHeight else metricRow.items.single().height + if (metricRow.chip) 2 * dp(2f) else 0) + metricRow.gapY
        }
        val detailsTop = fit.padY + (fit.usableHeight - actualDetailsH) / 2
        val resource = when (fit.shape) {
            Shape.STRIP -> R.layout.widget_small
            Shape.SIDE -> R.layout.widget_medium
            Shape.STACK -> R.layout.widget_stack
            Shape.NARROW -> R.layout.widget_narrow
        }
        return RemoteViews(context.packageName, resource).apply {
            val intent = widgetIntent(context, !preferredStrip, plugged)
            setOnClickPendingIntent(
                R.id.widget_root,
                PendingIntent.getActivity(
                    context,
                    0,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            val rtl = context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
            setViewPadding(R.id.widget_body, fit.padX, fit.padY + fit.topReserve, fit.padX, fit.padY)
            if (!amoledDark && reading != null && (strip || (ring && !side))) {
                val radiusPx = if (strip) {
                    maxOf(totalW, totalH).toFloat()
                } else {
                    context.resources.getDimension(R.dimen.widget_outer_radius)
                }
                setImageViewBitmap(
                    android.R.id.background,
                    levelFillBitmap(
                        widthPx = dp(size.width).coerceAtLeast(48),
                        heightPx = dp(size.height).coerceAtLeast(40),
                        radiusPx = radiusPx,
                        percentage = reading.percentage,
                        fillColor = container.toArgb(),
                        trackColor = if (strip) trackSurface.toArgb() else cardSurface.toArgb(),
                        vertical = !strip
                    )
                )
            } else {
                setInt(android.R.id.background, "setColorFilter", cardSurface.toArgb())
            }
            if (side || ring) {
                setViewVisibility(R.id.widget_refresh, if (showRefresh) View.VISIBLE else View.GONE)
                if (showRefresh) {
                    setInt(R.id.widget_refresh_bg, "setColorFilter", trackSurface.toArgb())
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
            setTextColor(R.id.widget_level, if (strip && !amoledDark) colors.onSurface.toArgb() else ink.toArgb())
            setTextViewTextSize(R.id.widget_level, TypedValue.COMPLEX_UNIT_PX, sp(fit.levelSize))
            setImageViewResource(R.id.widget_icon, if (reading?.isCharging == true) R.drawable.widget_bolt else R.drawable.widget_cell)
            setInt(R.id.widget_icon, "setColorFilter", onContainer.toArgb())
            if (ring) {
                val badge = dials.getOrPut(Triple(container.toArgb(), 0, 72)) {
                    scallopedBadge(container.toArgb(), 72)
                }
                setImageViewBitmap(R.id.widget_icon_badge, badge)
                val dialImage = dials.getOrPut(Triple(ink.toArgb(), trackSurface.toArgb(), 192)) {
                    expressiveArcGauge(reading?.percentage, ink.toArgb(), trackSurface.toArgb(), 192)
                }
                setImageViewBitmap(R.id.widget_dial, dialImage)
                if (Build.VERSION.SDK_INT >= 31) {
                    setViewLayoutWidth(R.id.widget_face, fit.dialDp, TypedValue.COMPLEX_UNIT_DIP)
                    setViewLayoutHeight(R.id.widget_face, fit.dialDp, TypedValue.COMPLEX_UNIT_DIP)
                }
            } else {
                setViewVisibility(R.id.widget_mini_gauge, if (fit.mini) View.VISIBLE else View.GONE)
                if (fit.mini) {
                    val badge = dials.getOrPut(Triple(container.toArgb(), 1, 72)) {
                        scallopedBadge(container.toArgb(), 72)
                    }
                    setImageViewBitmap(R.id.widget_dial, badge)
                }
            }
            setViewPadding(R.id.widget_details, if (row) gap else 0, if (row) 0 else gap, 0, 0)
            removeAllViews(R.id.widget_details)
            var currentRowY = detailsTop
            for (metricRow in fit.rows) {
                val rowH = if (metricRow.tiles) actualTileHeight else metricRow.items.single().height + if (metricRow.chip) 2 * dp(2f) else 0
                val reserveEnd = if (showRefresh && side && (currentRowY + metricRow.gapY) < refreshSize) refreshSize else 0
                val rowPadLeft = if (rtl) reserveEnd else 0
                val rowPadRight = if (rtl) 0 else reserveEnd
                if (metricRow.tiles) {
                    val rowViews = RemoteViews(context.packageName, R.layout.widget_tile_row).apply {
                        setViewPadding(R.id.widget_tile_row, rowPadLeft, metricRow.gapY, rowPadRight, 0)
                    }
                    metricRow.items.forEachIndexed { index, item ->
                        val tile = requireNotNull(item.tile)
                        val tileView = RemoteViews(context.packageName, R.layout.widget_tile).apply {
                            if (Build.VERSION.SDK_INT >= 31 && actualTileHeight > minTileHeight) {
                                setViewLayoutHeight(R.id.widget_tile, actualTileHeight.toFloat(), TypedValue.COMPLEX_UNIT_PX)
                            }
                            if (tile.pill) {
                                setImageViewResource(R.id.widget_tile_bg, R.drawable.widget_pill)
                            }
                            setInt(R.id.widget_tile_bg, "setColorFilter", tile.bgColor ?: tileSurface.toArgb())
                            setTextViewText(R.id.widget_tile_label, tile.label)
                            setTextViewTextSize(R.id.widget_tile_label, TypedValue.COMPLEX_UNIT_PX, sp(11))
                            setTextColor(R.id.widget_tile_label, tile.labelColor ?: colors.onSurfaceVariant.toArgb())
                            setTextViewText(R.id.widget_value, tile.value)
                            setTextViewTextSize(R.id.widget_value, TypedValue.COMPLEX_UNIT_PX, sp(13))
                            setTextColor(R.id.widget_value, tile.valueColor ?: bodyInk.toArgb())
                            setContentDescription(R.id.widget_value, tile.description)
                            setViewPadding(R.id.widget_tile_content, dp(8f), dp(6f), dp(8f), dp(6f))
                        }
                        rowViews.addView(R.id.widget_tile_row, tileView)
                        if (index == 0 && metricRow.items.size == 2) {
                            rowViews.addView(R.id.widget_tile_row, RemoteViews(context.packageName, R.layout.widget_tile_spacer_gap))
                        }
                    }
                    addView(R.id.widget_details, rowViews)
                } else {
                    val item = metricRow.items.single()
                    val chip = metricRow.chip
                    val metric = RemoteViews(context.packageName, if (chip) R.layout.widget_state_chip else R.layout.widget_metric)
                    val color = when {
                        chip -> onContainer
                        item.font == 11 -> colors.onSurfaceVariant
                        else -> bodyInk
                    }
                    if (chip) metric.setInt(R.id.widget_chip, "setColorFilter", container.toArgb())
                    val insetX = if (chip) dp(8f) else 0
                    val insetY = if (chip) dp(2f) else 0
                    metric.setTextViewText(R.id.widget_value, item.value)
                    metric.setTextViewTextSize(R.id.widget_value, TypedValue.COMPLEX_UNIT_PX, sp(item.font))
                    metric.setTextColor(R.id.widget_value, color.toArgb())
                    metric.setContentDescription(R.id.widget_value, item.description)
                    if (strip) {
                        metric.setViewPadding(R.id.widget_value, metricRow.gapX + insetX, metricRow.gapY + insetY, insetX, insetY)
                        addView(R.id.widget_details, metric)
                    } else {
                        metric.setViewPadding(R.id.widget_value, insetX, insetY, insetX, insetY)
                        val rowContainer = RemoteViews(context.packageName, R.layout.widget_detail_row).apply {
                            setViewPadding(R.id.widget_detail_row, rowPadLeft, metricRow.gapY, rowPadRight, 0)
                            addView(R.id.widget_detail_row, metric)
                        }
                        addView(R.id.widget_details, rowContainer)
                    }
                }
                currentRowY += rowH + metricRow.gapY
            }
            setViewVisibility(R.id.widget_details, if (fit.rows.isEmpty()) View.GONE else View.VISIBLE)
            setContentDescription(R.id.widget_level, "$level, $status")
        }
    }

    private enum class Shape { STRIP, SIDE, STACK, NARROW }

    private data class Detail(
        val value: String, val description: String, val font: Int, val width: Int, val height: Int,
        val tile: MetricTile?, val tileWidth: Int
    )

    private data class DetailRow(
        val items: MutableList<Detail>, val tiles: Boolean, val chip: Boolean, val gapY: Int, val gapX: Int,
        val endReserved: Boolean = false
    )

    private data class Fit(
        val shape: Shape, val dialDp: Float, val padX: Int, val padY: Int, val topReserve: Int,
        val usableWidth: Int, val usableHeight: Int, val showRefresh: Boolean, val mini: Boolean, val levelSize: Int,
        val rows: List<DetailRow>, val score: Int, val style: Int
    )

    // Continuous 270-degree Material 3 Expressive arc gauge.
    private fun expressiveArcGauge(level: Int?, accent: Int, track: Int, pixels: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(pixels, pixels, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(pixels / 100f, pixels / 100f)
        val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 12.5f
            strokeCap = Paint.Cap.ROUND
        }
        val startAngle = 135f
        val totalSweep = 270f
        pen.color = track
        canvas.drawArc(10f, 10f, 90f, 90f, startAngle, totalSweep, false, pen)
        val fraction = (level ?: 0).coerceIn(0, 100) / 100f
        if (fraction > 0f) {
            pen.color = accent
            canvas.drawArc(10f, 10f, 90f, 90f, startAngle, totalSweep * fraction, false, pen)
        }
        return bitmap
    }

    // 10-lobed Material 3 Expressive scalloped badge.
    private fun scallopedBadge(color: Int, pixels: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(pixels, pixels, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val cx = pixels / 2f
        val cy = pixels / 2f
        val baseRadius = pixels * 0.48f
        val path = Path()
        val steps = 120
        for (i in 0 until steps) {
            val theta = (2.0 * Math.PI * i / steps).toFloat()
            val r = baseRadius * (0.87f + 0.13f * cos(10f * theta))
            val x = cx + r * cos(theta)
            val y = cy + r * sin(theta)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            this.color = color
        }
        canvas.drawPath(path, paint)
        return bitmap
    }

    // Proportional Material 3 Expressive fill card (horizontal pill for 2x1, vertical level fill for 2x2).
    private fun levelFillBitmap(
        widthPx: Int,
        heightPx: Int,
        radiusPx: Float,
        percentage: Int,
        fillColor: Int,
        trackColor: Int,
        vertical: Boolean
    ): Bitmap {
        val scale = minOf(1f, 320f / maxOf(widthPx, heightPx))
        val w = (widthPx * scale).roundToInt().coerceAtLeast(16)
        val h = (heightPx * scale).roundToInt().coerceAtLeast(16)
        val r = radiusPx * scale
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val clip = Path().apply {
            addRoundRect(RectF(0f, 0f, w.toFloat(), h.toFloat()), r, r, Path.Direction.CW)
        }
        canvas.clipPath(clip)
        canvas.drawColor(trackColor)
        val fraction = percentage.coerceIn(0, 100) / 100f
        if (fraction > 0f) {
            val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = fillColor
            }
            if (vertical) {
                val top = h * (1f - fraction)
                canvas.drawRect(0f, top, w.toFloat(), h.toFloat(), fillPaint)
            } else {
                val right = w * fraction
                canvas.drawRoundRect(RectF(0f, 0f, right, h.toFloat()), r, r, fillPaint)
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
        val pill: Boolean = false,
        val showsSampleTime: Boolean = false
    )

    private fun buildDetailTiles(
        reading: BatteryTelemetry,
        tempText: String?,
        sampledAt: String,
        colors: androidx.compose.material3.ColorScheme,
        amoledDark: Boolean
    ): List<MetricTile> {
        val tiles = mutableListOf<MetricTile>()
        val tempAlert = !amoledDark && reading.temperatureC != null && (reading.temperatureC >= 40f || reading.temperatureC <= 5f)
        val highlightTemp = !amoledDark && !reading.isCharging
        tempText?.let {
            tiles += MetricTile(
                label = "Temperature",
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
        reading.powerWatts?.let {
            val watts = String.format(Locale.getDefault(), "%.1f W", it)
            val highlightPower = !amoledDark && reading.isCharging
            val power = MetricTile(
                label = "Power",
                value = "$watts · $sampledAt",
                description = (if (reading.isCharging) "Charging power" else "Power draw") + " $watts at $sampledAt",
                showsSampleTime = true,
                bgColor = if (highlightPower) colors.secondaryContainer.toArgb() else null,
                valueColor = if (highlightPower) colors.onSecondaryContainer.toArgb() else null,
                labelColor = if (highlightPower) colors.onSecondaryContainer.toArgb() else null,
                pill = highlightPower
            )
            if (reading.isCharging) tiles.add(0, power) else tiles.add(power)
        }
        reading.voltageMv?.let { mv ->
            val volts = String.format(Locale.getDefault(), "%.2f V", mv / 1000.0)
            tiles += MetricTile("Voltage", volts, "Battery voltage $volts")
        }
        (reading.currentNowMa ?: reading.currentAverageMa)?.let { ma ->
            val current = String.format(Locale.getDefault(), "%+d mA", ma)
            tiles += MetricTile("Current", current, "Battery current $current")
        }
        reading.chargeCounterMah?.let { mah ->
            val charge = String.format(Locale.getDefault(), "%,d mAh", mah)
            tiles += MetricTile("Charge", charge, "Remaining charge $charge")
        }
        formatHealth(reading.health)?.let { healthLabel ->
            tiles += MetricTile("Health", healthLabel, "Battery health $healthLabel")
        }
        reading.cycleCount?.let { cycles ->
            val text = "$cycles"
            tiles += MetricTile("Cycles", text, "Battery cycle count $cycles")
        }
        reading.thermalStatus?.takeIf { it.isNotBlank() }?.let { thermal ->
            tiles += MetricTile("Thermal", thermal, "Thermal status $thermal")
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
