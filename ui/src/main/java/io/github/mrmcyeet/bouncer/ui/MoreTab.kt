package io.github.mrmcyeet.bouncer.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Badge
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.GroupAdd
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.mrmcyeet.bouncer.core.Codes
import io.github.mrmcyeet.bouncer.core.CommandType
import io.github.mrmcyeet.bouncer.core.Controls
import kotlinx.coroutines.launch

const val DEFAULT_AGENT_URL = "https://raw.githubusercontent.com/MrMcyeet/Bouncer/dist/bouncer-agent.apk"

@Composable
private fun Group(content: @Composable () -> Unit) {
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) { content() }
}

private val clear @Composable get() = ListItemDefaults.colors(containerColor = Color.Transparent)

@Composable
fun MoreTab(ui: DeviceUi, modifier: Modifier) {
    var dialog by remember { mutableStateOf<String?>(null) }
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        SectionTitle("This phone")
        Group {
            ListItem(
                headlineContent = { Text("Name") }, supportingContent = { Text(ui.device.name.ifBlank { ui.device.model }) },
                leadingContent = { Icon(Icons.Rounded.Badge, null) },
                trailingContent = { IconButton(onClick = { dialog = "rename" }) { Icon(Icons.Rounded.Edit, "Rename") } }, colors = clear,
            )
            // Her phone's own sign-in can't reach other phones, so this is only in Bouncer Manager.
            if (!ui.local) ListItem(
                headlineContent = { Text("Copy setup to another phone") },
                supportingContent = { Text("Copies every setting, app rule and permission to another phone you manage. Only the name stays.") },
                leadingContent = { Icon(Icons.Rounded.ContentCopy, null) },
                modifier = Modifier.clickableItem { dialog = "copy" }, colors = clear,
            )
        }

        SectionTitle("Parent controls on her phone")
        Group {
            ListItem(
                headlineContent = { Text(if (ui.policy.pinHash.isEmpty()) "Set a parent PIN" else "Change parent PIN") },
                supportingContent = { Text("Needed to open Bouncer's controls on her phone. Use 6 or more digits.") },
                leadingContent = { Icon(Icons.Rounded.Password, null) },
                modifier = Modifier.clickableItem { dialog = "pin" }, colors = clear,
            )
            ListItem(
                headlineContent = { Text("Also allow fingerprint") },
                supportingContent = { Text("Only turn this on if no one else's fingerprint is saved on her phone. Android can't tell whose finger it is.") },
                leadingContent = { Icon(Icons.Rounded.Fingerprint, null) },
                trailingContent = { Switch(ui.policy.biometricUnlock, { v -> ui.act { ui.repo.setBiometricUnlock(v) } }) }, colors = clear,
            )
        }

        SectionTitle("If the phone is wiped")
        Group {
            val mine = ui.me.googleId
            val others = ui.policy.resetAccounts.count { it != mine }
            ListItem(
                headlineContent = { Text("Only my Google account can set it up again") },
                supportingContent = {
                    Text(
                        (if (mine.isEmpty()) "Sign in to Bouncer Manager with Google to use this. " else "") +
                            "A wipe from the phone's recovery menu removes Bouncer, and no setting can prevent it. With this on, the wiped phone can't be set up until you sign in on it with your Google account, so wiping it gets her nowhere." +
                            (if (others > 0) " $others other parent account(s) can also unlock it." else "") +
                            (ui.device.status.failures[Controls.FAIL_RESET]?.let { "\n$it" } ?: ""),
                    )
                },
                leadingContent = { Icon(Icons.Rounded.RestartAlt, null) },
                trailingContent = {
                    Switch(mine.isNotEmpty() && mine in ui.policy.resetAccounts, { v -> ui.act { ui.repo.setResetAccount(mine, v) } }, enabled = mine.isNotEmpty())
                },
                colors = clear,
            )
        }

        SectionTitle("Apps")
        Group {
            ListItem(
                headlineContent = { Text("Uninstall denied apps") },
                supportingContent = { Text("When you deny an app she installed, remove it from the phone instead of just pausing it.") },
                leadingContent = { Icon(Icons.Rounded.DeleteSweep, null) },
                trailingContent = { Switch(ui.policy.uninstallDenied, { v -> ui.act { ui.repo.setUninstallDenied(v) } }) }, colors = clear,
            )
        }

        SectionTitle("Parents")
        Group {
            ui.device.managerUids.forEach { uid ->
                val email = ui.device.managerEmails[uid] ?: uid
                ListItem(
                    headlineContent = { Text(email + if (uid == ui.me.uid) " (you)" else "") },
                    leadingContent = { Icon(Icons.Rounded.Person, null) },
                    trailingContent = {
                        if (ui.device.managerUids.size > 1) {
                            IconButton(onClick = { ui.act("Removed $email") { ui.repo.removeManager(uid) } }) { Icon(Icons.Rounded.Delete, "Remove") }
                        }
                    },
                    colors = clear,
                )
            }
            ListItem(
                headlineContent = { Text("Add another parent or phone") },
                supportingContent = { Text("Shows a code to enter or scan in the Bouncer Manager app.") },
                leadingContent = { Icon(Icons.Rounded.GroupAdd, null) },
                modifier = Modifier.clickableItem { dialog = "invite" }, colors = clear,
            )
        }

        SectionTitle("Phone actions")
        Group {
            ListItem(
                headlineContent = { Text("Add a Wi‑Fi network") },
                supportingContent = { Text("Saves a network on the phone without her seeing the password. Works even when Wi‑Fi settings are locked.") },
                leadingContent = { Icon(Icons.Rounded.Wifi, null) },
                modifier = Modifier.clickableItem { dialog = "wifi" }, colors = clear,
            )
            ListItem(
                headlineContent = { Text("Restart phone") }, leadingContent = { Icon(Icons.Rounded.RestartAlt, null) },
                modifier = Modifier.clickableItem { dialog = "reboot" }, colors = clear,
            )
            ListItem(
                headlineContent = { Text("Update Bouncer on her phone") },
                supportingContent = { Text("Downloads and installs the newest release.") },
                leadingContent = { Icon(Icons.Rounded.SystemUpdate, null) },
                modifier = Modifier.clickableItem { dialog = "update" }, colors = clear,
            )
            ListItem(
                headlineContent = { Text("Stop managing this phone", color = MaterialTheme.colorScheme.error) },
                supportingContent = { Text("Removes every restriction and Bouncer's control. Undoing it needs a factory reset.") },
                leadingContent = { Icon(Icons.Rounded.LinkOff, null, tint = MaterialTheme.colorScheme.error) },
                modifier = Modifier.clickableItem { dialog = "remove" }, colors = clear,
            )
        }
        RecentCommands(ui)
        Spacer(Modifier.size(32.dp))
    }

    when (dialog) {
        "rename" -> TextDialog("Rename phone", "Name", ui.device.name, onDismiss = { dialog = null }) { ui.act("Renamed") { ui.repo.rename(it) } }
        "copy" -> CopySetupDialog(ui, onDismiss = { dialog = null })
        "pin" -> PinDialog(onDismiss = { dialog = null }) { ui.act("PIN updated") { ui.repo.setPin(it) } }
        "invite" -> InviteDialog(ui, onDismiss = { dialog = null })
        "wifi" -> WifiDialog(ui, onDismiss = { dialog = null })
        "reboot" -> ConfirmDialog("Restart her phone?", "It will restart right away.", "Restart", onDismiss = { dialog = null }) {
            ui.command(CommandType.REBOOT, doing = "Asking the phone to restart", done = "The phone is restarting")
        }
        "update" -> TextDialog("Update Bouncer", "Download link (APK)", DEFAULT_AGENT_URL, onDismiss = { dialog = null }) {
            ui.command(CommandType.UPDATE_AGENT, it, doing = "Downloading the update on the phone", done = "Update is installing")
        }
        "remove" -> RemoveDialog(ui, onDismiss = { dialog = null })
    }
}

