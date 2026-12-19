package io.github.mrmcyeet.bouncer.manager

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.mrmcyeet.bouncer.core.BouncerFirebase
import io.github.mrmcyeet.bouncer.core.DeviceRepository
import io.github.mrmcyeet.bouncer.ui.Me
import io.github.mrmcyeet.bouncer.ui.QrCode
import kotlinx.coroutines.launch
import org.json.JSONObject

/** Builds the QR code a factory-reset phone scans during setup to install Bouncer as device owner. */
fun provisioningJson(enrollCode: String, ssid: String, wifiPassword: String): String {
    val o = JSONObject()
    o.put("android.app.extra.PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME", "io.github.mrmcyeet.bouncer.agent/io.github.mrmcyeet.bouncer.agent.AdminReceiver")
    o.put("android.app.extra.PROVISIONING_DEVICE_ADMIN_SIGNATURE_CHECKSUM", BuildConfig.AGENT_CHECKSUM)
    o.put("android.app.extra.PROVISIONING_DEVICE_ADMIN_PACKAGE_DOWNLOAD_LOCATION", BuildConfig.AGENT_DOWNLOAD_URL)
    o.put("android.app.extra.PROVISIONING_LEAVE_ALL_SYSTEM_APPS_ENABLED", true)
    if (ssid.isNotBlank()) {
        o.put("android.app.extra.PROVISIONING_WIFI_SSID", ssid)
        if (wifiPassword.isNotBlank()) {
            o.put("android.app.extra.PROVISIONING_WIFI_PASSWORD", wifiPassword)
            o.put("android.app.extra.PROVISIONING_WIFI_SECURITY_TYPE", "WPA")
        } else {
            o.put("android.app.extra.PROVISIONING_WIFI_SECURITY_TYPE", "NONE")
        }
    }
    o.put("android.app.extra.PROVISIONING_ADMIN_EXTRAS_BUNDLE", JSONObject().put("bouncer.enrollCode", enrollCode))
    return o.toString()
}

@Composable
fun SetupScreen(me: Me, onBack: () -> Unit) {
    var ssid by remember { mutableStateOf("") }
    var pw by remember { mutableStateOf("") }
    var code by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Scaffold(topBar = {
        TopAppBar(title = { Text("Set up a new phone") }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } })
    }) { pad ->
        Column(Modifier.padding(pad).verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val c = code
            if (c == null) {
                Text("The phone will be erased. Bouncer is installed during setup and can't be removed without your permission.", style = MaterialTheme.typography.bodyLarge)
                Text("Optional: add the Wi‑Fi network so the phone connects by itself during setup.", style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(ssid, { ssid = it }, Modifier.fillMaxWidth(), label = { Text("Wi‑Fi name") }, singleLine = true)
                OutlinedTextField(pw, { pw = it }, Modifier.fillMaxWidth(), label = { Text("Wi‑Fi password") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                err?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (busy) LoadingIndicator() else Button(onClick = {
                    busy = true
                    scope.launch {
                        try { code = DeviceRepository.createPairing(BouncerFirebase.db, "", me.uid, me.email, minutes = 24 * 60) }
                        catch (e: Exception) { err = e.message }
                        busy = false
                    }
                }, Modifier.fillMaxWidth()) { Text("Make setup QR code") }
            } else {
                Card { QrCode(provisioningJson(c, ssid, pw), Modifier.fillMaxWidth().padding(8.dp)) }
                Text("On her phone", style = MaterialTheme.typography.titleMedium)
                Text(
                    "1. Factory reset it (Settings → General management → Reset → Factory data reset).\n" +
                        "2. On the first Welcome screen, tap the same blank spot 6 times quickly. A QR scanner opens.\n" +
                        "3. Scan this code. Connect to Wi‑Fi if asked.\n" +
                        "4. Follow the prompts. Bouncer installs and becomes the phone's manager.\n" +
                        "5. When setup finishes, sign in to her Google account, then open Bouncer → Parent controls to choose a parent PIN.\n\n" +
                        "The phone shows up in your list within a minute. This code works for 24 hours.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                TextButton(onClick = onBack) { Text("Done") }
            }
        }
    }
}
