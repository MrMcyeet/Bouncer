package io.github.mrmcyeet.bouncer.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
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
import androidx.compose.ui.unit.dp
import io.github.mrmcyeet.bouncer.core.AppState
import io.github.mrmcyeet.bouncer.core.CommandType
import io.github.mrmcyeet.bouncer.core.PermState

/** Plain names for Android's permission codes. Anything not listed is shown tidied up. */
private val PERMISSION_NAMES = mapOf(
    "CAMERA" to "Camera", "RECORD_AUDIO" to "Microphone",
    "ACCESS_FINE_LOCATION" to "Precise location", "ACCESS_COARSE_LOCATION" to "Approximate location",
    "ACCESS_BACKGROUND_LOCATION" to "Location in the background", "ACCESS_MEDIA_LOCATION" to "Location saved in photos",
    "READ_CONTACTS" to "Read contacts", "WRITE_CONTACTS" to "Change contacts", "GET_ACCOUNTS" to "See accounts on the phone",
    "READ_CALENDAR" to "Read calendar", "WRITE_CALENDAR" to "Change calendar",
    "READ_SMS" to "Read text messages", "SEND_SMS" to "Send text messages", "RECEIVE_SMS" to "Receive text messages",
    "RECEIVE_MMS" to "Receive picture messages", "RECEIVE_WAP_PUSH" to "Receive service messages",
    "CALL_PHONE" to "Make phone calls", "ANSWER_PHONE_CALLS" to "Answer phone calls", "READ_PHONE_STATE" to "Phone status and identity",
    "READ_PHONE_NUMBERS" to "Read this phone's number", "READ_CALL_LOG" to "Read call history", "WRITE_CALL_LOG" to "Change call history",
    "PROCESS_OUTGOING_CALLS" to "See numbers being dialed", "ADD_VOICEMAIL" to "Add voicemail", "USE_SIP" to "Internet calls",
    "POST_NOTIFICATIONS" to "Show notifications",
    "BLUETOOTH_CONNECT" to "Connect to Bluetooth devices", "BLUETOOTH_SCAN" to "Find Bluetooth devices", "BLUETOOTH_ADVERTISE" to "Be seen over Bluetooth",
    "NEARBY_WIFI_DEVICES" to "Find nearby Wi‑Fi devices", "UWB_RANGING" to "Measure distance to nearby devices",
    "READ_MEDIA_IMAGES" to "Photos", "READ_MEDIA_VIDEO" to "Videos", "READ_MEDIA_AUDIO" to "Music and audio",
    "READ_MEDIA_VISUAL_USER_SELECTED" to "Photos and videos she picks",
    "READ_EXTERNAL_STORAGE" to "Read files", "WRITE_EXTERNAL_STORAGE" to "Change files",
    "BODY_SENSORS" to "Body sensors", "BODY_SENSORS_BACKGROUND" to "Body sensors in the background", "ACTIVITY_RECOGNITION" to "Physical activity",
)

fun permissionName(code: String): String =
    PERMISSION_NAMES[code] ?: code.lowercase().replace('_', ' ').replaceFirstChar { it.uppercase() }

