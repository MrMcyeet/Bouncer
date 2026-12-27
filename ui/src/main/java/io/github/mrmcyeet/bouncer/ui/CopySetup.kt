package io.github.mrmcyeet.bouncer.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.toObject
import io.github.mrmcyeet.bouncer.core.CommandType
import io.github.mrmcyeet.bouncer.core.CopyApp
import io.github.mrmcyeet.bouncer.core.CopyPlan
import io.github.mrmcyeet.bouncer.core.DeviceDoc
import io.github.mrmcyeet.bouncer.core.DeviceRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

val DeviceDoc.title: String get() = name.ifBlank { model }.ifBlank { "Unnamed phone" }

/** How a copy is going, or how it ended. */
data class CopyProgress(val text: String, val done: Boolean = false, val failed: Boolean = false, val notes: List<String> = emptyList())

/** Pick a phone, "are you sure", "are you really sure", then progress and the real result. */
private sealed interface CopyStep {
    data object Pick : CopyStep
    data class Sure(val phone: DeviceDoc, val plan: CopyPlan? = null, val error: String? = null) : CopyStep
    data class ReallySure(val phone: DeviceDoc, val plan: CopyPlan) : CopyStep
    data class Running(val phone: DeviceDoc, val plan: CopyPlan) : CopyStep
}

@Composable
fun CopySetupDialog(ui: DeviceUi, onDismiss: () -> Unit) {
    val phones by remember(ui.repo, ui.me.uid) { ui.repo.otherPhones(ui.me.uid) }.collectAsState(initial = null)
    CopySetupContent(
        ui.device, phones, onDismiss,
        preview = { ui.repo.previewCopyTo(ui.repo.otherPhone(it.id)) },
        run = { phone, plan, report -> runCopy(ui.repo, ui.repo.otherPhone(phone.id), plan, report) },
    )
}

/** The dialogs with their data passed in, so they can be tested without a server. */
@Composable
fun CopySetupContent(
    from: DeviceDoc, phones: List<DeviceDoc>?, onDismiss: () -> Unit,
    preview: suspend (DeviceDoc) -> CopyPlan,
    run: suspend (DeviceDoc, CopyPlan, (CopyProgress) -> Unit) -> Unit,
) {
    var step by remember { mutableStateOf<CopyStep>(CopyStep.Pick) }
    when (val s = step) {
        CopyStep.Pick -> PickDialog(from, phones, onDismiss) { step = CopyStep.Sure(it) }
        is CopyStep.Sure -> {
            LaunchedEffect(s.phone.id) {
                step = try { s.copy(plan = preview(s.phone)) }
                catch (e: kotlinx.coroutines.CancellationException) { throw e }
                catch (e: Exception) { s.copy(error = "Couldn't read both phones' settings, so nothing was changed. " + e.message.orEmpty()) }
            }
            SureDialog(from, s, onDismiss) { step = CopyStep.ReallySure(s.phone, it) }
        }
        is CopyStep.ReallySure -> ReallySureDialog(from, s.phone, onDismiss) { step = CopyStep.Running(s.phone, s.plan) }
        is CopyStep.Running -> {
            var progress by remember { mutableStateOf(CopyProgress("Copying the settings")) }
            LaunchedEffect(Unit) {
                // Not tied to this screen: a copy that has started finishes even if the parent leaves it.
                copyScope.launch {
                    try { run(s.phone, s.plan) { progress = it } }
                    catch (e: Exception) { progress = CopyProgress("Nothing was copied. " + (e.message ?: "Something went wrong."), done = true, failed = true) }
                }
            }
            ProgressDialog(s.phone, progress, onDismiss)
        }
    }
}

private val copyScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

