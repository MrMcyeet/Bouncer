package io.github.mrmcyeet.bouncer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Inbox
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.mrmcyeet.bouncer.core.AppState
import io.github.mrmcyeet.bouncer.core.CommandType
import io.github.mrmcyeet.bouncer.core.Controls

@Composable
fun OverviewTab(ui: DeviceUi, modifier: Modifier) {
    val pending = ui.requests.filter { it.status == AppState.PENDING }
    var finding by remember { mutableStateOf(false) }
    if (finding) FindDialog(ui) { finding = false }
    LazyColumn(modifier.fillMaxWidth()) {
        item { StatusCard(ui) }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!ui.local) {
                    FilledTonalButton(onClick = { ui.command(CommandType.LOCK, doing = "Locking the phone", done = "Phone locked") }, Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Lock, null, Modifier.size(ButtonDefaults.IconSize)); Spacer(Modifier.width(8.dp)); Text("Lock now")
                    }
                }
                FilledTonalButton(onClick = { ui.command(CommandType.SYNC, doing = "Syncing", done = "Synced") }, Modifier.weight(1f)) {
                    Icon(Icons.Rounded.Sync, null, Modifier.size(ButtonDefaults.IconSize)); Spacer(Modifier.width(8.dp)); Text("Sync now")
                }
            }
        }
        if (!ui.local) item {
            val fix = ui.device.status.location
            Button(
                onClick = { finding = true },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                colors = if (ui.device.status.alarmOn) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError) else ButtonDefaults.buttonColors(),
            ) {
                Icon(Icons.Rounded.MyLocation, null, Modifier.size(ButtonDefaults.IconSize)); Spacer(Modifier.width(8.dp))
                Text(when {
                    ui.device.status.alarmOn -> "Alarm is going · tap to stop"
                    fix == null -> "Find phone"
                    else -> "Find phone · located ${relativeTime(fix.at)}"
                })
            }
        }
        item { SectionTitle("App requests") }
        if (pending.isEmpty()) {
            item { EmptyState(Icons.Rounded.Inbox, "No requests", "When she installs or asks for an app, it shows up here for you to approve.") }
        }
        items(pending, key = { it.packageName }) { r ->
            ElevatedCard(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(ui.repo, r.packageName, 48.dp)
                    Column(Modifier.weight(1f).padding(start = 16.dp)) {
                        Text(r.label.ifBlank { r.packageName }, style = MaterialTheme.typography.titleMedium)
                        Text(
                            (if (r.source == "install") "Installed, waiting for approval" else "Asked for this app") + " · " + relativeTime(r.createdAt),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (r.note.isNotBlank()) Text("“${r.note}”", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { ui.act("Denied") { if (r.packageName in ui.inventory.apps) ui.repo.setAppState(r.packageName, AppState.BLOCKED) else ui.repo.forgetApp(r.packageName) } }, Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Close, null, Modifier.size(ButtonDefaults.IconSize)); Spacer(Modifier.width(8.dp)); Text("Deny")
                    }
                    Button(onClick = { ui.act("Approved") { ui.repo.setAppState(r.packageName, AppState.ALLOWED) } }, Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Check, null, Modifier.size(ButtonDefaults.IconSize)); Spacer(Modifier.width(8.dp)); Text("Approve")
                    }
                }
            }
        }
        if (ui.device.status.lastCrash.isNotBlank()) item(key = "crash") {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                Text("Bouncer closed unexpectedly on this phone", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.error)
                Text(ui.device.status.lastCrash.take(600), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        val failures = ui.device.status.failures
        if (failures.isNotEmpty()) {
            item { SectionTitle("Couldn't apply") }
            items(failures.entries.toList(), key = { "f" + it.key }) { (key, why) ->
                Card(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                ) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.WarningAmber, null, tint = MaterialTheme.colorScheme.onErrorContainer)
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(Controls.byKey[key]?.title ?: when (key) { Controls.FAIL_DNS -> "Forced DNS"; Controls.FAIL_VPN -> "Always-on VPN"; Controls.FAIL_CHROME -> "Chrome settings"; Controls.FAIL_RESET -> "Reset protection"; Controls.FAIL_WATCHER -> "Browsing log and in-page blocking"; else -> if (key.startsWith(Controls.FAIL_SCREENS)) "Blocked screens in " + key.removePrefix(Controls.FAIL_SCREENS).let { ui.inventory.apps[it]?.label?.ifBlank { null } ?: it } else if (key.startsWith(Controls.FAIL_REMOVE)) key.removePrefix(Controls.FAIL_REMOVE).let { ui.inventory.apps[it]?.label?.ifBlank { null } ?: it } + " came back" else if (key.startsWith("app:")) ui.inventory.apps[key.removePrefix("app:")]?.label?.ifBlank { null } ?: key.removePrefix("app:") else key }, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onErrorContainer)
                            Text(if (key.startsWith("app:") && "pause" in why) "$why. In Apps, either allow it, or tap it and use Disable." else why, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                        }
                    }
                }
            }
        }
        item { Spacer(Modifier.size(24.dp)) }
    }
}

@Composable
private fun StatusCard(ui: DeviceUi) {
    val d = ui.device
    val s = d.status
    val healthy = s.isDeviceOwner && s.failures.isEmpty()
    Card(
        Modifier.fillMaxWidth().padding(16.dp),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(
            containerColor = if (healthy) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.tertiaryContainer,
        ),
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            ShapeBadge(
                if (healthy) Icons.Rounded.Shield else Icons.Rounded.WarningAmber, 64.dp,
                container = MaterialTheme.colorScheme.surface, content = MaterialTheme.colorScheme.primary,
            )
            Column(Modifier.padding(start = 16.dp)) {
                Text(
                    when {
                        !s.isDeviceOwner -> "Not fully managed"
                        healthy -> "Protected"
                        else -> "Protected, with issues"
                    },
                    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                )
                Text("${d.manufacturer.replaceFirstChar { it.uppercase() }} ${d.model} · Android ${androidVersion(d.sdkInt)}", style = MaterialTheme.typography.bodyMedium)
                Text("Last checked in ${relativeTime(s.lastSeen)}" + (if (s.batteryPercent >= 0) " · ${s.batteryPercent}% battery" else ""), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

fun androidVersion(sdk: Int): String = when (sdk) {
    31 -> "12"; 32 -> "12L"; 33 -> "13"; 34 -> "14"; 35 -> "15"; 36 -> "16"; 37 -> "17"; 38 -> "18"
    else -> "API $sdk"
}
