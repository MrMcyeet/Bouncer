package io.github.mrmcyeet.bouncer.agent

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircle
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.mrmcyeet.bouncer.core.AppState
import io.github.mrmcyeet.bouncer.core.BouncerFirebase
import io.github.mrmcyeet.bouncer.core.Codes
import io.github.mrmcyeet.bouncer.core.DeviceRepository
import io.github.mrmcyeet.bouncer.ui.AppIcon
import io.github.mrmcyeet.bouncer.ui.BouncerTheme
import io.github.mrmcyeet.bouncer.ui.CenteredLoading
import io.github.mrmcyeet.bouncer.ui.EmptyState
import io.github.mrmcyeet.bouncer.ui.QrCode
import io.github.mrmcyeet.bouncer.ui.SectionTitle
import io.github.mrmcyeet.bouncer.ui.ShapeBadge
import io.github.mrmcyeet.bouncer.ui.relativeTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * What she sees on her own phone: Bouncer's status, her app requests and a way to ask for an app.
 * There are no parent controls here. Everything is managed from a parent's phone in Bouncer Manager.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Agent.isOwner) AgentService.start(this)
        setContent {
            BouncerTheme {
                Surface(Modifier.fillMaxSize()) { Root() }
            }
        }
    }

    @Composable
    private fun Root() {
        val id by Agent.deviceId.collectAsState()
        val policy by Agent.policy.collectAsState()
        val device by Agent.device.collectAsState()
        val error by Agent.error.collectAsState()
        var crash by remember { mutableStateOf(io.github.mrmcyeet.bouncer.core.CrashLog.read()) }
        when {
            crash != null -> CrashScreen(crash!!) { io.github.mrmcyeet.bouncer.core.CrashLog.clear(); crash = null }
            !BouncerFirebase.configured -> Message(Icons.Rounded.Warning, "Not configured", "This copy of Bouncer was built without Firebase settings.")
            !Agent.isOwner -> Message(Icons.Rounded.Warning, "Bouncer isn't in charge yet", "Bouncer only works when it's set up as the device owner. Factory reset the phone and scan the setup QR code from Bouncer Manager.")
            id == null || policy == null -> if (error != null) Message(Icons.Rounded.CloudOff, "Can't reach Bouncer's server", (if (error!!.contains("PERMISSION_DENIED")) "The server refused this phone. Bouncer keeps trying." else "Connect to the internet. Bouncer keeps trying.") + "\n\n$error") else CenteredLoading()
            // Set up without a parent's code: the only thing to do here is link a parent's phone.
            device != null && device!!.managerUids.isEmpty() -> LinkParent(remember(id) { DeviceRepository(id!!, { id!! }) })
            else -> ChildHome()
        }
    }
}

@Composable
private fun Message(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, body: String) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        ShapeBadge(icon, 96.dp)
        Spacer(Modifier.size(24.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.size(8.dp))
        Text(body, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Shown after Bouncer closed unexpectedly, so the cause can be read off the screen. */
@Composable
private fun CrashScreen(text: String, onContinue: () -> Unit) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Bouncer hit a problem", style = MaterialTheme.typography.headlineSmall)
        Text("Send a photo of this screen to whoever set Bouncer up, then tap Continue.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        Button(onClick = onContinue) { Text("Continue") }
        Text(text, Modifier.weight(1f).verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
    }
}

/** What she sees: her requests, a way to ask for an app, and the parent button. */
@Composable
private fun ChildHome() {
    val repo = remember { Agent.repo() } ?: return
    val requests by remember(repo) { repo.requests() }.collectAsState(initial = emptyList())
    var asking by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding()) {
        item {
            Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                ShapeBadge(Icons.Rounded.Shield, 112.dp)
                Spacer(Modifier.size(16.dp))
                Text("Bouncer", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                Text("Your parents manage this phone from their own phones.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.size(24.dp))
                Button(onClick = { asking = true }, Modifier.fillMaxWidth()) {
                    Icon(Icons.Rounded.AddCircle, null); Spacer(Modifier.size(8.dp)); Text("Ask for an app")
                }
                Spacer(Modifier.size(8.dp))
                Text(
                    "Tip: in the Play Store, open an app, tap ⋮ → Share → Ask a parent. Apps you install wait here until a parent says yes.",
                    style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        item { SectionTitle("Your requests") }
        if (requests.isEmpty()) item { EmptyState(Icons.Rounded.AddCircle, "Nothing yet", "Apps you ask for show up here.") }
        items(requests, key = { it.packageName }) { r ->
            ListItem(
                leadingContent = { AppIcon(repo, r.packageName) },
                headlineContent = { Text(r.label.ifBlank { r.packageName }) },
                supportingContent = { Text(relativeTime(r.createdAt)) },
                trailingContent = {
                    AssistChip(onClick = {}, label = {
                        Text(when (r.status) { AppState.ALLOWED -> "Approved"; AppState.BLOCKED -> "Not allowed"; else -> "Waiting" })
                    })
                },
            )
        }
    }
    if (asking) AskDialog(repo, initialLink = "", initialName = "", onDismiss = { asking = false })
}

/** Shown to a parent when no parent phone is linked yet. */
@Composable
private fun LinkParent(repo: DeviceRepository) {
    var code by remember { mutableStateOf<String?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { runCatching { repo.createInvite("") }.onSuccess { code = it }.onFailure { err = it.message } }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Link your phone", style = MaterialTheme.typography.headlineSmall)
        Text("In Bouncer Manager, tap Add phone and scan this code. It works for 30 minutes.", textAlign = TextAlign.Center)
        val c = code
        when {
            err != null -> Text(err!!, color = MaterialTheme.colorScheme.error)
            c == null -> CenteredLoading(Modifier.size(200.dp))
            else -> {
                ElevatedCard { QrCode("bouncer-invite:$c", Modifier.size(280.dp)) }
                Text(Codes.pretty(c), style = MaterialTheme.typography.headlineMedium, fontFamily = FontFamily.Monospace)
            }
        }
    }
}
