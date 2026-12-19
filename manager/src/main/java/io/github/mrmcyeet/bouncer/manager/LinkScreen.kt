package io.github.mrmcyeet.bouncer.manager

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import io.github.mrmcyeet.bouncer.core.BouncerFirebase
import io.github.mrmcyeet.bouncer.core.DeviceRepository
import io.github.mrmcyeet.bouncer.ui.Me
import kotlinx.coroutines.launch

/** Join a phone that's already managed, using a code from that phone or from another parent. */
@Composable
fun LinkScreen(me: Me, onBack: () -> Unit, onLinked: (String) -> Unit) {
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    fun join(c: String) {
        busy = true; err = null
        scope.launch {
            try { onLinked(DeviceRepository.joinWithCode(BouncerFirebase.db, c, me.uid, me.email)) }
            catch (e: Exception) { err = e.message ?: "Couldn't link" }
            busy = false
        }
    }
    Scaffold(topBar = {
        TopAppBar(title = { Text("Link a phone") }, navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") } })
    }) { pad ->
        Column(Modifier.padding(pad).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Open Bouncer on her phone → Parent controls → More → Add another parent. Or ask another parent to do it from their Bouncer Manager.", style = MaterialTheme.typography.bodyLarge)
            FilledTonalButton(onClick = {
                val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
                GmsBarcodeScanning.getClient(ctx, options).startScan()
                    .addOnSuccessListener { b ->
                        val raw = b.rawValue.orEmpty()
                        if (raw.startsWith("bouncer-invite:")) join(raw.removePrefix("bouncer-invite:")) else err = "That isn't a Bouncer code."
                    }
                    .addOnFailureListener { err = it.message }
            }, Modifier.fillMaxWidth()) { Icon(Icons.Rounded.QrCodeScanner, null); Text("  Scan code") }
            OutlinedTextField(code, { code = it }, Modifier.fillMaxWidth(), label = { Text("Or type the code") }, singleLine = true)
            err?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (busy) LoadingIndicator() else Button(onClick = { join(code) }, enabled = code.length >= 10, modifier = Modifier.fillMaxWidth()) { Text("Link") }
        }
    }
}
