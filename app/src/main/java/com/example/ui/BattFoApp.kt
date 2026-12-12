package com.example.ui

import androidx.activity.compose.BackHandler
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import com.example.ui.screens.SettingsPage
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Dashboard
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Power
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Power
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.screens.ChargingScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.DetailsScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.viewmodel.BatteryViewModel

enum class BattFoDestination(
    val route: String,
    val title: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    DASHBOARD("dashboard", "Dashboard", Icons.Filled.Dashboard, Icons.Outlined.Dashboard),
    DETAILS("details", "Details", Icons.Filled.Info, Icons.Outlined.Info),
    CHARGING("charging", "Charging", Icons.Filled.Power, Icons.Outlined.Power),
    HISTORY("history", "History", Icons.Filled.History, Icons.Outlined.History),
    SETTINGS("settings", "Settings", Icons.Filled.Settings, Icons.Outlined.Settings)
}

@Composable
private fun RowScope.ExpressivePillNavItem(
    destination: BattFoDestination,
    selected: Boolean,
    showLabel: Boolean,
    onClick: () -> Unit
) {
    val containerColor = androidx.compose.animation.animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "navContainerColor"
    )
    val contentColor = androidx.compose.animation.animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "navContentColor"
    )
    val scale = animateFloatAsState(
        targetValue = if (selected) 1f else 0.96f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "navScale"
    )

    Box(
        modifier = (if (selected || !showLabel) Modifier.weight(1f) else Modifier.width(56.dp))
            .height(52.dp)
            .graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            }
            .drawBehind {
                val radius = size.minDimension / 2f
                drawRoundRect(containerColor.value, cornerRadius = CornerRadius(radius))
            }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = if (selected && showLabel) 16.dp else 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                painter = rememberVectorPainter(if (selected) destination.selectedIcon else destination.unselectedIcon),
                contentDescription = destination.title,
                tint = { contentColor.value },
                modifier = Modifier.size(22.dp)
            )
            AnimatedVisibility(
                visible = selected && showLabel,
                enter = expandHorizontally(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessLow
                    )
                ) + fadeIn(),
                exit = shrinkHorizontally(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessLow
                    )
                ) + fadeOut()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Spacer(modifier = Modifier.width(8.dp))
                    BasicText(
                        text = destination.title,
                        color = { contentColor.value },
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold),
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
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
    BackHandler(enabled = inSettingsPage, onBack = settingsBack)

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

    Box(modifier = modifier.fillMaxSize()) {

        Scaffold(
            topBar = {
                CenterAlignedTopAppBar(
                    navigationIcon = {
                        if (inSettingsPage) {
                            IconButton(onClick = settingsBack) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                            }
                        }
                    },
                    title = {
                        if (inSettings) {
                            Text(settingsPage.title, style = MaterialTheme.typography.titleLarge)
                        } else Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Bolt,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "BattFo",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    },
                    colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            },
            bottomBar = {
                if (inSettingsPage) {
                    Spacer(Modifier.navigationBarsPadding())
                } else Box(
                    modifier = Modifier.fillMaxWidth().navigationBarsPadding()
                        .padding(start = 12.dp, end = 12.dp, bottom = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    BoxWithConstraints(Modifier.widthIn(max = 420.dp).fillMaxWidth()) {
                        val labelStyle = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold)
                        val measurer = rememberTextMeasurer()
                        val widestLabel = remember(measurer, labelStyle) {
                            BattFoDestination.entries.maxOf { measurer.measure(it.title, labelStyle).size.width }
                        }
                        val labelWidth = with(LocalDensity.current) { widestLabel.toDp() }
                        // Reserve room for the other four tabs, icon, label gap and padding.
                        val showNavLabels = maxWidth >= 56.dp * (BattFoDestination.entries.size - 1) + 70.dp + labelWidth
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(64.dp)
                                .testTag("floating_navigation_bar"),
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            tonalElevation = 3.dp,
                            shadowElevation = 10.dp
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 4.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                BattFoDestination.entries.forEach { destination ->
                                    ExpressivePillNavItem(
                                        destination = destination,
                                        selected = currentDestination == destination,
                                        showLabel = showNavLabels,
                                        onClick = { currentDestination = destination }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 840.dp)
                        .align(Alignment.TopCenter)
                ) {
                    when (currentDestination) {
                        BattFoDestination.DASHBOARD -> DashboardScreen(viewModel = viewModel)
                        BattFoDestination.DETAILS -> DetailsScreen(viewModel = viewModel)
                        BattFoDestination.CHARGING -> ChargingScreen(viewModel = viewModel)
                        BattFoDestination.HISTORY -> HistoryScreen(viewModel = viewModel)
                        BattFoDestination.SETTINGS -> SettingsScreen(viewModel, settingsPage) { settingsPage = it }
                    }
                }
            }
        }
    }
}
