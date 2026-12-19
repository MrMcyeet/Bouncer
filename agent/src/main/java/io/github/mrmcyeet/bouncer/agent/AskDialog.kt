package io.github.mrmcyeet.bouncer.agent

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import io.github.mrmcyeet.bouncer.core.DeviceRepository
import kotlinx.coroutines.launch

@Composable
fun AskDialog(repo: DeviceRepository, initialLink: String, initialName: String, onDismiss: () -> Unit) {
    var link by remember { mutableStateOf(initialLink) }
    var name by remember {
        // Play shares look like: Check out "App name" https://play.google.com/...
        mutableStateOf(initialName.ifBlank { Regex("[\"“](.+?)[\"”]").find(initialLink)?.groupValues?.get(1).orEmpty() })
    }
    var note by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var sent by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val pkg = packageFromText(link)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (sent) "Sent!" else "Ask for an app") },
        text = {
            if (sent) Text("Your parents will see your request.") else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(link, { link = it }, label = { Text("Play Store link") }, singleLine = true,
                    isError = link.isNotBlank() && pkg == null,
                    supportingText = { if (link.isNotBlank() && pkg == null) Text("That doesn't look like a Play Store link") })
                OutlinedTextField(name, { name = it }, label = { Text("App name") }, singleLine = true)
                OutlinedTextField(note, { note = it }, label = { Text("Why do you want it? (optional)") })
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            if (sent) Button(onClick = onDismiss) { Text("Done") }
            else Button(enabled = pkg != null, onClick = {
                scope.launch {
                    // Don't wait for the server: Firestore queues the write if she's offline.
                    runCatching { repo.requestApp(pkg!!, name.ifBlank { pkg }, "ask", note) }.onFailure { error = it.message }
                }
                sent = true
            }) { Text("Send") }
        },
        dismissButton = { if (!sent) TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