private fun Modifier.clickableItem(onClick: () -> Unit) = this.clickable(onClick = onClick)

@Composable
private fun RecentCommands(ui: DeviceUi) {
    val cmds by remember(ui.repo) { ui.repo.commands() }.collectAsState(initial = emptyList())
    if (cmds.isEmpty()) return
    SectionTitle("Recent actions")
    Group {
        cmds.take(8).forEach { (_, c) ->
            ListItem(
                headlineContent = { Text(c.type.replace('_', ' ').replaceFirstChar { it.uppercase() }) },
                supportingContent = { Text("${relativeTime(c.createdAt)} · ${c.state}" + if (c.result.isNotBlank()) " · ${c.result}" else "") },
                colors = clear,
            )
        }
    }
}

@Composable
fun TextDialog(title: String, label: String, initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(text, { text = it }, label = { Text(label) }, singleLine = true) },
        confirmButton = { Button(onClick = { onSave(text); onDismiss() }, enabled = text.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
fun ConfirmDialog(title: String, body: String, confirm: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss, title = { Text(title) }, text = { Text(body) },
        confirmButton = { Button(onClick = { onConfirm(); onDismiss() }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun PinDialog(onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    val ok = a.length >= 4 && a == b
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Parent PIN") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val opts = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
                OutlinedTextField(a, { a = it.filter(Char::isDigit) }, label = { Text("New PIN") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = opts)
                OutlinedTextField(b, { b = it.filter(Char::isDigit) }, label = { Text("Repeat PIN") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = opts)
                if (a.isNotEmpty() && a.length < 6) Text("Tip: 6+ digits is much harder to guess.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { Button(onClick = { onSave(a); onDismiss() }, enabled = ok) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun WifiDialog(ui: DeviceUi, onDismiss: () -> Unit) {
    var ssid by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var hidden by remember { mutableStateOf(false) }
    val ok = ssid.isNotBlank() && (password.isEmpty() || password.length in 8..63)
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Wifi, null) },
        title = { Text("Add a Wi‑Fi network") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(ssid, { ssid = it }, label = { Text("Network name") }, singleLine = true)
                OutlinedTextField(
                    password, { password = it }, label = { Text("Password") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    isError = password.isNotEmpty() && password.length < 8,
                    supportingText = { Text("Leave empty for an open network") },
                )
                androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("Hidden network", Modifier.weight(1f))
                    Switch(hidden, { hidden = it })
                }
                Text("The phone joins it the next time it's in range. The password is erased from Bouncer once the phone has saved it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            Button(enabled = ok, onClick = { ui.command("", doing = "Adding the Wi‑Fi network", done = "Wi‑Fi network saved") { ui.repo.addWifi(ssid.trim(), password, hidden) }; onDismiss() }) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun InviteDialog(ui: DeviceUi, onDismiss: () -> Unit) {
    var code by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    androidx.compose.runtime.LaunchedEffect(Unit) {
        scope.launch {
            try { code = ui.repo.createInvite(ui.me.email) } catch (e: Exception) { error = e.message }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add a parent") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("In Bouncer Manager on the other phone, tap Add phone and scan this, or type the code. It works for 30 minutes.")
                val c = code
                when {
                    error != null -> Text(error!!, color = MaterialTheme.colorScheme.error)
                    c == null -> CenteredLoading(Modifier.size(120.dp))
                    else -> {
                        QrCode("bouncer-invite:$c", Modifier.fillMaxWidth())
                        Text(Codes.pretty(c), style = MaterialTheme.typography.headlineSmall, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
    )
}

@Composable
private fun RemoveDialog(ui: DeviceUi, onDismiss: () -> Unit) {
    var typed by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Stop managing this phone?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Every restriction is removed and Bouncer gives up control. To manage it again, the phone has to be factory reset. Type REMOVE to confirm.")
                OutlinedTextField(typed, { typed = it }, singleLine = true)
            }
        },
        confirmButton = {
            Button(onClick = { ui.command(CommandType.REMOVE_MANAGEMENT, doing = "Asking the phone to leave management", done = "The phone has left management"); onDismiss() }, enabled = typed.trim() == "REMOVE") { Text("Remove") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
