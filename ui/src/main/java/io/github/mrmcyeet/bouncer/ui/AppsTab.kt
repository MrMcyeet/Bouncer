package io.github.mrmcyeet.bouncer.ui

import androidx.compose.foundation.clickable
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.remember
import io.github.mrmcyeet.bouncer.core.CommandType
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.mrmcyeet.bouncer.core.AppState

private data class Item(val pkg: String, val label: String, val system: Boolean, val essential: Boolean, val installed: Boolean, val state: String, val version: String = "", val removed: Boolean = false)

private enum class Filter(val label: String) { ALL("All"), ALLOWED("Allowed"), BLOCKED("Blocked"), PENDING("Waiting") }

@Composable
fun AppsTab(ui: DeviceUi, modifier: Modifier) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(Filter.ALL) }
    var showSystem by rememberSaveable { mutableStateOf(false) }
    var installing by remember { mutableStateOf(false) }
    var details by remember { mutableStateOf<Item?>(null) }
    var job by remember { mutableStateOf<InstallJob?>(null) }

    val installed = ui.inventory.apps.map { (pkg, a) ->
        Item(pkg, a.label.ifBlank { pkg }, a.system, a.essential, !a.removed, if (a.essential) AppState.ALLOWED else ui.policy.apps[pkg] ?: AppState.PENDING, a.versionName, a.removed)
    }
    // Apps she asked for that aren't installed yet.
    val asked = ui.requests.filter { it.packageName !in ui.inventory.apps }.map {
        Item(it.packageName, it.label.ifBlank { it.packageName }, false, false, false, ui.policy.apps[it.packageName] ?: AppState.PENDING)
    }
    // Disabled apps the phone no longer lists, so they can always be switched back on.
    val gone = ui.policy.apps.filter { it.value == AppState.DISABLED && it.key !in ui.inventory.apps }.keys.map {
        Item(it, it, true, false, false, AppState.DISABLED)
    }
    val rows = (installed + asked + gone)
        .filter { showSystem || !it.system || (it.state == AppState.PENDING && !it.removed) }
        .filter { query.isBlank() || it.label.contains(query, true) || it.pkg.contains(query, true) }
        .filter {
            when (filter) {
                Filter.ALL -> true
                Filter.ALLOWED -> it.state == AppState.ALLOWED
                Filter.BLOCKED -> it.state == AppState.BLOCKED || it.state == AppState.DISABLED
                Filter.PENDING -> it.state == AppState.PENDING
            }
        }
        .sortedWith(compareBy<Item> { it.state != AppState.PENDING }.thenBy { it.label.lowercase() })

    LazyColumn(modifier.fillMaxWidth()) {
        item {
            OutlinedTextField(
                query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text("Search apps") }, leadingIcon = { Icon(Icons.Rounded.Search, null) },
                singleLine = true, shape = CircleShape,
            )
        }
        item {
            LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(Filter.entries) { f -> FilterChip(filter == f, { filter = f }, label = { Text(f.label) }) }
                item { FilterChip(showSystem, { showSystem = !showSystem }, label = { Text("System apps") }) }
            }
        }
        item {
            Text(
                "Only allowed apps can be opened. New installs wait for your approval; Play Store updates to allowed apps still install. Tap an app to uninstall it, or to disable a built-in app.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
        item {
            FilledTonalButton(onClick = { installing = true }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                Icon(Icons.Rounded.InstallMobile, null, Modifier.size(ToggleButtonDefaults.IconSize))
                Text("  Install an app on this phone")
            }
        }
        if (rows.isEmpty()) item { EmptyState(Icons.Rounded.SearchOff, "No apps here", "Try another filter or search.") }
        items(rows, key = { it.pkg }) { r -> AppRow(ui, r) { details = r } }
        item { Spacer(Modifier.size(24.dp)) }
    }
    if (installing) InstallDialog(ui, onStarted = { job = it }) { installing = false }
    job?.let { InstallProgressDialog(ui, it) { job = null } }
    details?.let { AppDetailsDialog(ui, it) { details = null } }
}

