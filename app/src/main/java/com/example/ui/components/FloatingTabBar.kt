package com.example.ui.components

import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun <T> FloatingTabBar(
    destinations: List<T>,
    current: T,
    labelFor: (T) -> String,
    iconFor: (T) -> ImageVector,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    showLabels: Boolean = true,
    isAction: (T) -> Boolean = { false }
) {
    BoxWithConstraints(modifier.widthIn(max = 420.dp)) {
        val colors = MaterialTheme.colorScheme
        val labelStyle = MaterialTheme.typography.labelLarge
        val iconTarget = 48.dp
        val iconSize = 20.dp
        val labelGap = 4.dp
        val buttonPadding = 12.dp
        val toolbarPadding = 4.dp
        val gaps = destinations.lastIndex.coerceAtLeast(1)
        val actionGap = ((maxWidth - toolbarPadding * 2 - iconTarget * destinations.size) / gaps)
            .coerceIn(0.dp, 8.dp)
        val labelWidth = rememberTextMeasurer().measure(labelFor(current), labelStyle).size.width
        val widthWithoutLabel = toolbarPadding * 2 + (iconTarget + actionGap) * gaps +
            buttonPadding * 2 + iconSize + labelGap
        val showLabel = showLabels && labelWidth <= with(LocalDensity.current) { (maxWidth - widthWithoutLabel).roundToPx() }
        val shape = FloatingToolbarDefaults.ContainerShape

        HorizontalFloatingToolbar(
            expanded = true,
            modifier = Modifier.border(1.dp, colors.outline.copy(alpha = 0.65f), shape),
            shape = shape,
            contentPadding = PaddingValues(horizontal = toolbarPadding, vertical = 4.dp),
            colors = FloatingToolbarDefaults.standardFloatingToolbarColors(
                toolbarContainerColor = colors.surfaceContainer
            )
        ) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()).selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(actionGap),
                verticalAlignment = Alignment.CenterVertically
            ) {
                destinations.forEach { destination ->
                    val active = destination == current
                    val label = labelFor(destination)
                    val icon = iconFor(destination)
                    val semantics = Modifier.semantics {
                        role = Role.Tab
                        selected = active
                    }
                    if (isAction(destination)) {
                        IconButton(onClick = { onSelect(destination) }, modifier = Modifier.width(iconTarget)) {
                            Icon(icon, contentDescription = label, modifier = Modifier.size(iconSize))
                        }
                    } else if (active && showLabel) {
                        FilledTonalButton(
                            onClick = { onSelect(destination) },
                            modifier = semantics,
                            contentPadding = PaddingValues(horizontal = buttonPadding, vertical = 10.dp)
                        ) {
                            Icon(icon, contentDescription = null, modifier = Modifier.size(iconSize))
                            Spacer(Modifier.width(labelGap))
                            Text(label, style = labelStyle, maxLines = 1)
                        }
                    } else {
                        FilledTonalIconToggleButton(
                            checked = active,
                            onCheckedChange = { onSelect(destination) },
                            modifier = semantics.width(iconTarget),
                            colors = IconButtonDefaults.filledTonalIconToggleButtonColors(
                                containerColor = Color.Transparent
                            )
                        ) {
                            Icon(icon, contentDescription = label, modifier = Modifier.size(iconSize))
                        }
                    }
                }
            }
        }
    }
}
