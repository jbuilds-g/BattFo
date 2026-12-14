package com.example.ui

import com.example.ui.theme.screenBackground
import androidx.compose.ui.graphics.Color
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Power
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ui.components.AppTopBar
import com.example.ui.components.FloatingTabBar
import com.example.ui.components.SettingsTopBar
import com.example.ui.screens.ChargingScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.DetailsScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.SettingsPage
import com.example.ui.screens.SettingsScreen
import com.example.ui.viewmodel.BatteryViewModel
import com.jbuilds.battfo.R

enum class BattFoDestination(
    val route: String,
    val title: String,
    val icon: ImageVector
) {
    DASHBOARD("dashboard", "Dashboard", Icons.Rounded.Dashboard),
    DETAILS("details", "Details", Icons.Rounded.Info),
    CHARGING("charging", "Charging", Icons.Rounded.Power),
    HISTORY("history", "History", Icons.Rounded.History),
    SETTINGS("settings", "Settings", Icons.Rounded.Settings)
}

@Composable
fun BattFoApp(
    viewModel: BatteryViewModel,
    modifier: Modifier = Modifier,
    requestedDestination: BattFoDestination? = null,
    onDestinationHandled: () -> Unit = {}
) {
    var currentDestination by rememberSaveable { mutableStateOf(BattFoDestination.DASHBOARD) }

    var settingsPage by rememberSaveable { mutableStateOf(SettingsPage.ROOT) }
    val inSettings = currentDestination == BattFoDestination.SETTINGS
    val inSettingsPage = inSettings && settingsPage != SettingsPage.ROOT
    val settingsBack = {
        settingsPage = if (settingsPage == SettingsPage.BACKUP) SettingsPage.DATA else SettingsPage.ROOT
    }
    BackHandler(enabled = inSettings) {
        if (inSettingsPage) settingsBack()
        else currentDestination = BattFoDestination.DASHBOARD
    }

    androidx.compose.runtime.LaunchedEffect(requestedDestination) {
        if (requestedDestination != null) {
            currentDestination = requestedDestination
            onDestinationHandled()
        }
    }

    val liveTab = currentDestination == BattFoDestination.DASHBOARD ||
        currentDestination == BattFoDestination.DETAILS || currentDestination == BattFoDestination.CHARGING
    if (liveTab) {
        androidx.lifecycle.compose.LifecycleResumeEffect(viewModel.repository) {
            viewModel.repository.setLiveScreenActive(true)
            onPauseOrDispose { viewModel.repository.setLiveScreenActive(false) }
        }
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize().screenBackground()) {
        val useRail = !inSettingsPage && maxWidth >= 840.dp && maxHeight >= 480.dp
        val railWidth = 96.dp
        val keyboardVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
        if (useRail) {
            NavigationRail(
                modifier = Modifier.fillMaxHeight().width(railWidth),
                containerColor = MaterialTheme.colorScheme.surfaceContainer
            ) {
                BattFoDestination.entries.forEach { destination ->
                    NavigationRailItem(
                        selected = currentDestination == destination,
                        onClick = { currentDestination = destination },
                        icon = { Icon(destination.icon, contentDescription = null) },
                        label = { Text(destination.title, maxLines = 1) }
                    )
                }
            }
        }

        Scaffold(
            modifier = Modifier.padding(start = if (useRail) railWidth else 0.dp),
            containerColor = if (inSettingsPage) MaterialTheme.colorScheme.background else Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onBackground,
            topBar = {
                if (inSettings) {
                    SettingsTopBar(settingsPage.title, onBack = {
                        if (inSettingsPage) settingsBack()
                        else currentDestination = BattFoDestination.DASHBOARD
                    })
                } else {
                    AppTopBar("BattFo", R.drawable.ic_app_logo)
                }
            },
            bottomBar = {
                if (!inSettingsPage && !useRail && !keyboardVisible) {
                    Box(
                        modifier = Modifier.fillMaxWidth().navigationBarsPadding()
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
                        contentAlignment = Alignment.Center
                    ) {
                        FloatingTabBar(
                            destinations = BattFoDestination.entries,
                            current = currentDestination,
                            labelFor = { it.title },
                            iconFor = { it.icon },
                            onSelect = { currentDestination = it },
                            modifier = Modifier.testTag("floating_navigation_bar")
                        )
                    }
                }
            }
        ) { innerPadding ->
            val direction = LocalLayoutDirection.current
            val viewportPadding = PaddingValues(
                start = innerPadding.calculateStartPadding(direction),
                top = innerPadding.calculateTopPadding(),
                end = innerPadding.calculateEndPadding(direction)
            )
            val bottomPadding = if (keyboardVisible) 0.dp else innerPadding.calculateBottomPadding()
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(viewportPadding)
                    .consumeWindowInsets(viewportPadding)
                    .imePadding()
            ) {
                Box(
                    modifier = Modifier
                        .widthIn(max = if (inSettings) 640.dp else 840.dp)
                        .fillMaxSize()
                        .align(Alignment.TopCenter)
                ) {
                    when (currentDestination) {
                        BattFoDestination.DASHBOARD -> DashboardScreen(viewModel = viewModel, bottomPadding = bottomPadding)
                        BattFoDestination.DETAILS -> DetailsScreen(viewModel = viewModel, bottomPadding = bottomPadding)
                        BattFoDestination.CHARGING -> ChargingScreen(viewModel = viewModel, bottomPadding = bottomPadding)
                        BattFoDestination.HISTORY -> HistoryScreen(viewModel = viewModel, bottomPadding = bottomPadding)
                        BattFoDestination.SETTINGS -> SettingsScreen(viewModel, settingsPage, bottomPadding) { settingsPage = it }
                    }
                }
            }
        }
    }
}
