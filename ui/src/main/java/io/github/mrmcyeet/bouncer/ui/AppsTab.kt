package io.github.mrmcyeet.bouncer.ui

import androidx.compose.foundation.clickable
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.first
import io.github.mrmcyeet.bouncer.core.CommandType
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.ButtonGroupDefaults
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

internal data class Item(val pkg: String, val label: String, val system: Boolean, val essential: Boolean, val installed: Boolean, val state: String, val version: String = "", val removed: Boolean = false)


@Composable
fun AppsTab(ui: DeviceUi, modifier: Modifier) {
    var query by rememberSaveable { mutableStateOf("") }
    var installing by remember { mutableStateOf(false) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<InstallJob?>(null) }

    val installed = ui.inventory.apps.map { (pkg, a) ->
        Item(pkg, a.label.ifBlank { pkg }, a.system, a.essential, !a.removed, if (a.essential) AppState.ALLOWED else ui.policy.apps[pkg] ?: AppState.PENDING, a.versionName, a.removed)
    }
    // Apps she asked for that aren't installed yet.
    val asked = ui.requests.filter { it.packageName !in ui.inventory.apps && it.status != AppState.BLOCKED }.map {
        Item(it.packageName, it.label.ifBlank { it.packageName }, false, false, false, ui.policy.apps[it.packageName] ?: AppState.PENDING)
    }
    // Disabled apps the phone no longer lists, so they can always be switched back on.
    val gone = ui.policy.apps.filter { it.value == AppState.DISABLED && it.key !in ui.inventory.apps }.keys.map {
        Item(it, it, true, false, false, AppState.DISABLED)
    }
    // One list with everything: waiting apps first, then the rest by name, then disabled, then removed.
    fun rank(it: Item) = when {
        it.removed -> 3
        it.state == AppState.DISABLED -> 2
        it.state == AppState.PENDING && !it.essential -> 0
        else -> 1
    }
    val rows = (installed + asked + gone)
        .filter { query.isBlank() || it.label.contains(query, true) || it.pkg.contains(query, true) }
        .sortedWith(compareBy<Item> { rank(it) }.thenBy { it.label.lowercase() })

    // An app's own page takes over the tab until the parent goes back.
    val opened = open?.let { pkg -> (installed + asked + gone).firstOrNull { it.pkg == pkg } }
    if (opened != null) { AppPage(ui, opened, modifier) { open = null }; return }

    LazyColumn(modifier.fillMaxWidth()) {
        item {
            OutlinedTextField(
                query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text("Search apps") }, leadingIcon = { Icon(Icons.Rounded.Search, null) },
                singleLine = true, shape = CircleShape,
            )
        }
        item {
            Text(
                "Only allowed apps can be opened. New installs wait for your approval; Play Store updates to allowed apps still install. Tap an app for its permissions, settings and actions. Hidden and removed apps are at the bottom.",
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
        if (rows.isEmpty()) item { EmptyState(Icons.Rounded.SearchOff, "No apps here", "Try another search.") }
        items(rows, key = { it.pkg }) { r -> AppRow(ui, r) { open = r.pkg } }
        item { Spacer(Modifier.size(24.dp)) }
    }
    if (installing) InstallDialog(ui, onStarted = { job = it }) { installing = false }
    job?.let { j ->
        InstallProgressDialog(ui, j) { finished ->
            job = null
            // Hidden early: keep watching and say how it ended.
            if (!finished) ui.launch {
                androidx.compose.runtime.snapshotFlow { j.commandId ?: j.error }.first { it != null }
                val id = j.commandId
                if (id == null) ui.toast("Not installed: " + (j.error ?: "couldn't send it")) else ui.watchCommand(id, "Installing ${j.name}", "Installed", waitMs = 15 * 60_000L)
            }
        }
    }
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
private fun AppRow(ui: DeviceUi, r: Item, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(ui.repo, r.pkg)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(r.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                when {
                    r.essential -> "Always allowed (needed by the phone)"
                    r.removed -> "Removed from the phone · tap to restore"
                    !r.installed && r.state == AppState.DISABLED -> "Hidden · no longer on the phone"
                    !r.installed -> "Not installed yet"
                    r.state == AppState.PENDING -> "Waiting for approval"
                    r.state == AppState.DISABLED -> "Hidden · no icon, not running"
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
                    onCheckedChange = { blockApp(ui, r) },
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
