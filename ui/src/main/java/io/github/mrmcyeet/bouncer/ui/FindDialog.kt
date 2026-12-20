package io.github.mrmcyeet.bouncer.ui

import android.content.Intent
import android.location.Geocoder
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.mrmcyeet.bouncer.core.CommandType
import io.github.mrmcyeet.bouncer.core.LocationFix
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/** Last check-in time and place, plus the ring / flashlight / vibrate alarm. */
@Composable
fun FindDialog(ui: DeviceUi, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val status = ui.device.status
    val fix: LocationFix? = status.location
    var ring by rememberSaveable { mutableStateOf(true) }
    var flash by rememberSaveable { mutableStateOf(true) }
    var vibrate by rememberSaveable { mutableStateOf(true) }

    // Street address for the coordinates, looked up on this phone.
    val address by produceState<String?>(null, fix?.lat, fix?.lng) {
        value = if (fix == null) null else withContext(Dispatchers.IO) {
            runCatching {
                @Suppress("DEPRECATION")
                Geocoder(ctx, Locale.getDefault()).getFromLocation(fix.lat, fix.lng, 1)?.firstOrNull()?.getAddressLine(0)
            }.getOrNull()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.MyLocation, null) },
        title = { Text("Find " + ui.device.name.ifBlank { "phone" }) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest), modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("Last checked in ${relativeTime(status.lastSeen)}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        if (fix == null) {
                            Text("No location yet. Tap Update to ask the phone for one.")
                        } else {
                            Text(address ?: String.format(Locale.US, "%.5f, %.5f", fix.lat, fix.lng), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                "Located ${relativeTime(fix.at)}" + if (fix.accuracyMeters > 0) " · within about ${fix.accuracyMeters.toInt()} m" else "",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { ui.command(CommandType.LOCATE, doing = "Getting the phone's location", done = "Location updated") }, Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Refresh, null, Modifier.size(ButtonDefaults.IconSize)); Text("  Update")
                    }
                    OutlinedButton(enabled = fix != null, modifier = Modifier.weight(1f), onClick = {
                        if (fix != null) {
                            val uri = Uri.parse(String.format(Locale.US, "geo:%f,%f?q=%f,%f(%s)", fix.lat, fix.lng, fix.lat, fix.lng, Uri.encode(ui.device.name.ifBlank { "Phone" })))
                            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, uri)) }.onFailure { ui.toast("No maps app found") }
                        }
                    }) { Icon(Icons.Rounded.Map, null, Modifier.size(ButtonDefaults.IconSize)); Text("  Map") }
                }
                Text("Make it easy to find", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Option(Icons.Rounded.VolumeUp, "Ring at full volume", ring) { ring = it }
                Option(Icons.Rounded.FlashlightOn, "Flash the flashlight", flash) { flash = it }
                Option(Icons.Rounded.Vibration, "Vibrate nonstop", vibrate) { vibrate = it }
                Text("Runs for 2 minutes or until you stop it. It can't be stopped from her phone.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            if (status.alarmOn) {
                Button(
                    onClick = { ui.command(CommandType.STOP_FIND, doing = "Stopping the alarm", done = "Alarm stopped") },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
                ) { Text("Stop alarm") }
            } else {
                Button(enabled = ring || flash || vibrate, onClick = {
                    val what = listOfNotNull("ring".takeIf { ring }, "flash".takeIf { flash }, "vibrate".takeIf { vibrate }).joinToString(",")
                    ui.command(CommandType.FIND, what, doing = "Starting the alarm", done = "Alarm started")
                }) { Text("Start alarm") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun Option(icon: ImageVector, label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(label, Modifier.weight(1f).padding(horizontal = 12.dp))
        Checkbox(checked, onCheckedChange = null)
    }
}
