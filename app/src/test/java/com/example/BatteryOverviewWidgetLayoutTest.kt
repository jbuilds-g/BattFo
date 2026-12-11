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
                        assertFalse("Unexpected telemetry in one-line widget: $labels", labels.any { it.contains(" W · ") })
                    } else {
                        assertTrue("Missing power card at ${w}x$h: $labels", "Power" in labels && labels.any { it.startsWith("8.3 W · ") })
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
            assertFalse(sparse.any { it.contains("°") || it.startsWith("Full in") || it.contains(" W · ") })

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
        assertTrue(labels.any { it.contains(" W · ") })
        assertTrue(labels.any { it.endsWith(" mA") })
        assertTrue(labels.any { it.endsWith(" V") })
        assertTrue(labels.any { it.endsWith(" mAh") })
        assertTrue("Missing health card: $labels", "Health" in labels && "Good" in labels)
        assertTrue("Missing cycles card: $labels", "Cycles" in labels && "142" in labels)
        assertTrue("Missing thermal card: $labels", "Thermal" in labels && "Nominal" in labels)
        assertTrue(labels.any { it.startsWith("8.3 W · ") && it.substringAfter(" · ").isNotBlank() })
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
        assertEquals(titles.take(2), short.filter { it in titles })
        val expandedCards = tall.filter { it in titles }
        assertTrue("Expected additional cards after resizing: $tall", expandedCards.size > 2)
        assertEquals("Changed card priority after resizing: $tall", titles.take(expandedCards.size), expandedCards)
        for (labels in listOf(short, tall)) {
            assertTrue(labels.any { it.startsWith("3.1 W · ") })
            assertFalse(labels.any { it.startsWith("Updated ") })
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
                return listOf(labels.any { it.startsWith("Charging") }, labels.any { it.contains(" W · ") },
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
        for (label in labels) {
            val text = label.text.toString()
            val measurement = text.contains(" W · ") || text.endsWith(" V") || text.endsWith(" mA") ||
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
