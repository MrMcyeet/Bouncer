package io.github.mrmcyeet.bouncer.agent

import android.content.Context
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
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
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import io.github.mrmcyeet.bouncer.core.AppState
import io.github.mrmcyeet.bouncer.core.BouncerFirebase
import io.github.mrmcyeet.bouncer.core.Codes
import io.github.mrmcyeet.bouncer.core.DeviceRepository
import io.github.mrmcyeet.bouncer.core.Hardening
import io.github.mrmcyeet.bouncer.core.Pin
import io.github.mrmcyeet.bouncer.core.PinLockout
import io.github.mrmcyeet.bouncer.core.Policy
import io.github.mrmcyeet.bouncer.ui.AppIcon
import io.github.mrmcyeet.bouncer.ui.BouncerTheme
import io.github.mrmcyeet.bouncer.ui.CenteredLoading
import io.github.mrmcyeet.bouncer.ui.DeviceScreen
import io.github.mrmcyeet.bouncer.ui.EmptyState
import io.github.mrmcyeet.bouncer.ui.Me
import io.github.mrmcyeet.bouncer.ui.QrCode
import io.github.mrmcyeet.bouncer.ui.SectionTitle
import io.github.mrmcyeet.bouncer.ui.ShapeBadge
import io.github.mrmcyeet.bouncer.ui.relativeTime
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {
    private var unlocked by mutableStateOf(false)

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

    // Parent controls lock again as soon as the app leaves the screen.
    override fun onStop() {
        super.onStop()
        unlocked = false
    }

    @Composable
    private fun Root() {
        val id by Agent.deviceId.collectAsState()
        val policy by Agent.policy.collectAsState()
        val device by Agent.device.collectAsState()
        val error by Agent.error.collectAsState()
        var gate by remember { mutableStateOf(false) }
        var showLink by remember { mutableStateOf(true) }
        var crash by remember { mutableStateOf(io.github.mrmcyeet.bouncer.core.CrashLog.read()) }
        when {
            crash != null -> CrashScreen(crash!!) { io.github.mrmcyeet.bouncer.core.CrashLog.clear(); crash = null }
            !BouncerFirebase.configured -> Message(Icons.Rounded.Warning, "Not configured", "This copy of Bouncer was built without Firebase settings.")
            !Agent.isOwner -> Message(Icons.Rounded.Warning, "Bouncer isn't in charge yet", "Bouncer only works when it's set up as the device owner. Factory reset the phone and scan the setup QR code from Bouncer Manager.")
            id == null || policy == null -> if (error != null) Message(Icons.Rounded.CloudOff, "Can't reach Bouncer's server", (if (error!!.contains("PERMISSION_DENIED")) "The server refused this phone. Bouncer keeps trying." else "Connect to the internet. Bouncer keeps trying.") + "\n\n$error") else CenteredLoading()
            unlocked -> {
                val repo = remember(id) { DeviceRepository(id!!, { id!! }) }
                if (device?.managerUids.isNullOrEmpty() && showLink) {
                    LinkParent(repo) { showLink = false }
                } else {
                    DeviceScreen(repo, Me(id!!, "This phone"), local = true, onBack = { unlocked = false; gate = false })
                }
            }
            // Once a parent's phone is linked, the first PIN has to come from that phone. Otherwise she could
            // choose it herself and open the controls.
            policy!!.pinHash.isEmpty() && gate && !Hardening.canSetFirstPinOnPhone(policy!!, device?.managerUids?.size ?: 1) ->
                Column(Modifier.fillMaxSize()) {
                    Column(Modifier.weight(1f)) { Message(Icons.Rounded.AdminPanelSettings, "Parent PIN needed", "A parent has to choose the PIN first: in Bouncer Manager, open this phone, then More → Set a parent PIN.") }
                    TextButton(onClick = { gate = false }, Modifier.fillMaxWidth().safeDrawingPadding().padding(16.dp)) { Text("Back") }
                }
            policy!!.pinHash.isEmpty() && gate -> SetFirstPin { pin -> Agent.repo()?.let { r -> lifecycleScopeLaunch { r.setPin(pin) } }; unlocked = true }
            gate -> PinGate(policy!!, onUnlock = { unlocked = true }, onCancel = { gate = false })
            else -> ChildHome(onParent = { gate = true })
        }
    }

    private fun lifecycleScopeLaunch(block: suspend () -> Unit) {
        lifecycleScope.launch { runCatching { block() } }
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
private fun ChildHome(onParent: () -> Unit) {
    val repo = remember { Agent.repo() } ?: return
    val requests by remember(repo) { repo.requests() }.collectAsState(initial = emptyList())
    var asking by remember { mutableStateOf(false) }
    LazyColumn(Modifier.fillMaxSize().safeDrawingPadding()) {
        item {
            Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                ShapeBadge(Icons.Rounded.Shield, 112.dp)
                Spacer(Modifier.size(16.dp))
                Text("Bouncer", style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                Text("Your parents help manage this phone.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
        item {
            TextButton(onClick = onParent, Modifier.fillMaxWidth().padding(16.dp)) {
                Icon(Icons.Rounded.AdminPanelSettings, null); Spacer(Modifier.size(8.dp)); Text("Parent controls")
            }
        }
    }
    if (asking) AskDialog(repo, initialLink = "", initialName = "", onDismiss = { asking = false })
}

/** First time a parent opens the controls: choose the PIN. */
@Composable
private fun SetFirstPin(onSet: (String) -> Unit) {
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.size(48.dp))
        ShapeBadge(Icons.Rounded.AdminPanelSettings, 96.dp)
        Text("Choose a parent PIN", style = MaterialTheme.typography.headlineSmall)
        Text("It protects Bouncer's controls on this phone. Don't use the phone's lock screen PIN.", textAlign = TextAlign.Center)
        val opts = KeyboardOptions(keyboardType = KeyboardType.NumberPassword)
        OutlinedTextField(a, { a = it.filter(Char::isDigit) }, label = { Text("PIN (6+ digits)") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = opts)
        OutlinedTextField(b, { b = it.filter(Char::isDigit) }, label = { Text("Repeat PIN") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = opts)
        Button(onClick = { onSet(a) }, enabled = a.length >= 6 && a == b) { Text("Save PIN") }
    }
}

@Composable
private fun MainActivity.PinGate(policy: Policy, onUnlock: () -> Unit, onCancel: () -> Unit) {
    val prefs = remember { getSharedPreferences("gate", Context.MODE_PRIVATE) }
    var pin by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf<String?>(null) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    // The wait is worked out from the number of wrong tries and when the last one was, so moving the clock
    // back or restarting the phone can't shorten it.
    var fails by remember { mutableStateOf(prefs.getInt("fails", 0)) }
    var failedAt by remember { mutableLongStateOf(prefs.getLong("failedAt", prefs.getLong("lockedUntil", 0))) }
    val remaining = PinLockout.remainingMs(fails, failedAt, now)
    androidx.compose.runtime.SideEffect { if (now < failedAt && fails > 0) { failedAt = now; prefs.edit().putLong("failedAt", now).apply() } }
    LaunchedEffect(fails, failedAt) { while (PinLockout.remainingMs(fails, failedAt, System.currentTimeMillis()) > 0) { delay(1000); now = System.currentTimeMillis() } ; now = System.currentTimeMillis() }
    val scope = rememberCoroutineScope()
    val bioOk = policy.biometricUnlock &&
        BiometricManager.from(this).canAuthenticate(BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS
    fun biometric() {
        val prompt = BiometricPrompt(this, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onUnlock()
        })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder().setTitle("Parent controls").setNegativeButtonText("Use PIN")
                .setAllowedAuthenticators(BIOMETRIC_STRONG).build(),
        )
    }
    LaunchedEffect(Unit) { if (bioOk) biometric() }
    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.size(48.dp))
        ShapeBadge(Icons.Rounded.AdminPanelSettings, 96.dp)
        Text("Parent controls", style = MaterialTheme.typography.headlineSmall)
        val waiting = remaining > 0
        OutlinedTextField(
            pin, { pin = it.filter(Char::isDigit) }, label = { Text("Parent PIN") }, singleLine = true, enabled = !waiting,
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        )
        if (waiting) Text("Too many tries. Wait ${remaining / 1000 + 1} seconds.", color = MaterialTheme.colorScheme.error)
        msg?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onCancel) { Text("Cancel") }
            if (bioOk) FilledTonalButton(onClick = { biometric() }) { Icon(Icons.Rounded.Fingerprint, null) }
            Button(enabled = pin.length >= 4 && !waiting, onClick = {
                scope.launch {
                    if (Pin.verify(pin, policy)) {
                        prefs.edit().putInt("fails", 0).apply(); onUnlock()
                    } else {
                        now = System.currentTimeMillis()
                        fails += 1; failedAt = now
                        prefs.edit().putInt("fails", fails).putLong("failedAt", now).commit()
                        pin = ""; msg = "Wrong PIN"
                    }
                }
            }) { Text("Unlock") }
        }
    }
}

/** Shown to a parent when no parent phone is linked yet. */
@Composable
private fun LinkParent(repo: DeviceRepository, onSkip: () -> Unit) {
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
        TextButton(onClick = onSkip) { Text("Skip for now") }
    }
}
