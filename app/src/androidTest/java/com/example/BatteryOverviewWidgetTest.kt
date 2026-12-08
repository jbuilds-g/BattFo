package com.example

import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.view.descendants
import androidx.glance.appwidget.compose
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
        fun labels(size: DpSize): List<String> {
            val views = runBlocking { BatteryOverviewWidget().compose(app, size = size) }
            var labels = emptyList<String>()
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                val host = FrameLayout(app)
                host.addView(views.apply(app, host))
                labels = host.descendants.filterIsInstance<TextView>().map { it.text.toString() }.toList()
            }
            return labels
        }
        val small = labels(DpSize(120.dp, 54.dp))
        val medium = labels(DpSize(240.dp, 130.dp))
        assertTrue(small.any { it.endsWith("%") })
        assertFalse(small.any { it.startsWith("Updated ") })
        assertTrue(medium.any { it.endsWith("%") })
        assertTrue(medium.any { it.startsWith("Updated ") })
    }
}
