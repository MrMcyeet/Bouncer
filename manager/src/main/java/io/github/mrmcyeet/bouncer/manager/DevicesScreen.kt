package io.github.mrmcyeet.bouncer.manager

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.ToggleFloatingActionButtonDefaults.animateIcon
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.mrmcyeet.bouncer.core.BouncerFirebase
import io.github.mrmcyeet.bouncer.core.DeviceDoc
import io.github.mrmcyeet.bouncer.core.DeviceRepository
import io.github.mrmcyeet.bouncer.ui.EmptyState
import io.github.mrmcyeet.bouncer.ui.Me
import io.github.mrmcyeet.bouncer.ui.ShapeBadge
import io.github.mrmcyeet.bouncer.ui.relativeTime

@Composable
fun DevicesScreen(me: Me, onOpen: (String) -> Unit, onSetup: () -> Unit, onLink: () -> Unit) {
    val devices by remember(me.uid) { DeviceRepository.devicesFor(BouncerFirebase.db, me.uid) }.collectAsState(initial = null)
    DevicesContent(me, devices, onOpen, onSetup, onLink)
}

@Composable
fun DevicesContent(me: Me, devices: List<DeviceDoc>?, onOpen: (String) -> Unit, onSetup: () -> Unit, onLink: () -> Unit, onSignOut: () -> Unit = { BouncerFirebase.auth.signOut() }) {
    var fabOpen by rememberSaveable { mutableStateOf(false) }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text("Phones") },
                subtitle = { Text(me.email) },
                actions = { IconButton(onClick = onSignOut) { Icon(Icons.AutoMirrored.Rounded.Logout, "Sign out") } },
                scrollBehavior = scroll,
            )
        },
        floatingActionButton = {
            FloatingActionButtonMenu(
                expanded = fabOpen,
                button = {
                    ToggleFloatingActionButton(checked = fabOpen, onCheckedChange = { fabOpen = it }) {
                        val icon = if (checkedProgress > 0.5f) Icons.Rounded.Close else Icons.Rounded.Add
                        Icon(icon, "Add phone", Modifier.animateIcon({ checkedProgress }))
                    }
                },
            ) {
                FloatingActionButtonMenuItem(
                    onClick = { fabOpen = false; onSetup() },
                    icon = { Icon(Icons.Rounded.QrCode2, null) },
                    text = { Text("Set up a new phone") },
                )
                FloatingActionButtonMenuItem(
                    onClick = { fabOpen = false; onLink() },
                    icon = { Icon(Icons.Rounded.Link, null) },
                    text = { Text("Link a managed phone") },
                )
            }
        },
    ) { pad ->
        val list = devices
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = pad.calculateTopPadding() + 8.dp, bottom = 120.dp)) {
            if (list != null && list.isEmpty()) item {
                EmptyState(Icons.Rounded.PhoneAndroid, "No phones yet", "Tap + to set up a new phone with a QR code, or link one another parent already manages.")
            }
            items(list.orEmpty(), key = { it.id }) { d -> DeviceCard(d) { onOpen(d.id) } }
        }
    }
}

@Composable
private fun DeviceCard(d: DeviceDoc, onClick: () -> Unit) {
    val stale = (d.status.lastSeen?.toDate()?.time ?: 0) < System.currentTimeMillis() - 2 * 60 * 60_000L
    Card(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
    ) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            ShapeBadge(Icons.Rounded.Smartphone, 56.dp)
            Column(Modifier.padding(start = 16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(d.name.ifBlank { d.model }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                Text("${d.manufacturer.replaceFirstChar { it.uppercase() }} ${d.model}", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "Checked in ${relativeTime(d.status.lastSeen)}" + if (d.status.failures.isNotEmpty()) " · ${d.status.failures.size} issue(s)" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (stale) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
