package com.example.ui.screens

import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Brightness4
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onVisibilityChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.github.GitHubProfile
import com.example.data.github.GitHubProfileRepository
import com.example.model.TemperatureUnit
import com.example.model.ThemeMode
import com.example.model.UserSettings
import com.example.model.WidgetRefreshInterval
import com.example.notification.BatteryAlertManager
import com.example.ui.viewmodel.BackupState
import com.example.ui.viewmodel.BatteryViewModel
import com.jbuilds.battfo.BuildConfig
import com.jbuilds.battfo.R
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

internal enum class SettingsPage(val title: String) {
    ROOT("Settings"),
    MONITORING("Battery monitoring"),
    ALERTS("Battery alerts"),
    APPEARANCE("Appearance"),
    WIDGET("Home screen widget"),
    DATA("Data & storage"),
    BACKUP("Backup & restore"),
    ABOUT("About BattFo")
}

@Composable
internal fun SettingsScreen(
    viewModel: BatteryViewModel,
    page: SettingsPage,
    bottomPadding: Dp = 0.dp,
    onNavigate: (SettingsPage) -> Unit
) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val update = viewModel::updateSettings
    key(page) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .testTag("settings_screen")
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = bottomPadding + 16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            when (page) {
                SettingsPage.ROOT -> SettingsIndex(settings, onNavigate)
                SettingsPage.MONITORING -> MonitoringSettings(settings, update)
                SettingsPage.ALERTS -> AlertSettings(settings, update)
                SettingsPage.APPEARANCE -> AppearanceSettings(settings, update)
                SettingsPage.WIDGET -> WidgetSettings(settings, update)
                SettingsPage.DATA -> DataSettings(settings, viewModel, onNavigate)
                SettingsPage.BACKUP -> BackupSettings(viewModel)
                SettingsPage.ABOUT -> AboutSettings()
            }
        }
    }
}

@Composable
private fun SettingsIndex(settings: UserSettings, onNavigate: (SettingsPage) -> Unit) {
    val alertCount = listOf(
        settings.lowBatteryAlertEnabled, settings.fullChargeAlertEnabled, settings.highTempAlertEnabled,
        settings.slowChargingAlertEnabled, settings.unusualDrainAlertEnabled
    ).count { it }
    SettingsLinks("Battery",
        SettingsLink(SettingsPage.MONITORING,
            if (settings.backgroundMonitoringEnabled) "Background monitoring on" else "Background monitoring off",
            Icons.Default.Thermostat),
        SettingsLink(SettingsPage.ALERTS, when (alertCount) {
            0 -> "No alerts selected"
            1 -> "1 alert selected"
            else -> "$alertCount alerts selected"
        }, Icons.Default.Notifications),
        onNavigate = onNavigate
    )
    SettingsLinks("Personalization",
        SettingsLink(SettingsPage.APPEARANCE, themeLabel(settings.themeMode), Icons.Default.Brightness4),
        SettingsLink(SettingsPage.WIDGET,
            if (settings.backgroundMonitoringEnabled) "Automatic updates on"
            else "Scheduled refresh · ${widgetIntervalLabel(settings.widgetRefreshInterval)}",
            Icons.Default.Widgets),
        onNavigate = onNavigate
    )
    SettingsLinks("Data",
        SettingsLink(SettingsPage.DATA, "History retention, backups and reset", Icons.Default.Settings),
        onNavigate = onNavigate
    )
    SettingsLinks("App",
        SettingsLink(SettingsPage.ABOUT, "Version, source and licenses", Icons.Default.Info),
        onNavigate = onNavigate
    )
}

