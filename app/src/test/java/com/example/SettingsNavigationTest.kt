package com.example

import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.model.WidgetRefreshInterval
import com.example.ui.BattFoApp
import com.example.ui.BattFoDestination
import com.example.ui.theme.BattFoTheme
import com.example.ui.viewmodel.BatteryViewModel
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w400dp-h880dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsNavigationTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun backupHasItsOwnPageAndBackReturnsToDataSettings() {
        val app = ApplicationProvider.getApplicationContext<BattFoApplication>()
        val viewModel = BatteryViewModel(app)
        compose.setContent {
            BattFoTheme(dynamicColor = false) {
                BattFoApp(viewModel, requestedDestination = BattFoDestination.SETTINGS)
            }
        }
        compose.onNodeWithText("Data & storage").performClick()
        compose.onNodeWithText("Backup & restore").performClick()
        compose.onNodeWithText("Export backup").assertIsDisplayed()
        compose.onNodeWithText("Choose backup file").assertIsDisplayed()
        compose.onNodeWithText("Clear battery history").assertDoesNotExist()
        compose.onNodeWithText("Reset settings").assertDoesNotExist()

        val file = File.createTempFile("settings-preview", ".battfo", app.cacheDir)
        try {
            file.writeText("""{"backupType":"battfo-backup","schemaVersion":1,"settings":{},
                "batteryHistory":{"snapshots":[],"chargingSessions":[]}}""")
            compose.runOnIdle { viewModel.previewBackup(Uri.fromFile(file)) }
            compose.waitUntil(5_000) {
                compose.onAllNodesWithText("Restore this backup?").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("0 battery readings", substring = true).assertIsDisplayed()
            compose.onNodeWithText("Replace and restore").assertIsDisplayed()
            compose.onNodeWithText("Cancel").performClick()
            compose.onNodeWithText("Restore this backup?").assertDoesNotExist()
        } finally {
            file.delete()
        }

        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Backup & restore").assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Battery monitoring").assertIsDisplayed()
        compose.onNodeWithText("About BattFo").performScrollTo().performClick()
        compose.onNodeWithTag("developer_card").performScrollTo().assertIsDisplayed()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Battery monitoring").assertIsDisplayed()
    }

    @Test
    fun widgetAndBatteryMonitoringShareTheSameToggle() {
        val app = ApplicationProvider.getApplicationContext<BattFoApplication>()
        val viewModel = BatteryViewModel(app)
        compose.setContent {
            BattFoTheme(dynamicColor = false) {
                BattFoApp(viewModel, requestedDestination = BattFoDestination.SETTINGS)
            }
        }

        compose.onNodeWithText("Home screen widget").performClick()
        compose.onNodeWithText("Every 30 minutes").assertIsEnabled().performClick()
        compose.onNodeWithText("Background monitoring disabled").assertIsOff().performClick()
        compose.onNodeWithText("Background monitoring enabled").assertIsOn()
        compose.onNodeWithText("Every 30 minutes").assertIsSelected().assertIsNotEnabled()
        compose.onNodeWithText("Every hour").assertIsNotEnabled()
        assertEquals(WidgetRefreshInterval.OFF, viewModel.settings.value.effectiveWidgetRefreshInterval)

        compose.onNodeWithContentDescription("Back").performClick()
        compose.onNodeWithText("Battery monitoring").performClick()
        compose.onNodeWithText("Background monitoring").assertIsOn().performClick()
        compose.onNodeWithContentDescription("Back").performClick()

        compose.onNodeWithText("Home screen widget").performClick()
        compose.onNodeWithText("Background monitoring disabled").assertIsOff()
        compose.onNodeWithText("Every 30 minutes").assertIsSelected().assertIsEnabled()
        assertEquals(WidgetRefreshInterval.THIRTY_MINUTES, viewModel.settings.value.effectiveWidgetRefreshInterval)
    }
}