/** Everything a parent can do with one app, on its own page. */
@Composable
internal fun AppPage(ui: DeviceUi, r: Item, modifier: Modifier, onBack: () -> Unit) {
    var choosingScreen by rememberSaveable(r.pkg) { mutableStateOf(false) }
    if (choosingScreen) { ScreensPage(ui, r, modifier) { choosingScreen = false }; return }
    BackHandler(onBack = onBack)
    val info = ui.inventory.apps[r.pkg]
    val disabled = r.state == AppState.DISABLED
    val onPhone = r.installed && !r.removed
    val fixed = ui.policy.appPermissions[r.pkg].orEmpty()
    val permissions = if (onPhone && !r.essential) info?.permissions.orEmpty().toList().sortedBy { permissionName(it.first) } else emptyList()

    LazyColumn(modifier.fillMaxWidth()) {
        item {
            TextButton(onClick = onBack, Modifier.padding(horizontal = 8.dp)) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, null); Spacer(Modifier.size(8.dp)); Text("All apps")
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(ui.repo, r.pkg, 64.dp)
                Column(Modifier.padding(start = 16.dp)) {
                    Text(r.label, style = MaterialTheme.typography.headlineSmall)
                    Text(r.pkg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (r.version.isNotBlank()) Text("Version ${r.version}" + if (r.system) " · built into the phone" else "", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item {
            Text(
                when {
                    r.removed -> "This built-in app has been removed from the phone. Restore brings it back."
                    !r.installed && disabled -> "This app is marked hidden but is no longer on the phone."
                    !r.installed -> "Not installed on the phone. If it's allowed, she can install it from the Play Store."
                    r.essential -> "The phone needs this app, so it's always allowed and can't be paused, hidden or removed."
                    onPhone && !disabled && ui.policy.keepRemoved[r.pkg] == true -> "You removed this built-in app and it came back, so Bouncer is removing it again. She can't open it meanwhile. Allow it to keep it."
                    disabled -> "Hidden: it has no icon, can't be opened and doesn't run. Its data is kept."
                    r.state == AppState.PENDING -> "Waiting for your approval. She can't open it until you allow it."
                    r.state == AppState.ALLOWED -> "Allowed: she can open and use this app."
                    else -> "Paused: it stays on the phone with a greyed-out icon, and she can't open it."
                },
                Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }

        if (!r.essential && !r.removed && !(disabled && !r.installed)) {
            item { SectionTitle("Access") }
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                    ToggleButton(
                        checked = r.state == AppState.BLOCKED,
                        onCheckedChange = { blockApp(ui, r) },
                        shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                        modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                    ) { Text(if (r.installed) "Paused" else "Deny") }
                    ToggleButton(
                        checked = r.state == AppState.ALLOWED,
                        onCheckedChange = { ui.act { ui.repo.setAppState(r.pkg, AppState.ALLOWED) } },
                        shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                        modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                    ) { Text("Allowed") }
                }
            }
        }

        if (permissions.isNotEmpty()) {
            item { SectionTitle("Permissions") }
            item {
                Text(
                    "Her choice leaves it to the usual Android prompt. Allow or Deny fixes the answer so she can't change it.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp),
                )
            }
            items(permissions, key = { "perm" + it.first }) { (code, granted) ->
                val state = fixed[code]
                Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
                    Text(permissionName(code), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        when (state) {
                            PermState.GRANT -> "Always allowed by you"
                            PermState.DENY -> "Always denied by you"
                            else -> if (granted) "She decides · the app has it right now" else "She decides · the app doesn't have it right now"
                        },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                        val options = listOf(null to "Her choice", PermState.GRANT to "Allow", PermState.DENY to "Deny")
                        options.forEachIndexed { i, (value, label) ->
                            ToggleButton(
                                checked = state == value,
                                onCheckedChange = { ui.act { ui.repo.setAppPermission(r.pkg, code, value) } },
                                shapes = when (i) {
                                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                                },
                                modifier = Modifier.weight(1f).semantics { role = Role.RadioButton },
                            ) { Text(label, maxLines = 1) }
                        }
                    }
                }
            }
        }

        if (onPhone && !r.essential) {
            item { SectionTitle("Settings for this app") }
            if (!r.system) item {
                val on = r.pkg in ui.policy.uninstallBlocked
                ListItem(
                    headlineContent = { Text("Protect from uninstalling") },
                    supportingContent = { Text("She can't uninstall this app, even if uninstalling apps is allowed in general.") },
                    trailingContent = { Switch(on, { v -> ui.act { ui.repo.setAppFlag("uninstallBlocked", r.pkg, v) } }) },
                )
            }
            item {
                val on = r.pkg in ui.policy.noMobileData
                ListItem(
                    headlineContent = { Text("Wi‑Fi only") },
                    supportingContent = { Text("This app can't use mobile data, only Wi‑Fi.") },
                    trailingContent = { Switch(on, { v -> ui.act { ui.repo.setAppFlag("noMobileData", r.pkg, v) } }) },
                )
            }
        }

        if (r.removed && ui.device.capabilities.keepRemoved) {
            item { SectionTitle("Settings for this app") }
            item {
                ListItem(
                    headlineContent = { Text("Keep it removed") },
                    supportingContent = { Text("If a system update or an app store puts this app back, Bouncer removes it and its data again. Restoring or allowing the app ends this.") },
                    // The phone turns this on by itself for every app that's removed.
                    trailingContent = { Switch(ui.policy.keepRemoved[r.pkg] ?: true, { v -> ui.act { ui.repo.setKeepRemoved(r.pkg, v) } }) },
                )
            }
        }

        if (onPhone && !r.essential) blockedScreens(ui, r) { choosingScreen = true }

        if (!r.essential) {
            item { SectionTitle("Actions") }
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (r.removed) {
                        Button(onClick = { ui.command(CommandType.RESTORE_APP, r.pkg, doing = "Restoring ${r.label}", done = "Restored ${r.label}"); onBack() }, Modifier.fillMaxWidth()) { Text("Restore to the phone") }
                    }
                    val hint = @Composable { text: String -> Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    if (onPhone && r.state != AppState.BLOCKED && !disabled) {
                        FilledTonalButton(onClick = { blockApp(ui, r) }, Modifier.fillMaxWidth()) { Text("Pause") }
                        hint("Greys out the icon and stops her opening it. The app and its data stay, and it can still update. Same as Paused above.")
                    }
                    if (onPhone && r.state == AppState.BLOCKED) {
                        FilledTonalButton(onClick = { ui.act { ui.repo.setAppState(r.pkg, AppState.ALLOWED) } }, Modifier.fillMaxWidth()) { Text("Unpause") }
                    }
                    if (onPhone && !disabled) {
                        // setAppStates (not setAppState): this is a parent's choice, not an answer to a request of hers.
                        FilledTonalButton(onClick = { ui.act("Hiding ${r.label}…") { ui.repo.setAppStates(mapOf(r.pkg to AppState.DISABLED)) } }, Modifier.fillMaxWidth()) { Text("Hide") }
                        hint("Makes the app vanish from the phone and stops it running completely, but keeps it installed with its data. This is the nearest thing a device manager has to Android's own Disable button.")
                    }
                    if (disabled && !r.removed) {
                        FilledTonalButton(onClick = { ui.act("Unhiding ${r.label}…") { ui.repo.setAppStates(mapOf(r.pkg to AppState.ALLOWED)) } }, Modifier.fillMaxWidth()) {
                            Text(if (r.installed) "Unhide" else "Clear the hidden mark")
                        }
                    }
                    if (onPhone && !r.system) {
                        OutlinedButton(
                            onClick = { ui.command(CommandType.UNINSTALL_APP, r.pkg, doing = "Uninstalling ${r.label}", done = "Uninstalled ${r.label}"); onBack() },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) { Text("Uninstall") }
                        hint("Removes the app and its data from the phone right away, without asking her.")
                    }
                    if (onPhone && r.system) {
                        OutlinedButton(
                            onClick = { ui.command(CommandType.UNINSTALL_APP, r.pkg, doing = "Removing ${r.label}", done = "Removed ${r.label}"); onBack() },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        ) { Text("Remove for this user") }
                        hint("What debloat tools do: a built-in app can't be truly uninstalled, so this removes it and its data for the phone's user while the factory copy stays in the system. If the app had updates, Android may only remove those the first time. Android may refuse for some apps. If a system update brings it back, Bouncer removes it again. Restore it from this page later.")
                    }
                    if (onPhone && r.system) hint("Android's own Disable button isn't something a device manager can press remotely. To use it by hand, allow “Disable, force stop, clear data” under Settings → Apps, then use the phone's Settings app.")
                    if (!r.installed && !r.removed && !disabled) {
                        OutlinedButton(onClick = { ui.act("Removed from the list") { ui.repo.forgetApp(r.pkg) }; onBack() }, Modifier.fillMaxWidth()) { Text("Remove from this list") }
                        Text("Forgets this request and any allow or block choice for it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        item { Spacer(Modifier.size(32.dp)) }
    }
}

/** Blocking an app that's on the phone pauses it. Denying one that isn't just forgets the request. */
internal fun blockApp(ui: DeviceUi, r: Item) {
    if (r.installed || r.removed) ui.act { ui.repo.setAppState(r.pkg, AppState.BLOCKED) }
    else ui.act("Denied and removed from the list") { ui.repo.forgetApp(r.pkg) }
}
