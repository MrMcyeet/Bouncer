package io.github.mrmcyeet.bouncer.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PictureInPicture
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.mrmcyeet.bouncer.core.Category
import io.github.mrmcyeet.bouncer.core.Control
import io.github.mrmcyeet.bouncer.core.ControlKind
import io.github.mrmcyeet.bouncer.core.Controls

private fun Category.icon() = when (this) {
    Category.NETWORK -> Icons.Rounded.Wifi
    Category.DEVICES -> Icons.Rounded.Bluetooth
    Category.LOCATION -> Icons.Rounded.LocationOn
    Category.ACCOUNTS -> Icons.Rounded.Person
    Category.DISPLAY -> Icons.Rounded.Wallpaper
    Category.APPS -> Icons.Rounded.Apps
    Category.APPS_IN_APPS -> Icons.Rounded.PictureInPicture
    Category.COMMUNICATION -> Icons.Rounded.Call
    Category.CAMERA -> Icons.Rounded.CameraAlt
    Category.SYSTEM -> Icons.Rounded.Settings
    Category.SAMSUNG -> Icons.Rounded.Shield
}

@Composable
fun RulesTab(ui: DeviceUi, modifier: Modifier) {
    // Only what this phone reports it can do. Knox controls only once the phone has Knox.
    val shown = Controls.all.filter { it.key in ui.supported }
    val byCat = shown.groupBy { it.category }
    LazyColumn(modifier.fillMaxWidth()) {
        item {
            Text(
                "Switch something on to let her change it. Everything switched off is locked.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            )
        }
        if (ui.device.capabilities.knoxAvailable && ui.device.status.knoxLicense != "active") {
            item {
                Card(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                ) {
                    ListItem(
                        headlineContent = { Text("Samsung Knox controls are optional") },
                        supportingContent = { Text("They need a Knox license key (More → Samsung Knox). Everything outside the Samsung Knox section works without one.") },
                        leadingContent = { Icon(Icons.Rounded.Lock, null) },
                        colors = ListItemDefaults.colors(
                            containerColor = Color.Transparent,
                            headlineColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            supportingColor = MaterialTheme.colorScheme.onTertiaryContainer,
                            leadingIconColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        ),
                    )
                }
            }
        }
        items(Category.entries.filter { byCat[it] != null }, key = { it.name }) { cat ->
            CategoryCard(ui, cat, byCat.getValue(cat))
        }
        item { Spacer(Modifier.size(24.dp)) }
    }
}

@Composable
private fun CategoryCard(ui: DeviceUi, cat: Category, controls: List<Control>) {
    var open by rememberSaveable(cat) { mutableStateOf(false) }
    val allowed = controls.count { ui.policy.controls[it.key] != true }
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        ListItem(
            modifier = Modifier.clickable { open = !open },
            headlineContent = { Text(cat.title) },
            supportingContent = { Text("$allowed of ${controls.size} allowed · ${cat.blurb}") },
            leadingContent = { ShapeBadge(cat.icon(), 40.dp) },
            trailingContent = { Icon(if (open) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null) },
            colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        )
        AnimatedVisibility(open) {
            Column {
                controls.forEach { c ->
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    ControlRow(ui, c)
                }
            }
        }
    }
}

@Composable
private fun ControlRow(ui: DeviceUi, c: Control) {
    val restricted = ui.policy.controls[c.key] == true
    val failure = ui.device.status.failures[c.key]
    val knoxInactive = c.kind == ControlKind.KNOX && ui.device.status.knoxLicense != "active"
    ListItem(
        headlineContent = { Text(c.title) },
        supportingContent = {
            Column {
                // Descriptions say what locking does, so label the current state to avoid confusion.
                if (restricted) Text("Locked · " + c.description)
                else Text("Allowed · When locked: " + c.description)
                c.warning?.let { Text(it, color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.bodySmall) }
                failure?.let { Text("Couldn't apply: $it", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        trailingContent = {
            Switch(
                checked = !restricted,
                enabled = !knoxInactive,
                onCheckedChange = { allow -> ui.act { ui.repo.setControl(c.key, !allow) } },
            )
        },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
    )
}
