package io.github.mrmcyeet.bouncer.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.VpnLock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.mrmcyeet.bouncer.core.Controls

/** Well-known filtering DNS services that support Private DNS (DNS over TLS). */
private val dnsPresets = listOf(
    Triple("family.adguard-dns.com", "AdGuard Family", "Blocks ads, trackers and adult sites; forces safe search"),
    Triple("dns.adguard-dns.com", "AdGuard", "Blocks ads and trackers only"),
    Triple("family.cloudflare-dns.com", "Cloudflare for Families", "Blocks malware and adult sites"),
    Triple("family-filter-dns.cleanbrowsing.org", "CleanBrowsing Family", "Blocks adult sites, proxies and VPN sites; forces safe search"),
)

@Composable
fun WebFilterCard(ui: DeviceUi) {
    var dialog by remember { mutableStateOf<String?>(null) }
    val p = ui.policy
    val fails = ui.device.status.failures
    val on = MaterialTheme.colorScheme.onSecondaryContainer
    val clear = ListItemDefaults.colors(containerColor = Color.Transparent, headlineColor = on, supportingColor = on, leadingIconColor = on)
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        ListItem(
            headlineContent = { Text("Web filter") },
            supportingContent = { Text("Filter the whole phone's internet, in every app and browser.") },
            leadingContent = { ShapeBadge(Icons.Rounded.Public, 40.dp, MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.primary) },
            colors = clear,
        )
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        ListItem(
            modifier = Modifier.clickable { dialog = "dns" },
            headlineContent = { Text("Forced DNS") },
            supportingContent = {
                Column {
                    Text(if (p.dnsHost.isBlank()) "Off" else dnsPresets.firstOrNull { it.first == p.dnsHost }?.let { "${it.second} · ${it.first}" } ?: p.dnsHost)
                    fails[Controls.FAIL_DNS]?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
            },
            leadingContent = { Icon(Icons.Rounded.Dns, null) },
            colors = clear,
        )
        ListItem(
            modifier = Modifier.clickable { dialog = "vpn" },
            headlineContent = { Text("Always-on VPN") },
            supportingContent = {
                Column {
                    Text(
                        if (p.vpnPackage.isBlank()) "Off"
                        else (ui.inventory.apps[p.vpnPackage]?.label ?: p.vpnPackage) + if (p.vpnLockdown) " · no internet without it" else "",
                    )
                    fails[Controls.FAIL_VPN]?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
            },
            leadingContent = { Icon(Icons.Rounded.VpnLock, null) },
            colors = clear,
        )
    }
    when (dialog) {
        "dns" -> DnsDialog(ui) { dialog = null }
        "vpn" -> VpnDialog(ui) { dialog = null }
    }
}

@Composable
private fun Choice(selected: Boolean, title: String, subtitle: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, onClick = null)
        Column(Modifier.padding(start = 12.dp)) {
            Text(title)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private val hostPattern = Regex("^(?=.{4,253}$)([a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?\\.)+[a-z]{2,}$")

@Composable
private fun DnsDialog(ui: DeviceUi, onDismiss: () -> Unit) {
    val current = ui.policy.dnsHost
    val isPreset = dnsPresets.any { it.first == current }
    var choice by remember { mutableStateOf(if (current.isBlank()) "" else if (isPreset) current else "custom") }
    var custom by remember { mutableStateOf(if (isPreset) "" else current) }
    val host = if (choice == "custom") custom.trim().lowercase() else choice
    val ok = host.isBlank() && choice != "custom" || hostPattern.matches(host)
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Dns, null) },
        title = { Text("Forced DNS") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Every app and browser looks up sites through this service, and she can't change it. Sites it blocks simply won't load.", style = MaterialTheme.typography.bodyMedium)
                Choice(choice == "", "Off", "Use the network's normal DNS") { choice = "" }
                dnsPresets.forEach { (h, name, what) -> Choice(choice == h, name, what) { choice = h } }
                Choice(choice == "custom", "Custom", "Any Private DNS (DNS over TLS) host name") { choice = "custom" }
                if (choice == "custom") OutlinedTextField(
                    custom, { custom = it }, label = { Text("Host name") }, singleLine = true,
                    isError = custom.isNotBlank() && !ok, placeholder = { Text("dns.example.com") },
                )
            }
        },
        confirmButton = { Button(enabled = ok, onClick = { ui.act("DNS setting sent") { ui.repo.setDns(host) }; onDismiss() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun VpnDialog(ui: DeviceUi, onDismiss: () -> Unit) {
    val vpnApps = ui.inventory.apps.filter { it.value.vpn }.toList().sortedBy { it.second.label.lowercase() }
    var choice by remember { mutableStateOf(ui.policy.vpnPackage) }
    var lockdown by remember { mutableStateOf(ui.policy.vpnLockdown) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.VpnLock, null) },
        title = { Text("Always-on VPN") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Android keeps this app's VPN connected at all times, and she can't switch it off or pick another.", style = MaterialTheme.typography.bodyMedium)
                Choice(choice == "", "Off", null) { choice = "" }
                vpnApps.forEach { (pkg, app) -> Choice(choice == pkg, app.label.ifBlank { pkg }, pkg) { choice = pkg } }
                // Keep showing a chosen app even if it has since been removed from the phone.
                if (choice.isNotBlank() && vpnApps.none { it.first == choice }) Choice(true, choice, "Not installed on the phone") {}
                if (vpnApps.isEmpty()) Text(
                    "No VPN or filter apps are installed on the phone yet. Install one first (Apps → Install an app on this phone), open it once on her phone to set it up, then come back here.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (choice.isNotBlank()) {
                    Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Block internet without it")
                            Text("If the VPN stops, nothing connects except Bouncer, so there's no way around the filter.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(lockdown, { lockdown = it })
                    }
                    Text("The app is allowed automatically. If you also use Forced DNS, check that the VPN app works with it; filter apps such as AdGuard usually want Forced DNS off.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary)
                }
            }
        },
        confirmButton = { Button(onClick = { ui.act("VPN setting sent") { ui.repo.setVpn(choice, lockdown) }; onDismiss() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Chrome blocklist entries that cover Google's AI Mode pages. */
val aiModeAddresses = listOf("google.com/search?udm=50", "google.com/ai")

@Composable
fun ChromeCard(ui: DeviceUi) {
    var editing by remember { mutableStateOf(false) }
    val p = ui.policy
    val chrome = ui.inventory.apps["com.android.chrome"]?.takeIf { !it.removed }
    val on = MaterialTheme.colorScheme.onSecondaryContainer
    val clear = ListItemDefaults.colors(containerColor = Color.Transparent, headlineColor = on, supportingColor = on, leadingIconColor = on, trailingIconColor = on)
    Card(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        ListItem(
            headlineContent = { Text("Chrome") },
            supportingContent = {
                Column {
                    Text(
                        if (chrome == null) "Chrome isn't on the phone. These settings wait for it."
                        else if (chrome.versionName.isBlank()) "Settings Chrome takes from Bouncer." else "Settings Chrome takes from Bouncer. Chrome ${chrome.versionName}.",
                    )
                    ui.device.status.failures[Controls.FAIL_CHROME]?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
            },
            leadingContent = { ShapeBadge(Icons.Rounded.Language, 40.dp, MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.primary) },
            colors = clear,
        )
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        ListItem(
            modifier = Modifier.toggleable(p.chromeAiModeOff, role = Role.Switch) { v ->
                ui.act(if (v) "Hiding AI Mode button" else "Showing AI Mode button") { ui.repo.setChromeAiModeOff(v) }
            },
            headlineContent = { Text("Hide the AI Mode button") },
            supportingContent = { Text("Removes AI Mode from Chrome's address bar and new tab page. Needs Chrome 138 or newer.") },
            leadingContent = { Icon(Icons.Rounded.Search, null) },
            trailingContent = { Switch(p.chromeAiModeOff, onCheckedChange = null) },
            colors = clear,
        )
        ListItem(
            modifier = Modifier.toggleable(p.chromeGeminiOff, role = Role.Switch) { v ->
                ui.act(if (v) "Turning off Gemini in Chrome" else "Turning on Gemini in Chrome") { ui.repo.setChromeGeminiOff(v) }
            },
            headlineContent = { Text("Turn off Gemini in Chrome") },
            supportingContent = { Text("Removes \"Ask Gemini\" from Chrome's menu and stops Gemini acting on pages. Needs Chrome 149 or newer.") },
            leadingContent = { Icon(Icons.Rounded.AutoAwesome, null) },
            trailingContent = { Switch(p.chromeGeminiOff, onCheckedChange = null) },
            colors = clear,
        )
        ListItem(
            modifier = Modifier.clickable { editing = true },
            headlineContent = { Text("Blocked addresses") },
            supportingContent = {
                Text(
                    when (p.chromeBlockedUrls.size) {
                        0 -> "None"
                        else -> p.chromeBlockedUrls.joinToString(" · ")
                    },
                    maxLines = 3,
                )
            },
            leadingContent = { Icon(Icons.Rounded.Block, null) },
            colors = clear,
        )
    }
    if (editing) BlockedAddressesDialog(ui) { editing = false }
}

@Composable
private fun BlockedAddressesDialog(ui: DeviceUi, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(ui.policy.chromeBlockedUrls.joinToString("\n")) }
    val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Block, null) },
        title = { Text("Blocked addresses") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Chrome refuses to open these. One per line. \"google.com/ai\" blocks that page and everything under it, on google.com and its subdomains. Add \"?name=value\" to block only addresses carrying that part.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth(), label = { Text("Addresses") }, minLines = 3)
                if (aiModeAddresses.any { it !in lines }) TextButton(onClick = {
                    text = (lines + aiModeAddresses.filter { it !in lines }).joinToString("\n")
                }) { Text("Add Google AI Mode addresses") }
                Text(
                    "Only Chrome follows this list. Other browsers and the Google app don't.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.tertiary,
                )
            }
        },
        confirmButton = { Button(onClick = { ui.act("Blocked addresses sent") { ui.repo.setChromeBlockedUrls(lines) }; onDismiss() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
