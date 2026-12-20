package io.github.mrmcyeet.bouncer.ui

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.mrmcyeet.bouncer.core.Command
import io.github.mrmcyeet.bouncer.core.CommandType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.withContext

/** One remote install, from this phone's side: sending the file (if any), then the command the phone works on. */
class InstallJob(val name: String) {
    /** 0..1 while a local file is being sent; null when not sending. */
    var upload by mutableStateOf<Float?>(null)
    var commandId by mutableStateOf<String?>(null)
    var error by mutableStateOf<String?>(null)
}

fun startLinkInstall(ui: DeviceUi, url: String): InstallJob {
    val job = InstallJob(url.substringAfterLast('/').substringBefore('?').ifBlank { "app" })
    ui.launch {
        try { job.commandId = ui.repo.sendCommand(CommandType.INSTALL_APK, url) }
        catch (e: Exception) { job.error = e.message ?: "Couldn't send the request" }
    }
    return job
}

fun startFileInstall(ui: DeviceUi, context: Context, uri: Uri): InstallJob {
    var name = "app file"
    var size = 0L
    runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { c ->
            if (c.moveToFirst()) { name = c.getString(0) ?: name; size = if (c.isNull(1)) 0 else c.getLong(1) }
        }
    }
    val job = InstallJob(name)
    job.upload = 0f
    ui.launch {
        try {
            val ref = withContext(Dispatchers.IO) {
                (context.contentResolver.openInputStream(uri) ?: error("Couldn't open that file")).use { input ->
                    ui.repo.uploadFile(input) { sent -> if (size > 0) job.upload = (sent.toFloat() / size).coerceIn(0f, 1f) }
                }
            }
            job.commandId = ui.repo.sendCommand(CommandType.INSTALL_APK, ref)
            job.upload = null
        } catch (e: Exception) {
            job.error = e.message ?: "Couldn't send the file"
        }
    }
    return job
}

/** What to show for a job right now. [progress] null = busy with no known percentage. */
data class InstallStep(val text: String, val progress: Float?, val done: Boolean = false, val failed: Boolean = false)

fun installStep(job: InstallJob, cmd: Command?): InstallStep {
    val upload = job.upload
    return when {
        job.error != null -> InstallStep(job.error!!, null, done = true, failed = true)
        job.commandId == null && upload != null -> InstallStep("Sending the file from this phone · ${(upload * 100).toInt()}%", upload)
        cmd == null || cmd.state == "new" -> InstallStep("Waiting for the phone to pick it up. It needs to be on and online.", null)
        cmd.state == "running" ->
            if (cmd.progress in 0..100) InstallStep("${cmd.result.ifBlank { "Downloading" }} on the phone · ${cmd.progress}%", cmd.progress / 100f)
            else InstallStep(cmd.result.ifBlank { "Working on the phone" }, null)
        cmd.state == "done" -> InstallStep(cmd.result.ifBlank { "Installed" }, 1f, done = true)
        else -> InstallStep(cmd.result.ifBlank { "The install failed" }, null, done = true, failed = true)
    }
}

/** Live progress for a remote install. Hiding it doesn't stop the install; [onClose] is told whether it had finished. */
@Composable
fun InstallProgressDialog(ui: DeviceUi, job: InstallJob, onClose: (finished: Boolean) -> Unit) {
    val id = job.commandId
    val cmd by remember(id) { if (id == null) flowOf(null) else ui.repo.command(id) }.collectAsState(initial = null)
    val step = installStep(job, cmd)
    InstallProgressContent(job.name, step) { onClose(step.done) }
}

@Composable
fun InstallProgressContent(name: String, step: InstallStep, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        icon = {
            when {
                step.failed -> Icon(Icons.Rounded.ErrorOutline, null, tint = MaterialTheme.colorScheme.error)
                step.done -> Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
                else -> Icon(Icons.Rounded.InstallMobile, null)
            }
        },
        title = { Text(if (step.failed) "Not installed" else if (step.done) "Installed" else "Installing") },
        text = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (!step.done) {
                    val p = step.progress
                    if (p != null) LinearWavyProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                    else LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                }
                Text(step.text, color = if (step.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                if (!step.done) Text("You can hide this. The install carries on and you'll get a message here when it finishes.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(if (step.done) "Close" else "Hide") } },
    )
}