/** Sends an APK (a link, or a file from this phone) to the managed phone, which installs it without asking her. */
@Composable
private fun InstallDialog(ui: DeviceUi, onStarted: (InstallJob) -> Unit, onDismiss: () -> Unit) {
    var url by remember { mutableStateOf("") }
    val ok = url.trim().startsWith("https://")
    val context = androidx.compose.ui.platform.LocalContext.current.applicationContext
    val picker = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) { onStarted(startFileInstall(ui, context, uri)); onDismiss() }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Install an app") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Send an app file (APK) to the phone. It installs silently and the app is allowed right away.")
                FilledTonalButton(onClick = { picker.launch("*/*") }, Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.InstallMobile, null, Modifier.size(ToggleButtonDefaults.IconSize))
                    Text("  Choose an APK file on this phone")
                }
                Text("Or paste a direct link to one:", style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(url, { url = it }, label = { Text("https://…/app.apk") }, singleLine = true,
                    isError = url.isNotBlank() && !ok, modifier = Modifier.fillMaxWidth())
                Text(
                    "Only use files and links you trust. Files up to ${io.github.mrmcyeet.bouncer.core.DeviceRepository.MAX_FILE_BYTES / 1024 / 1024} MB; a link is faster for big apps. Play Store apps can't be installed this way: allow the app here and she can install it from the Play Store.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            Button(enabled = ok, onClick = { onStarted(startLinkInstall(ui, url.trim())); onDismiss() }) { Text("Install") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun AppDetailsDialog(ui: DeviceUi, r: Item, onDismiss: () -> Unit) {
    val canUninstall = r.installed && !r.system && !r.essential
    val disabled = r.state == AppState.DISABLED
    val canDisable = r.installed && r.system && !r.essential
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { AppIcon(ui.repo, r.pkg, 48.dp) },
        title = { Text(r.label) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(r.pkg, style = MaterialTheme.typography.bodySmall)
                if (r.version.isNotBlank()) Text("Version ${r.version}", style = MaterialTheme.typography.bodySmall)
                Text(
                    when {
                        r.removed -> "This built-in app has been removed from the phone. Restore brings it back."
                        !r.installed -> "Not installed on the phone."
                        r.essential -> "The phone needs this app, so it can't be blocked or uninstalled."
                        disabled -> "This app is disabled: it's hidden from the phone and can't run. Enabling it brings it back as an allowed app."
                        r.system -> "This app is built into the phone. Disable hides it and stops it running. Remove from phone goes further and takes it off entirely, like a debloat tool; Android may refuse for some apps, and you can restore it from here later."
                        else -> "Uninstalling removes the app and its data from the phone right away, without asking her."
                    },
                    modifier = Modifier.padding(top = 8.dp),
                )
                if ((disabled && !r.removed) || canDisable) FilledTonalButton(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    onClick = {
                        // setAppStates (not setAppState): this is a parent's choice, not an answer to a request of hers.
                        if (disabled) ui.act("Enabling ${r.label}…") { ui.repo.setAppStates(mapOf(r.pkg to AppState.ALLOWED)) }
                        else ui.act("Disabling ${r.label}…") { ui.repo.setAppStates(mapOf(r.pkg to AppState.DISABLED)) }
                        onDismiss()
                    },
                ) { Text(if (disabled) "Enable" else "Disable") }
                if (r.removed) FilledTonalButton(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    onClick = { ui.act("Restoring ${r.label}…") { ui.repo.sendCommand(CommandType.RESTORE_APP, r.pkg) }; onDismiss() },
                ) { Text("Restore") }
                if (canDisable) TextButton(
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    onClick = { ui.act("Removing ${r.label}… See More → Recent actions for the result.") { ui.repo.sendCommand(CommandType.UNINSTALL_APP, r.pkg) }; onDismiss() },
                ) { Text("Remove from phone") }
            }
        },
        confirmButton = {
            if (canUninstall) Button(
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
                onClick = {
                    ui.act("Uninstalling ${r.label}…") { ui.repo.sendCommand(CommandType.UNINSTALL_APP, r.pkg) }
                    onDismiss()
                },
            ) { Text("Uninstall") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(if (canUninstall) "Cancel" else "Close") } },
    )
}

@Composable
private fun AppRow(ui: DeviceUi, r: Item, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(ui.repo, r.pkg)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(r.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                when {
                    r.essential -> "Always allowed (needed by the phone)"
                    r.removed -> "Removed from the phone · tap to restore"
                    !r.installed && r.state == AppState.DISABLED -> "Disabled · no longer on the phone"
                    !r.installed -> "Not installed yet"
                    r.state == AppState.PENDING -> "Waiting for approval"
                    r.state == AppState.DISABLED -> "Disabled · hidden and not running"
                    else -> r.pkg
                },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (!r.essential && !r.removed) {
            Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                ToggleButton(
                    checked = r.state == AppState.BLOCKED,
                    onCheckedChange = { ui.act { ui.repo.setAppState(r.pkg, AppState.BLOCKED) } },
                    shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                    modifier = Modifier.semantics { role = Role.RadioButton },
                ) { Icon(Icons.Rounded.Block, "Block", Modifier.size(ToggleButtonDefaults.IconSize)) }
                ToggleButton(
                    checked = r.state == AppState.ALLOWED,
                    onCheckedChange = { ui.act { ui.repo.setAppState(r.pkg, AppState.ALLOWED) } },
                    shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                    modifier = Modifier.semantics { role = Role.RadioButton },
                ) { Icon(Icons.Rounded.Check, "Allow", Modifier.size(ToggleButtonDefaults.IconSize)) }
            }
        }
    }
}
