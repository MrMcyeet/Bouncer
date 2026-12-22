package io.github.mrmcyeet.bouncer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.mrmcyeet.bouncer.core.AppScreen
import io.github.mrmcyeet.bouncer.core.AppScreens
import io.github.mrmcyeet.bouncer.core.CommandType
import io.github.mrmcyeet.bouncer.core.Controls
import io.github.mrmcyeet.bouncer.core.ScreenRules
import kotlinx.coroutines.delay

private const val WATCHER_OFF =
    "Not working yet: on her phone, turn on Bouncer under Settings → Accessibility. Until then these screens still open."

/** The "Blocked screens" part of an app's page. */
internal fun LazyListScope.blockedScreens(ui: DeviceUi, r: Item, onChoose: () -> Unit) {
    val rules = ui.policy.blockedScreens[r.pkg].orEmpty()
    val single = rules.filter { it != ScreenRules.SETTINGS }.sortedBy { ScreenRules.title(it) }
    val rows = single.size + 2
    val set = { rule: String, on: Boolean -> ui.act { ui.repo.setScreenBlocked(r.pkg, rule, on) } }
    item {
        SectionTitle("Blocked screens")
        Text(
            "Stops her opening one part of ${r.label} while the rest keeps working. The screen may flash for a moment before Bouncer closes it.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
        )
        val problem = when {
            !ui.device.capabilities.blockScreens -> "Bouncer on her phone is too old for this. Use More → Update Bouncer first."
            rules.isEmpty() -> null
            !ui.device.status.watcherOn -> WATCHER_OFF
            else -> ui.device.status.failures[Controls.FAIL_SCREENS + r.pkg]
        }
        if (problem != null) Text(
            problem, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
        )
    }
    item {
        val on = ScreenRules.SETTINGS in rules
        ListItem(
            modifier = Modifier.rowFrame(segment(0, rows)), colors = rowColors(),
            headlineContent = { Text("Settings page") },
            supportingContent = { Text(if (on) "Blocked: ${r.label}'s own settings close as soon as they open." else "She can open ${r.label}'s own settings.") },
            trailingContent = { Switch(on, { set(ScreenRules.SETTINGS, it) }) },
        )
    }
    itemsIndexed(single, key = { _, it -> "screen:$it" }) { i, cls ->
        ScreenRow(AppScreen(cls), blocked = true, bySettings = false, shape = segment(i + 1, rows)) { set(cls, it) }
    }
    item {
        ListItem(
            modifier = Modifier.rowFrame(segment(rows - 1, rows)).clickable(onClick = onChoose), colors = rowColors(),
            headlineContent = { Text("Choose another screen") },
            supportingContent = { Text("Pick from the screens inside ${r.label}.") },
            trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null) },
        )
    }
}

/** Lists the screens inside one app, live from the phone, so a parent can block any of them. */
@Composable
internal fun ScreensPage(ui: DeviceUi, r: Item, modifier: Modifier, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val screens by remember(r.pkg) { ui.repo.screens(r.pkg) }.collectAsState(initial = null)
    var timedOut by remember { mutableStateOf(false) }
    LaunchedEffect(r.pkg) {
        ui.command(CommandType.LIST_SCREENS, r.pkg, doing = "Asking the phone for ${r.label}'s screens")
        delay(20_000); timedOut = true
    }
    ScreensContent(r.label, ui.policy.blockedScreens[r.pkg].orEmpty().toSet(), screens, ui.device.status.watcherOn, timedOut, modifier, onBack) { rule, on ->
        ui.act { ui.repo.setScreenBlocked(r.pkg, rule, on) }
    }
}

@Composable
fun ScreensContent(
    label: String, rules: Set<String>, screens: AppScreens?, watcherOn: Boolean, timedOut: Boolean,
    modifier: Modifier = Modifier, onBack: () -> Unit, onSet: (rule: String, on: Boolean) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val all = screens?.all.orEmpty()
    val byClass = all.associateBy { it.cls }
    val seen = screens?.seen.orEmpty().map { byClass[it] ?: AppScreen(it) }
    val found = all.filter { query.isBlank() || query.trim().let { q -> it.cls.contains(q, true) || it.label.contains(q, true) || ScreenRules.title(it.cls).contains(q, true) } }
    val row: @Composable (AppScreen, Int, Int) -> Unit = { s, i, n ->
        val bySettings = ScreenRules.SETTINGS in rules && ScreenRules.isSettings(s.cls)
        ScreenRow(s, blocked = s.cls in rules || bySettings, bySettings = bySettings, shape = segment(i, n)) { onSet(s.cls, it) }
    }
    LazyColumn(modifier.fillMaxWidth()) {
        item {
            TextButton(onClick = onBack, Modifier.padding(horizontal = 8.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, null); Spacer(Modifier.size(8.dp)); Text(label)
            }
        }
        item {
            SectionTitle("Opened on her phone just now")
            Text(
                if (watcherOn) "Open the screen you want to block on her phone. It shows up here within a few seconds, for the next 10 minutes."
                else "To see screens here as they open, turn on Bouncer under Settings → Accessibility on her phone.",
                style = MaterialTheme.typography.bodySmall, color = if (watcherOn) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
            )
        }
        itemsIndexed(seen, key = { _, it -> "seen:" + it.cls }) { i, it -> row(it, i, seen.size) }
        item {
            SectionTitle("Every screen in $label")
            Text(
                "These are the app maker's internal names. Some apps keep several pages inside one screen; those can only be blocked together.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
        }
        if (all.isEmpty()) item {
            Text(
                if (timedOut) "No answer from the phone yet. It may be off or offline." else "Waiting for the phone…",
                modifier = Modifier.padding(20.dp),
            )
        } else {
            item {
                OutlinedTextField(
                    query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                    placeholder = { Text("Search ${all.size} screens") }, singleLine = true, shape = MaterialTheme.shapes.extraLarge,
                    leadingIcon = { Icon(Icons.Rounded.Search, null) },
                    trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "Clear search") } },
                )
            }
            itemsIndexed(found, key = { _, it -> "all:" + it.cls }) { i, it -> row(it, i, found.size) }
        }
        item { Spacer(Modifier.size(32.dp)) }
    }
}

@Composable
private fun ScreenRow(s: AppScreen, blocked: Boolean, bySettings: Boolean, shape: Shape, onSet: (Boolean) -> Unit) {
    ListItem(
        modifier = Modifier.rowFrame(shape), colors = rowColors(),
        headlineContent = { Text(s.label.ifBlank { ScreenRules.title(s.cls) }) },
        supportingContent = {
            Column {
                Text(s.cls.substringAfterLast('.'), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (bySettings) Text("Blocked by the Settings page switch", color = MaterialTheme.colorScheme.primary)
                else if (s.main) Text("The app's main screen. To block it, pause the app instead.")
            }
        },
        // The main screen can't be newly blocked, but one that already is can always be switched off.
        trailingContent = { Switch(blocked, onSet, enabled = !bySettings && (blocked || !s.main)) },
    )
}