@Composable
private fun PickDialog(from: DeviceDoc, phones: List<DeviceDoc>?, onDismiss: () -> Unit, onPick: (DeviceDoc) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.ContentCopy, null) },
        title = { Text("Copy setup to") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when {
                    phones == null -> CenteredLoading(Modifier.fillMaxWidth().heightIn(max = 96.dp))
                    phones.isEmpty() -> Text("You don't manage any other phones yet. Add one from the Phones screen first.")
                    else -> {
                        Text("Everything set up on ${from.title} is copied to the phone you choose, except the name.")
                        phones.forEach { d ->
                            Card(onClick = { onPick(d) }, Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Rounded.Smartphone, null)
                                    Column(Modifier.padding(start = 16.dp)) {
                                        Text(d.title, style = MaterialTheme.typography.titleMedium)
                                        Text("${d.manufacturer.replaceFirstChar { it.uppercase() }} ${d.model} · checked in ${relativeTime(d.status.lastSeen)}", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private fun names(apps: List<CopyApp>) = apps.joinToString { it.label }

/** The parts of a plan a parent wouldn't expect from "copy the settings". */
private fun CopyPlan.lines(to: String): List<String> = buildList {
    if (remove.isNotEmpty()) add("Removes built-in apps from $to: ${names(remove)}.")
    if (restore.isNotEmpty()) add("Brings back built-in apps on $to: ${names(restore)}.")
    if (addParents.isNotEmpty()) add("Lets these parents manage $to: ${addParents.map { (uid, email) -> email.ifBlank { uid } }.joinToString()}. No one is taken off.")
    if (missing.isNotEmpty()) add("Not installed on $to, so install them there yourself: ${names(missing)}. Their rules are already waiting.")
    if (unsupported.isNotEmpty()) add("Locks $to can't do: ${unsupported.joinToString()}.")
    if (keepsPin) add("The parent PIN on $to stays, because this phone has none.")
}

@Composable
private fun SureDialog(from: DeviceDoc, s: CopyStep.Sure, onDismiss: () -> Unit, onYes: (CopyPlan) -> Unit) {
    val to = s.phone.title
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.ContentCopy, null) },
        title = { Text("Are you sure?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("This copies ${from.title}'s settings, app rules, app permissions, Chrome settings, web filter and parent PIN to $to.")
                when {
                    s.error != null -> Text(s.error, color = MaterialTheme.colorScheme.error)
                    s.plan == null -> LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                    else -> s.plan.lines(to).forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
                }
                Text("Rules for apps that only $to has are kept. Saved Wi‑Fi networks can't be copied, because Bouncer never keeps their passwords.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { Button(onClick = { s.plan?.let(onYes) }, enabled = s.plan != null) { Text("Yes, continue") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ReallySureDialog(from: DeviceDoc, to: DeviceDoc, onDismiss: () -> Unit, onYes: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.Warning, null, tint = MaterialTheme.colorScheme.error) },
        title = { Text("Are you really sure?") },
        text = { Text("${to.title}'s current setup is replaced with ${from.title}'s. This can't be undone.") },
        confirmButton = {
            Button(onClick = onYes, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError)) { Text("Replace it") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ProgressDialog(to: DeviceDoc, p: CopyProgress, onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = {},
        icon = {
            when {
                p.failed -> Icon(Icons.Rounded.ErrorOutline, null, tint = MaterialTheme.colorScheme.error)
                p.done -> Icon(Icons.Rounded.CheckCircle, null, tint = MaterialTheme.colorScheme.primary)
                else -> Icon(Icons.Rounded.ContentCopy, null, Modifier.size(24.dp))
            }
        },
        title = { Text(if (p.failed) "Not copied" else if (p.done) "Copied to ${to.title}" else "Copying to ${to.title}") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (!p.done) LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                Text(p.text, color = if (p.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
                p.notes.forEach { Text("• $it", style = MaterialTheme.typography.bodyMedium) }
            }
        },
        confirmButton = { if (p.done) TextButton(onClick = onClose) { Text("Close") } },
    )
}

/** Sends one command and waits for the phone's answer: null when it worked, otherwise why not. */
private suspend fun DeviceRepository.ask(type: String, arg: String = "", waitMs: Long): String? {
    val end = withTimeoutOrNull(waitMs) {
        val id = sendCommand(type, arg)
        command(id).first { it != null && (it.state == "done" || it.state == "failed") }
    } ?: return NO_ANSWER
    return if (end.state == "done") null else end.result.ifBlank { "the phone couldn't do it" }
}

private const val NO_ANSWER = "the phone didn't answer"

/** Copies, waits for the phone, and reports how it really went. Throws only when nothing was changed. */
suspend fun runCopy(from: DeviceRepository, to: DeviceRepository, plan: CopyPlan, report: (CopyProgress) -> Unit) {
    from.copySetupTo(to, plan.addParents)

    val notes = mutableListOf<String>()
    val apps = plan.remove.map { Triple(CommandType.UNINSTALL_APP, it, "Removing") } + plan.restore.map { Triple(CommandType.RESTORE_APP, it, "Restoring") }
    val end = try {
        report(CopyProgress("Settings saved. Waiting for the phone to apply them"))
        if (to.ask(CommandType.SYNC, waitMs = 90_000) != null) {
            if (apps.isNotEmpty()) notes += "These built-in apps weren't touched: ${names(apps.map { it.second })}. Copy again when the phone is online."
            "The settings are saved, but the phone hasn't answered. It may be off or offline, and will apply them when it's back."
        } else {
            // One at a time: each removal lifts the uninstall locks for a moment, and applying settings puts them back.
            for ((type, app, doing) in apps) {
                report(CopyProgress("$doing ${app.label}"))
                to.ask(type, app.pkg, waitMs = 60_000)?.let { notes += "${app.label}: $it" }
            }
            val failures = runCatching { to.deviceRef.get(Source.SERVER).await().toObject<DeviceDoc>() }.getOrNull()?.status?.failures.orEmpty()
            if (failures.isNotEmpty()) notes += "The phone couldn't apply ${failures.size} setting(s). They're listed on its Overview tab."
            if (notes.isEmpty()) "The phone has applied everything." else "The phone has applied the settings, except:"
        }
    } catch (e: Exception) {
        notes += e.message ?: "Something went wrong"
        "The settings are saved, but the rest didn't finish:"
    }
    report(CopyProgress(end, done = true, notes = notes))
}
