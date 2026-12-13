package com.example

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Bundle
import android.util.SizeF
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.descendants
import androidx.test.core.app.ApplicationProvider
import com.example.model.BatteryHealth
import com.example.model.BatteryStatus
import com.example.model.BatteryTelemetry
import com.example.model.PlugType
import com.example.model.TemperatureUnit
import com.example.model.UserSettings
import com.example.widget.BatteryOverviewWidget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class BatteryOverviewWidgetLayoutTest {

    private val fullChargingReading = BatteryTelemetry(
        percentage = 100,
        status = BatteryStatus.CHARGING,
        plugType = PlugType.AC,
        health = BatteryHealth.GOOD,
        voltageMv = 4210,
        temperatureC = 40f,
        currentNowMa = 1850,
        powerWatts = 8.3,
        chargeCounterUah = 3_420_000L,
        cycleCount = 142,
        thermalStatus = "Nominal",
        estimatedTimeRemainingSeconds = 6120
    )

    private val dischargingReading = BatteryTelemetry(
        percentage = 78,
        status = BatteryStatus.DISCHARGING,
        plugType = PlugType.UNPLUGGED,
        temperatureC = 28.5f,
        powerWatts = null,
        estimatedTimeRemainingSeconds = 18_000
    )

    @Test
    fun pixelAndSecondLauncherResizeMatrixHasNoClippedOrEllipsizedReadings() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        // Covers minimum size, extreme wide/tall shapes, Pixel Launcher & second launcher cell grids,
        // and sizes just above/below every layout breakpoint (height 56/80, width 72/176, aspect 1.45).
        val sizes = listOf(
            48 to 40,    // Minimum supported size
            55 to 120,   // Tall & narrow (below 72dp dial width)
            70 to 240,   // Extreme tall & narrow
            82 to 78,    // Just below height 80 strip breakpoint
            82 to 80,    // Just at height 80 stack breakpoint
            82 to 300,   // Tall & narrow with dial
            110 to 40,   // Default 2x1 pill
            128 to 128,  // Square (2x2)
            128 to 280,  // Tall 2x4
            175 to 110,  // Just below width 176 side-by-side breakpoint
            176 to 110,  // Just at width 176 side-by-side breakpoint
            210 to 109,  // Legacy 210x110 boundary
            210 to 110,
            250 to 52,   // Wide strip
            400 to 52,   // Extreme wide & short
            400 to 180,  // Wide & tall card
            400 to 260,  // Large M3 Expressive card with metric tiles
            250 to 250   // Large square card
        )

        for (scale in listOf(1f, 1.5f, 2f)) {
            val config = Configuration(app.resources.configuration).apply { fontScale = scale }
            val context = app.createConfigurationContext(config)
            for ((w, h) in sizes) {
                val labels = renderAndVerifyBounds(
                    context = context,
                    size = SizeF(w.toFloat(), h.toFloat()),
                    reading = fullChargingReading,
                    settings = UserSettings(temperatureUnit = TemperatureUnit.FAHRENHEIT)
                )
                assertTrue("Missing 100% at ${w}x$h, scale $scale", "100%" in labels)
                if (scale == 1f && w == 400) {
                    if (h < 80) {
                        assertFalse("Unexpected telemetry in one-line widget: $labels", labels.any { it.endsWith(" W") })
                    } else {
                        assertTrue("Missing power card at ${w}x$h: $labels", "Power" in labels && labels.any { it == "8.3 W" })
                    }
                    assertTrue("Missing estimate at ${w}x$h", labels.any { it.startsWith("Full in ") })
                    if (h >= 180) assertTrue("Missing Fahrenheit temp at ${w}x$h", labels.any { it.endsWith("°F") })
                }
            }

            // Missing estimates & sparse telemetry
            val sparse = renderAndVerifyBounds(
                context = context,
                size = SizeF(300f, 180f),
                reading = fullChargingReading.copy(
                    temperatureC = null,
                    powerWatts = null,
                    estimatedTimeRemainingSeconds = null
                ),
                settings = UserSettings(temperatureUnit = TemperatureUnit.FAHRENHEIT)
            )
            assertFalse(sparse.any { it.contains("°") || it.startsWith("Full in") || it.endsWith(" W") })

            // Null reading at minimum size
            val missing = renderAndVerifyBounds(
                context = context,
                size = SizeF(48f, 40f),
                reading = null,
                settings = UserSettings()
            )
            assertTrue("—" in missing)
        }
    }

    @Test
    fun squareAndDischargingLayoutsRespectActiveUseSetting() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val withEstimate = renderAndVerifyBounds(
            context = app,
            size = SizeF(150f, 150f),
            reading = dischargingReading,
            settings = UserSettings(enhancedRuntimeEstimation = true, temperatureUnit = TemperatureUnit.CELSIUS)
        )
        assertTrue("78%" in withEstimate)
        assertTrue("Missing Active use at 150x150; labels=$withEstimate", withEstimate.any { it.startsWith("Active use ") })

        val withoutEstimate = renderAndVerifyBounds(
            context = app,
            size = SizeF(150f, 150f),
            reading = dischargingReading,
            settings = UserSettings(enhancedRuntimeEstimation = false, temperatureUnit = TemperatureUnit.CELSIUS)
        )
        assertTrue("78%" in withoutEstimate)
        assertFalse(withoutEstimate.any { it.startsWith("Active use ") })
    }

    @Test
    fun maximumSizeRevealsAllAvailableTelemetryCards() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val labels = renderAndVerifyBounds(
            context = app,
            size = SizeF(530f, 450f),
            reading = fullChargingReading,
            settings = UserSettings(temperatureUnit = TemperatureUnit.FAHRENHEIT)
        )
        assertTrue("100%" in labels)
        assertTrue(labels.any { it.startsWith("Charging") })
        assertTrue(labels.any { it.startsWith("Full in ") })
        assertTrue(labels.any { it.endsWith("°F") })
        assertTrue(labels.any { it.endsWith(" W") })
        assertTrue(labels.any { it.endsWith(" mA") })
        assertTrue(labels.any { it.endsWith(" V") })
        assertTrue(labels.any { it.endsWith(" mAh") })
        assertTrue("Missing health card: $labels", "Health" in labels && "Good" in labels)
        assertTrue("Missing cycles card: $labels", "Cycles" in labels && "142" in labels)
        assertTrue("Missing thermal card: $labels", "Thermal" in labels && "Nominal" in labels)
        assertTrue(labels.any { it == "8.3 W" })
    }

    @Test
    fun shorteningTheWidgetKeepsTheFirstCardsAndHidesSecondaryReadings() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val reading = fullChargingReading.copy(percentage = 55, status = BatteryStatus.DISCHARGING,
            plugType = PlugType.UNPLUGGED, powerWatts = 3.1)
        val settings = UserSettings(enhancedRuntimeEstimation = true)
        val titles = listOf("Temperature", "Power", "Voltage", "Current", "Charge", "Health", "Cycles", "Thermal")
        fun labelsAt(height: Float) = renderAndVerifyBounds(app, SizeF(380f, height), reading, settings)
        val short = labelsAt(195f)
        val tall = labelsAt(300f)
        val compactCards = short.filter { it in titles }
        assertTrue("Expected temperature and power: $short", compactCards.size >= 2)
        assertEquals(titles.take(compactCards.size), compactCards)
        val expandedCards = tall.filter { it in titles }
        assertTrue("Expected additional cards after resizing: $tall", expandedCards.size > compactCards.size)
        assertEquals("Changed card priority after resizing: $tall", titles.take(expandedCards.size), expandedCards)
        for (labels in listOf(short, tall)) {
            assertTrue(labels.any { it == "3.1 W" })
            assertFalse(labels.any { it.startsWith("Updated ") || it.contains(" W · ") })
            assertFalse(labels.any { it == it.uppercase() && it.any(Char::isLetter) && it.none(Char::isDigit) })
        }
    }

    @Test
    fun growingPastOldAspectBreakpointKeepsThePriorityReadings() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        for (scale in listOf(1f, 1.5f, 2f)) {
            val config = Configuration(app.resources.configuration).apply { fontScale = scale }
            val context = app.createConfigurationContext(config)
            fun priority(height: Float): List<Boolean> {
                val labels = renderAndVerifyBounds(context, SizeF(260f, height), fullChargingReading, UserSettings())
                return listOf(labels.any { it.startsWith("Charging") }, labels.any { it.endsWith(" W") },
                    labels.any { it.startsWith("Full in ") }, labels.any { it.endsWith("°C") })
            }
            val small = priority(178f)
            val large = priority(182f)
            assertTrue("Dropped readings at scale $scale: $small -> $large", small.indices.all { !small[it] || large[it] })
        }
    }

    @Test
    fun publishFallsBackToCompactLayoutWhenLauncherOmitsSizes() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val manager = AppWidgetManager.getInstance(app)
        val shadowManager = Shadows.shadowOf(manager)
        val widgetId = 42
        shadowManager.addBoundWidget(widgetId, android.appwidget.AppWidgetProviderInfo().apply {
            initialLayout = com.jbuilds.battfo.R.layout.widget_small
        })
        manager.updateAppWidgetOptions(widgetId, Bundle())

        BatteryOverviewWidget.publish(app, intArrayOf(widgetId), dischargingReading, UserSettings())

        val published = shadowManager.getViewFor(widgetId)
        val host = FrameLayout(app)
        val density = app.resources.displayMetrics.density
        val w = (48f * density).roundToInt()
        val h = (40f * density).roundToInt()
        host.addView(published)
        host.measure(
            View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY)
        )
        host.layout(0, 0, w, h)
        val labels = host.descendants.filterIsInstance<TextView>()
            .filter { it.visibility == View.VISIBLE }
            .map { it.text.toString() }
            .toList()
        assertEquals(listOf("78%"), labels)
    }

    @Test
    fun tallAndWideWidgetsKeepEqualOuterMarginsCenteredGaugeAndAlignedRows() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val sparseTwoReadings = BatteryTelemetry(
            percentage = 64,
            status = BatteryStatus.DISCHARGING,
            plugType = PlugType.UNPLUGGED,
            temperatureC = 29.5f,
            voltageMv = 3920
        )
        val shapes = listOf(
            400f to 180f, // Wide
            400f to 260f, // Large wide
            128f to 280f, // Tall narrow
            200f to 360f, // Tall
            250f to 250f, // Square
            300f to 300f  // Large square
        )
        for (scale in listOf(1f, 1.5f, 2f)) {
            val config = Configuration(app.resources.configuration).apply { fontScale = scale }
            val context = app.createConfigurationContext(config)
            for ((w, h) in shapes) {
                for (reading in listOf(fullChargingReading, sparseTwoReadings, null)) {
                    renderAndVerifyBounds(
                        context = context,
                        size = SizeF(w, h),
                        reading = reading,
                        settings = UserSettings(temperatureUnit = TemperatureUnit.FAHRENHEIT)
                    )
                }
            }
        }
    }

    @Test
    fun largeWidgetWithFewReadingsScalesGaugeAndCards() {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val twoReadings = BatteryTelemetry(
            percentage = 82,
            status = BatteryStatus.DISCHARGING,
            plugType = PlugType.UNPLUGGED,
            temperatureC = 27.0f,
            voltageMv = 4050
        )
        val size = SizeF(360f, 360f)
        val views = BatteryOverviewWidget.layout(app, twoReadings, UserSettings(), size)
        val host = FrameLayout(app)
        host.addView(views.apply(app, host))
        val density = app.resources.displayMetrics.density
        val width = (size.width * density).roundToInt()
        val height = (size.height * density).roundToInt()
        host.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        )
        host.layout(0, 0, width, height)

        val face = host.findViewById<View>(com.jbuilds.battfo.R.id.widget_face)!!
        assertTrue(
            "Expected gauge to scale past 136dp on 360x360, was ${face.width / density}dp",
            face.width > (136f * density).roundToInt()
        )
        val tiles = host.descendants.filter { it.id == com.jbuilds.battfo.R.id.widget_tile }.toList()
        assertEquals(2, tiles.size)
        val content = tiles.first().findViewById<View>(com.jbuilds.battfo.R.id.widget_tile_content)
        assertTrue(
            "Expected cards to grow taller than content on 360x360 (${tiles.first().height} vs ${content.height})",
            tiles.first().height > content.height
        )
        assertEquals(tiles[0].height, tiles[1].height)
    }

    private fun renderAndVerifyBounds(
        context: Context,
        size: SizeF,
        reading: BatteryTelemetry?,
        settings: UserSettings
    ): List<String> {
        val views = BatteryOverviewWidget.layout(context, reading, settings, size)
        val host = FrameLayout(context)
        host.addView(views.apply(context, host))
        val density = context.resources.displayMetrics.density
        val width = (size.width * density).roundToInt()
        val height = (size.height * density).roundToInt()
        host.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        )
        host.layout(0, 0, width, height)
        val labels = host.descendants.filterIsInstance<TextView>()
            .filter { it.visibility == View.VISIBLE }
            .toList()
        val refresh = host.findViewById<View>(com.jbuilds.battfo.R.id.widget_refresh)
        val refreshBounds = if (refresh?.visibility == View.VISIBLE) Rect(0, 0, refresh.width, refresh.height).also {
            host.offsetDescendantRectToMyCoords(refresh, it)
        } else null
        val body = host.findViewById<View>(com.jbuilds.battfo.R.id.widget_body)
        if (body != null) {
            assertEquals("Unequal horizontal outer margins at $size", body.paddingLeft, body.paddingRight)
        }
        val face = host.findViewById<View>(com.jbuilds.battfo.R.id.widget_face)
        if (face != null && face.visibility == View.VISIBLE) {
            val faceBounds = Rect(0, 0, face.width, face.height).also {
                host.offsetDescendantRectToMyCoords(face, it)
            }
            if (refreshBounds != null) {
                assertFalse("Refresh overlaps gauge face at $size", Rect.intersects(faceBounds, refreshBounds))
            }
            val bodyLayout = body as? android.widget.LinearLayout
            if (bodyLayout?.orientation == android.widget.LinearLayout.VERTICAL) {
                assertTrue(
                    "Gauge not horizontally centered at $size: $faceBounds in ${width}x$height",
                    kotlin.math.abs(faceBounds.exactCenterX() - width / 2f) <= 2f
                )
            } else if (bodyLayout?.orientation == android.widget.LinearLayout.HORIZONTAL) {
                assertTrue(
                    "Gauge not vertically centered at $size: $faceBounds in ${width}x$height",
                    kotlin.math.abs(faceBounds.exactCenterY() - height / 2f) <= 2f
                )
            }
        }
        val tileRows = host.descendants
            .filter { it.id == com.jbuilds.battfo.R.id.widget_tile_row && it.visibility == View.VISIBLE }
            .toList()
        val unreservedTileRowBounds = tileRows.mapNotNull { row ->
            val r = Rect(0, 0, row.width, row.height).also { host.offsetDescendantRectToMyCoords(row, it) }
            if (refreshBounds != null && r.top < refreshBounds.bottom) null else r
        }
        if (unreservedTileRowBounds.size > 1) {
            val first = unreservedTileRowBounds.first()
            for (r in unreservedTileRowBounds.drop(1)) {
                assertTrue("Misaligned tile row left at $size: $first vs $r", kotlin.math.abs(r.left - first.left) <= 2)
                assertTrue("Misaligned tile row right at $size: $first vs $r", kotlin.math.abs(r.right - first.right) <= 2)
            }
        }
        if ((body as? android.widget.LinearLayout)?.orientation == android.widget.LinearLayout.VERTICAL) {
            for (r in unreservedTileRowBounds) {
                val leftMargin = r.left
                val rightMargin = width - r.right
                assertTrue(
                    "Unequal card outer margins in stack at $size: left=$leftMargin right=$rightMargin",
                    kotlin.math.abs(leftMargin - rightMargin) <= 2
                )
            }
        }
        val tiles = host.descendants
            .filter { it.id == com.jbuilds.battfo.R.id.widget_tile && it.visibility == View.VISIBLE }
            .toList()
        if (tiles.size > 1) {
            val firstH = tiles.first().height
            for (tile in tiles.drop(1)) {
                assertTrue("Inconsistent tile height at $size: $firstH vs ${tile.height}", kotlin.math.abs(tile.height - firstH) <= 2)
            }
        }
        for (label in labels) {
            val text = label.text.toString()
            val measurement = text.endsWith(" W") || text.endsWith(" V") || text.endsWith(" mA") ||
                text.endsWith(" mAh") || text.endsWith("°C") || text.endsWith("°F")
            if (measurement) assertEquals("Bare reading $text at $size",
                com.jbuilds.battfo.R.id.widget_tile_content, (label.parent as View).id)
            val bounds = Rect(0, 0, label.width, label.height)
            host.offsetDescendantRectToMyCoords(label, bounds)
            if (refreshBounds != null) assertFalse("Refresh overlaps ${label.text} at $size", Rect.intersects(bounds, refreshBounds))
            val message = "${label.text} at $size and font scale ${context.resources.configuration.fontScale}"
            assertTrue(
                "Out of bounds: $message ($bounds vs ${width}x$height)",
                bounds.left >= 0 && bounds.top >= 0 && bounds.right <= width && bounds.bottom <= height
            )
            assertTrue(
                "Clipped/ellipsized horizontally: $message",
                label.paint.measureText(label.text.toString()) <=
                    label.width - label.paddingLeft - label.paddingRight + 1
            )
            assertTrue(
                "Clipped vertically: $message",
                label.layout.height <= label.height - label.paddingTop - label.paddingBottom
            )
        }
        return labels.map { it.text.toString() }
    }
}