private data class SettingsLink(val page: SettingsPage, val summary: String, val icon: ImageVector)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettingsLinks(
    title: String,
    vararg links: SettingsLink,
    onNavigate: (SettingsPage) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = title,
            modifier = Modifier.padding(start = 8.dp).semantics { heading() },
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            links.forEachIndexed { index, link ->
                SegmentedListItem(
                    onClick = { onNavigate(link.page) },
                    shapes = ListItemDefaults.segmentedShapes(index, links.size),
                    modifier = Modifier.fillMaxWidth(),
                    leadingContent = { Icon(link.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                    supportingContent = { Text(link.summary) },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null) }
                ) {
                    Text(link.page.title, style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
private fun MonitoringSettings(settings: UserSettings, update: (UserSettings) -> Unit) {
    SettingsGroup("Collection") {
        ToggleRow("Background monitoring", "Record history and check alerts while BattFo is in the background.",
            settings.backgroundMonitoringEnabled) { update(settings.copy(backgroundMonitoringEnabled = it)) }
    }
    SettingsGroup("Estimates") {
        ToggleRow("Enhanced runtime estimate", "Use recent screen-on battery drain to estimate time remaining.",
            settings.enhancedRuntimeEstimation) { update(settings.copy(enhancedRuntimeEstimation = it)) }
        SettingsDivider()
        ValueSlider("Design capacity", settings.configuredCapacityMah.toFloat(), 1000f..8000f, 69,
            { "${it.roundToInt()} mAh" }, "Used as a reference for battery estimates.") {
            update(settings.copy(configuredCapacityMah = it.roundToInt()))
        }
    }
}

@Composable
private fun AppearanceSettings(settings: UserSettings, update: (UserSettings) -> Unit) {
    SettingsGroup("Theme") {
        Column(Modifier.selectableGroup()) {
            ThemeMode.entries.forEach { theme ->
                ChoiceRow(themeLabel(theme), settings.themeMode == theme) { update(settings.copy(themeMode = theme)) }
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            SettingsDivider()
            ToggleRow("Dynamic color", "Use colors from your Android wallpaper.", settings.useDynamicColor) {
                update(settings.copy(useDynamicColor = it))
            }
        }
        SettingsDivider()
        ToggleRow("Pure black in dark mode", "Use black surfaces when the dark theme is active.", settings.amoledMode) {
            update(settings.copy(amoledMode = it))
        }
    }
    SettingsGroup("Units") {
        Column(Modifier.selectableGroup()) {
            ChoiceRow("Celsius (°C)", settings.temperatureUnit == TemperatureUnit.CELSIUS) {
                update(settings.copy(temperatureUnit = TemperatureUnit.CELSIUS))
            }
            ChoiceRow("Fahrenheit (°F)", settings.temperatureUnit == TemperatureUnit.FAHRENHEIT) {
                update(settings.copy(temperatureUnit = TemperatureUnit.FAHRENHEIT))
            }
        }
    }
}

@Composable
private fun WidgetSettings(settings: UserSettings, update: (UserSettings) -> Unit) {
    SettingsGroup("Automatic updates") {
        ToggleRow(
            if (settings.backgroundMonitoringEnabled) "Background monitoring enabled" else "Background monitoring disabled",
            "When Background monitoring is enabled, the widget updates automatically as battery readings change.",
            settings.backgroundMonitoringEnabled
        ) { update(settings.copy(backgroundMonitoringEnabled = it)) }
    }
    SettingsGroup("Scheduled refresh") {
        val scheduledRefreshAvailable = !settings.backgroundMonitoringEnabled
        Text(
            if (scheduledRefreshAvailable) "Android may delay scheduled widget updates."
            else "Paused while background monitoring is on.",
            Modifier.padding(16.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Column(Modifier.selectableGroup()) {
            WidgetRefreshInterval.entries.forEach { interval ->
                ChoiceRow(widgetIntervalLabel(interval), settings.widgetRefreshInterval == interval,
                    enabled = scheduledRefreshAvailable) {
                    update(settings.copy(widgetRefreshInterval = interval))
                }
            }
        }
    }
}

@Composable
private fun AlertSettings(settings: UserSettings, update: (UserSettings) -> Unit) {
    val context = LocalContext.current
    val notifications = remember(context) { NotificationManagerCompat.from(context) }
    var notificationsAllowed by remember { mutableStateOf(notifications.areNotificationsEnabled()) }
    var channelBlocked by remember { mutableStateOf(false) }
    LifecycleResumeEffect(context) {
        notificationsAllowed = notifications.areNotificationsEnabled()
        channelBlocked = notifications.getNotificationChannel(BatteryAlertManager.CHANNEL_ID)?.importance ==
            NotificationManager.IMPORTANCE_NONE
        onPauseOrDispose {}
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notificationsAllowed = notifications.areNotificationsEnabled()
    }
    val needsPermission = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    SettingsGroup("Delivery") {
        ActionRow(
            "Android notifications",
            when {
                !notificationsAllowed -> "Blocked by Android"
                channelBlocked -> "Battery alerts are muted"
                !settings.backgroundMonitoringEnabled -> "Available while BattFo is open"
                else -> "Available in the background"
            },
            Icons.Default.Notifications
        ) {
            val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                Intent(if (channelBlocked) Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS else Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    .putExtra(Settings.EXTRA_CHANNEL_ID, BatteryAlertManager.CHANNEL_ID)
            } else {
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            }
            context.startActivity(intent)
        }
        if (needsPermission && !notificationsAllowed) {
            TextButton(
                onClick = { permission.launch(Manifest.permission.POST_NOTIFICATIONS) },
                modifier = Modifier.padding(horizontal = 8.dp)
            ) { Text("Allow notifications") }
        }
    }
    SettingsGroup("Battery level") {
        ToggleRow("Low battery", null, settings.lowBatteryAlertEnabled) { update(settings.copy(lowBatteryAlertEnabled = it)) }
        if (settings.lowBatteryAlertEnabled) {
            ValueSlider("Notify at", settings.lowBatteryThreshold.toFloat(), 5f..40f, 6, { "${it.roundToInt()}%" }) {
                update(settings.copy(lowBatteryThreshold = it.roundToInt()))
            }
        }
        SettingsDivider()
        ToggleRow("Charge target", null, settings.fullChargeAlertEnabled) { update(settings.copy(fullChargeAlertEnabled = it)) }
        if (settings.fullChargeAlertEnabled) {
            ValueSlider("Notify at", settings.fullChargeThreshold.toFloat(), 60f..100f, 7, { "${it.roundToInt()}%" }) {
                update(settings.copy(fullChargeThreshold = it.roundToInt()))
            }
        }
    }
    SettingsGroup("Temperature & rate") {
        ToggleRow("High temperature", null, settings.highTempAlertEnabled) { update(settings.copy(highTempAlertEnabled = it)) }
        if (settings.highTempAlertEnabled) {
            ValueSlider("Notify at", settings.highTempThresholdC, 36f..55f, 18, { value ->
                viewTemperature(value, settings.temperatureUnit)
            }) { update(settings.copy(highTempThresholdC = it)) }
        }
        SettingsDivider()
        ToggleRow("Slow charging", "Below 80%, alert when gain averages under 5% per hour after 15 minutes.",
            settings.slowChargingAlertEnabled) { update(settings.copy(slowChargingAlertEnabled = it)) }
        SettingsDivider()
        ToggleRow("Unusual drain", "Alert when loss averages 15% per hour or more after 15 minutes unplugged.",
            settings.unusualDrainAlertEnabled) { update(settings.copy(unusualDrainAlertEnabled = it)) }
    }
}

private enum class DataAction { CLEAR_HISTORY, RESET_SETTINGS }

@Composable
private fun DataSettings(settings: UserSettings, viewModel: BatteryViewModel, onNavigate: (SettingsPage) -> Unit) {
    var confirmation by rememberSaveable { mutableStateOf<DataAction?>(null) }
    var clearing by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    SettingsGroup("History retention") {
        Column(Modifier.selectableGroup()) {
            listOf(1 to "1 day", 7 to "7 days", 30 to "30 days", -1 to "Forever").forEach { (days, label) ->
                ChoiceRow(label, settings.dataRetentionDays == days) {
                    viewModel.updateSettings(settings.copy(dataRetentionDays = days))
                }
            }
        }
    }
    SettingsGroup("Transfer") {
        DestinationRow(SettingsPage.BACKUP, "Save a copy or restore from a file", Icons.Default.Download, onNavigate)
    }
    SettingsGroup("Reset") {
        ActionRow("Clear battery history", "Delete readings and charging sessions on this device.",
            Icons.Default.Delete, enabled = !clearing) { confirmation = DataAction.CLEAR_HISTORY }
        SettingsDivider()
        ActionRow("Reset settings", "Restore your preferences to their defaults.", Icons.Default.Settings,
            enabled = !clearing) { confirmation = DataAction.RESET_SETTINGS }
        if (clearing) Text("Clearing history…", Modifier.padding(16.dp))
        message?.let { Text(it, Modifier.padding(16.dp)) }
    }
    confirmation?.let { action ->
        val clear = action == DataAction.CLEAR_HISTORY
        ConfirmAction(
            title = if (clear) "Clear battery history?" else "Reset settings?",
            message = if (clear) "All readings and charging sessions on this device will be permanently deleted."
                else "Your preferences will return to their defaults. Your battery history will be kept.",
            action = if (clear) "Clear history" else "Reset settings",
            onDismiss = { confirmation = null }
        ) {
            confirmation = null
            if (clear) {
                clearing = true
                scope.launch {
                    message = if (viewModel.clearAllHistory()) "Battery history cleared" else "Couldn't clear battery history"
                    clearing = false
                }
            } else {
                viewModel.resetSettings()
                message = "Settings reset"
            }
        }
    }
}

@Composable
private fun BackupSettings(viewModel: BatteryViewModel) {
    val state by viewModel.backupState.collectAsStateWithLifecycle()
    val busy = state is BackupState.Working
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri?.let(viewModel::exportBackup)
    }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(viewModel::previewBackup)
    }

    Text(
        "A BattFo backup includes your settings, battery readings and charging sessions.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
    SettingsGroup("Save a copy") {
        ActionRow("Export backup", "Choose where to save a JSON file.", Icons.Default.Download, enabled = !busy) {
            val date = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
            export.launch("BattFo-backup-$date.json")
        }
    }
    SettingsGroup("Restore a copy") {
        ActionRow("Choose backup file", "Review a BattFo backup before replacing your data.",
            Icons.Default.Upload, enabled = !busy) {
            // Older .battfo exports may be labeled as generic files by their document provider.
            restore.launch(arrayOf("*/*"))
        }
    }

    when (val result = state) {
        BackupState.Idle -> Unit
        is BackupState.Working -> SettingsGroup {
            SettingsRow(result.label, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }, trailing = { CircularProgressIndicator(Modifier.size(20.dp)) })
        }
        is BackupState.Message -> Surface(
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            shape = MaterialTheme.shapes.large,
            color = if (result.error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer
        ) {
            Column(Modifier.fillMaxWidth().padding(start = 16.dp, top = 12.dp, end = 8.dp)) {
                Text(result.text)
                TextButton(onClick = viewModel::dismissBackupState) { Text("Dismiss") }
            }
        }
        is BackupState.Preview -> {
            val backup = result.backup
            val date = backup.exportedAt?.let { DateFormat.getDateTimeInstance().format(Date(it)) }
            ConfirmAction(
                title = "Restore this backup?",
                message = buildString {
                    if (date != null) appendLine("Saved $date")
                    val readings = backup.snapshots.size
                    val sessions = backup.sessions.size
                    appendLine(if (readings == 1) "1 battery reading" else "$readings battery readings")
                    appendLine(if (sessions == 1) "1 charging session" else "$sessions charging sessions")
                    append("\nRestoring replaces the battery history and BattFo settings on this device.")
                },
                action = "Replace and restore",
                onDismiss = viewModel::dismissBackupState,
                onConfirm = viewModel::confirmRestore
            )
        }
    }
}

@Composable
private fun AboutSettings() {
    val context = LocalContext.current
    var license by rememberSaveable { mutableStateOf(false) }
    var githubProfile by remember { mutableStateOf<GitHubProfile?>(null) }
    var hasBeenVisible by remember { mutableStateOf(false) }
    LaunchedEffect(hasBeenVisible) {
        if (hasBeenVisible) githubProfile = GitHubProfileRepository.loadProfile()
    }
    fun open(url: String) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.onFailure {
            Toast.makeText(context, "No browser app found", Toast.LENGTH_SHORT).show()
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth().onVisibilityChanged(minFractionVisible = 0.1f) {
            if (it) hasBeenVisible = true
        },
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(104.dp)
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_launcher_foreground),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(4.dp)
                    )
                }
                Spacer(modifier = Modifier.width(16.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "BattFo",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        "Battery Monitor",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        "v${BuildConfig.VERSION_NAME}",
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Text(
                "Developer",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(modifier = Modifier.height(8.dp))

            val avatar = githubProfile?.avatar
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(
                        onClick = { open("https://github.com/jbuilds-g") }
                    )
                    .testTag("developer_card"),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerHighest
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (avatar != null) {
                        Image(
                            bitmap = avatar.asImageBitmap(),
                            contentDescription = "JBuilds GitHub profile picture",
                            modifier = Modifier
                                .size(52.dp)
                                .clip(CircleShape)
                        )
                    } else {
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.size(52.dp)
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_github),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    Column(
                        horizontalAlignment = Alignment.End
                    ) {
                        Text(
                            githubProfile?.name ?: "JBuilds",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            "@${githubProfile?.login ?: "jbuilds-g"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = { license = true },
                    modifier = Modifier.weight(1f).testTag("license_button"),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Icon(
                        Icons.Default.Security,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Licenses")
                }

                OutlinedButton(
                    onClick = { open("https://github.com/jbuilds-g/BattFo") },
                    modifier = Modifier.weight(1f),
                    shape = MaterialTheme.shapes.medium
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_github),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("View Source", maxLines = 1)
                }
            }
        }
    }
    if (license) {
        AlertDialog(
            onDismissRequest = { license = false },
            title = { Text("Licenses") },
            text = {
                val fontLicense = remember(context) {
                    context.resources.openRawResource(R.raw.google_sans_flex_license).bufferedReader().use { it.readText() }
                }
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(licenseText, style = MaterialTheme.typography.bodySmall)
                    Text(fontLicense, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = { TextButton(onClick = { license = false }) { Text("Done") } }
        )
    }
}

@Composable
private fun SettingsGroup(title: String? = null, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title != null) {
            Text(title, Modifier.padding(start = 8.dp).semantics { heading() }, color = MaterialTheme.colorScheme.primary,
                style = MaterialTheme.typography.titleSmall)
        }
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column { content() }
        }
    }
}

@Composable
private fun SettingsDivider() = HorizontalDivider(
    thickness = 2.dp,
    color = MaterialTheme.colorScheme.background
)

@Composable
private fun DestinationRow(
    page: SettingsPage,
    description: String,
    icon: ImageVector,
    onNavigate: (SettingsPage) -> Unit
) = ActionRow(page.title, description, icon) { onNavigate(page) }

@Composable
private fun ActionRow(
    label: String,
    description: String?,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    SettingsRow(label, description, icon, Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        trailing = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) })
}

@Composable
private fun ToggleRow(label: String, description: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    SettingsRow(label, description, modifier = Modifier.toggleable(checked, role = Role.Switch, onValueChange = onChange),
        trailing = {
            Switch(checked, onCheckedChange = null, thumbContent = {
                Icon(
                    if (checked) Icons.Rounded.Check else Icons.Rounded.Close,
                    contentDescription = null,
                    modifier = Modifier.size(SwitchDefaults.IconSize)
                )
            })
        })
}

@Composable
private fun ChoiceRow(label: String, selected: Boolean, enabled: Boolean = true, onSelect: () -> Unit) {
    SettingsRow(
        label,
        modifier = Modifier.selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect),
        labelColor = if (enabled) Color.Unspecified else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        trailing = { RadioButton(selected, onClick = null, enabled = enabled) }
    )
}

@Composable
private fun SettingsRow(
    label: String,
    description: String? = null,
    icon: ImageVector? = null,
    modifier: Modifier = Modifier,
    labelColor: Color = Color.Unspecified,
    trailing: (@Composable () -> Unit)? = null
) {
    ListItem(
        headlineContent = { Text(label, color = labelColor) },
        supportingContent = description?.let { { Text(it) } },
        leadingContent = icon?.let { { Icon(it, contentDescription = null, tint = MaterialTheme.colorScheme.primary) } },
        trailingContent = trailing,
        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        modifier = modifier.fillMaxWidth()
    )
}

@Composable
private fun ValueSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    format: (Float) -> String,
    description: String? = null,
    onCommit: (Float) -> Unit
) {
    var draft by remember(value) { mutableStateOf(value.coerceIn(range)) }
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text("$label · ${format(draft)}", style = MaterialTheme.typography.titleSmall)
        description?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
        Slider(
            value = draft,
            onValueChange = { draft = it },
            modifier = Modifier.semantics { contentDescription = label },
            valueRange = range,
            steps = steps,
            onValueChangeFinished = { onCommit(draft) }
        )
    }
}

@Composable
private fun ConfirmAction(title: String, message: String, action: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(message) },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        confirmButton = {
            TextButton(onClick = onConfirm,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(action) }
        }
    )
}

private fun themeLabel(theme: ThemeMode) = when (theme) {
    ThemeMode.SYSTEM -> "Follow system"
    ThemeMode.LIGHT -> "Light"
    ThemeMode.DARK -> "Dark"
}

private fun widgetIntervalLabel(interval: WidgetRefreshInterval) = when (interval) {
    WidgetRefreshInterval.OFF -> "Off"
    WidgetRefreshInterval.HOURLY -> "Every hour"
    else -> "Every ${interval.minutes} minutes"
}

private fun viewTemperature(celsius: Float, unit: TemperatureUnit) = when (unit) {
    TemperatureUnit.CELSIUS -> "${celsius.roundToInt()} °C"
    TemperatureUnit.FAHRENHEIT -> "${(celsius * 9f / 5f + 32).roundToInt()} °F"
}

private const val licenseText = """MIT License

Copyright (c) 2026 JBuilds

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE."""
