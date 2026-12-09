package com.example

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
            val views = BatteryOverviewWidget.layout(app, reading, repository.preferences.settings.value, medium)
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
        assertTrue(medium.any { it.startsWith("Updated ") })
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
