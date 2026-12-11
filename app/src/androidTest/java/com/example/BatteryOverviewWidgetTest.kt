package com.example

import android.content.Context
import android.content.res.Configuration
import android.util.SizeF
import android.view.View
import kotlin.math.roundToInt
import com.example.model.BatteryTelemetry
import com.example.model.BatteryStatus
import com.example.model.PlugType
import com.example.model.TemperatureUnit
import com.example.model.UserSettings
import android.widget.FrameLayout
import android.widget.TextView
import androidx.core.view.descendants
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.os.SystemClock
import androidx.test.filters.SdkSuppress
import com.example.widget.BatteryWidgetReceiver
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.widget.BatteryOverviewWidget
import kotlinx.coroutines.runBlocking
import com.example.widget.widgetIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BatteryOverviewWidgetTest {
    @Test
    fun widgetTapTargetsDependOnSizeAndPowerSource() {
        val app = ApplicationProvider.getApplicationContext<BattFoApplication>()
        for (medium in listOf(false, true)) {
            for (plugged in listOf(false, true)) {
                val intent = widgetIntent(app, medium, plugged)
                assertEquals(MainActivity::class.java.name, intent.component?.className)
                val tab = if (medium && plugged) "CHARGING" else "DASHBOARD"
                assertEquals("com.jbuilds.battfo.widget.$tab", intent.action)
            }
        }
    }

    @Test
    fun rendersFreshReadingInBothLauncherSizes() {
        val app = ApplicationProvider.getApplicationContext<BattFoApplication>()
        fun labels(medium: Boolean): List<String> {
            val repository = app.batteryRepository
            val reading = runBlocking { repository.readWidgetSample() }
            val size = if (medium) SizeF(300f, 160f) else SizeF(110f, 40f)
            val views = BatteryOverviewWidget.layout(app, reading, repository.preferences.settings.value, size)
            var labels = emptyList<String>()
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                val host = FrameLayout(app)
                host.addView(views.apply(app, host))
                labels = host.descendants.filterIsInstance<TextView>().map { it.text.toString() }.toList()
            }
            return labels
        }
        val small = labels(false)
        val medium = labels(true)
        assertTrue(small.any { it.endsWith("%") })
        assertFalse(small.any { it.startsWith("Updated ") })
        assertTrue(medium.any { it.endsWith("%") })
        assertTrue(medium.any { it.startsWith("Updated ") || it.contains(" W · ") })
    }

    @Test
    fun resizeKeepsCompleteValuesInsideHostAndRevealsAvailableReadings() {
        val app = ApplicationProvider.getApplicationContext<BattFoApplication>()
        val reading = BatteryTelemetry(percentage = 100, status = BatteryStatus.CHARGING, plugType = PlugType.AC,
            temperatureC = 40f, powerWatts = 8.3, estimatedTimeRemainingSeconds = 6120)
        val sizes = listOf(48 to 40, 55 to 120, 82 to 78, 82 to 80, 82 to 300, 110 to 40,
            128 to 128, 128 to 280, 175 to 110, 176 to 110, 210 to 109, 210 to 110,
            400 to 52, 400 to 180)
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            for (scale in listOf(1f, 1.5f, 2f)) {
                val config = Configuration(app.resources.configuration).apply { fontScale = scale }
                val context = app.createConfigurationContext(config)
                for ((w, h) in sizes) {
                    val labels = renderAt(context, SizeF(w.toFloat(), h.toFloat()), reading)
                    assertTrue("Missing level at ${w}x$h, scale $scale", "100%" in labels)
                    if (scale == 1f && w == 400) {
                        assertTrue(labels.any { it.startsWith("Full in ") })
                        if (h == 180) {
                            assertTrue("Power" in labels && labels.any { it.startsWith("8.3 W · ") })
                            assertTrue("Temperature" in labels && labels.any { it.endsWith("°F") })
                        } else {
                            assertFalse("Power" in labels || "Temperature" in labels)
                        }
                    }
                }
                val sparse = renderAt(context, SizeF(300f, 180f), reading.copy(
                    temperatureC = null, powerWatts = null, estimatedTimeRemainingSeconds = null))
                assertFalse(sparse.any { it.contains("°") || it.startsWith("Full in") || it.contains(" W · ") })
                assertTrue("—" in renderAt(context, SizeF(48f, 40f), null))
            }
        }
    }

    private fun renderAt(context: Context, size: SizeF, reading: BatteryTelemetry?): List<String> {
        val settings = UserSettings(temperatureUnit = TemperatureUnit.FAHRENHEIT)
        val views = BatteryOverviewWidget.layout(context, reading, settings, size)
        val host = FrameLayout(context)
        host.addView(views.apply(context, host))
        val density = context.resources.displayMetrics.density
        val width = (size.width * density).roundToInt()
        val height = (size.height * density).roundToInt()
        host.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        host.layout(0, 0, width, height)
        val labels = host.descendants.filterIsInstance<TextView>().filter { it.visibility == View.VISIBLE }.toList()
        for (label in labels) {
            val bounds = android.graphics.Rect(0, 0, label.width, label.height)
            host.offsetDescendantRectToMyCoords(label, bounds)
            val message = "${label.text} at $size and font scale ${context.resources.configuration.fontScale}"
            assertTrue(message, bounds.left >= 0 && bounds.top >= 0 && bounds.right <= width && bounds.bottom <= height)
            assertTrue(message, label.paint.measureText(label.text.toString()) <=
                label.width - label.paddingLeft - label.paddingRight + 1)
            assertTrue(message, label.layout.height <= label.height - label.paddingTop - label.paddingBottom)
        }
        return labels.map { it.text.toString() }
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun bindingAWidgetPublishesAnActualBatteryLevel() {
        val app = ApplicationProvider.getApplicationContext<BattFoApplication>()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val manager = AppWidgetManager.getInstance(app)
        lateinit var host: AppWidgetHost
        instrumentation.runOnMainSync { host = AppWidgetHost(app, 7143) }
        val id = host.allocateAppWidgetId()
        try {
            val automation = instrumentation.uiAutomation
            automation.adoptShellPermissionIdentity(android.Manifest.permission.BIND_APPWIDGET)
            try {
                assertTrue(manager.bindAppWidgetIdIfAllowed(id, ComponentName(app, BatteryWidgetReceiver::class.java)))
            } finally {
                automation.dropShellPermissionIdentity()
            }
            val deadline = SystemClock.elapsedRealtime() + 15_000
            var populated = false
            while (!populated && SystemClock.elapsedRealtime() < deadline) {
                instrumentation.runOnMainSync {
                    val view = host.createView(app, id, manager.getAppWidgetInfo(id))
                    populated = view.descendants.filterIsInstance<TextView>().any {
                        it.text.toString().matches(Regex("[0-9]{1,3}%"))
                    }
                }
                if (!populated) SystemClock.sleep(150)
            }
            assertTrue("Launcher never received a populated widget", populated)
        } finally {
            host.deleteHost()
        }
    }
}
