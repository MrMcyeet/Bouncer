package io.github.mrmcyeet.bouncer.ui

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

private data class Item(val pkg: String, val label: String, val system: Boolean, val essential: Boolean, val installed: Boolean, val state: String)

private enum class Filter(val label: String) { ALL("All"), ALLOWED("Allowed"), BLOCKED("Blocked"), PENDING("Waiting") }

@Composable
fun AppsTab(ui: DeviceUi, modifier: Modifier) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(Filter.ALL) }
    var showSystem by rememberSaveable { mutableStateOf(false) }

    val installed = ui.inventory.apps.map { (pkg, a) ->
        Item(pkg, a.label.ifBlank { pkg }, a.system, a.essential, true, if (a.essential) AppState.ALLOWED else ui.policy.apps[pkg] ?: AppState.PENDING)
    }
    // Apps she asked for that aren't installed yet.
    val asked = ui.requests.filter { it.packageName !in ui.inventory.apps }.map {
        Item(it.packageName, it.label.ifBlank { it.packageName }, false, false, false, ui.policy.apps[it.packageName] ?: AppState.PENDING)
    }
    val rows = (installed + asked)
        .filter { showSystem || !it.system || it.state == AppState.PENDING }
        .filter { query.isBlank() || it.label.contains(query, true) || it.pkg.contains(query, true) }
        .filter {
            when (filter) {
                Filter.ALL -> true
                Filter.ALLOWED -> it.state == AppState.ALLOWED
                Filter.BLOCKED -> it.state == AppState.BLOCKED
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
                "Only allowed apps can be opened. New installs wait for your approval; Play Store updates to allowed apps still install.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }
        if (rows.isEmpty()) item { EmptyState(Icons.Rounded.SearchOff, "No apps here", "Try another filter or search.") }
        items(rows, key = { it.pkg }) { r -> AppRow(ui, r) }
        item { Spacer(Modifier.size(24.dp)) }
    }
}

@Composable
private fun AppRow(ui: DeviceUi, r: Item) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        AppIcon(ui.repo, r.pkg)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(r.label, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                when {
                    r.essential -> "Always allowed (needed by the phone)"
                    !r.installed -> "Not installed yet"
                    r.state == AppState.PENDING -> "Waiting for approval"
                    else -> r.pkg
                },
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (!r.essential) {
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
