package io.github.mrmcyeet.bouncer.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import io.github.mrmcyeet.bouncer.core.AppState
import androidx.compose.runtime.LaunchedEffect
import io.github.mrmcyeet.bouncer.core.CommandType
import io.github.mrmcyeet.bouncer.core.DeviceDoc
import io.github.mrmcyeet.bouncer.core.DeviceRepository
import io.github.mrmcyeet.bouncer.core.Inventory
import io.github.mrmcyeet.bouncer.core.Policy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Who is using the control panel right now. */
/** [googleId] is the signed-in parent's Google account number, when they signed in with Google. */
data class Me(val uid: String, val email: String, val googleId: String = "")

/** Everything a tab needs. */
class DeviceUi(
    val repo: DeviceRepository,
    val device: DeviceDoc,
    val policy: Policy,
    val inventory: Inventory,
    val requests: List<io.github.mrmcyeet.bouncer.core.AppRequest>,
    val me: Me,
    /** True when this is the control panel on the managed phone itself. */
    val local: Boolean,
    private val scope: CoroutineScope,
    private val snackbar: SnackbarHostState,
) {
    val supported: Set<String> = device.capabilities.controls.toSet()

    /** Runs a change in the background and shows any error. */
    fun act(done: String? = null, block: suspend () -> Unit) {
        scope.launch {
            try {
                block()
                if (done != null) snackbar.showSnackbar(done)
            } catch (e: Exception) {
                snackbar.showSnackbar(e.message ?: "Something went wrong")
            }
        }
    }

    /**
     * Sends a command to the phone and then tells the parent how it really ended there, in a message at
     * the bottom of the screen. [doing] is shown while it runs; [done] is used when the phone gives no detail.
     */
    fun command(type: String, arg: String = "", doing: String, done: String = "Done", send: (suspend () -> String)? = null) {
        scope.launch {
            val id = try { send?.invoke() ?: repo.sendCommand(type, arg) }
            catch (e: Exception) { snackbar.showSnackbar("Couldn't send: " + (e.message ?: "something went wrong")); return@launch }
            watchCommand(id, doing, done)
        }
    }

    /** Waits for command [id] to finish on the phone, then shows its result. */
    suspend fun watchCommand(id: String, doing: String, done: String = "Done", waitMs: Long = 90_000) {
        val note = scope.launch { snackbar.showSnackbar("$doing…", duration = androidx.compose.material3.SnackbarDuration.Indefinite) }
        val end = try {
            kotlinx.coroutines.withTimeoutOrNull(waitMs) { repo.command(id).first { it != null && (it.state == "done" || it.state == "failed") } }
        } catch (e: Exception) { null }
        note.cancel()
        snackbar.showSnackbar(when {
            end == null -> "No answer from the phone yet. It may be off or offline, and will do this when it's back."
            end.state == "done" -> end.result.ifBlank { done }
            else -> "Failed: " + end.result.ifBlank { "the phone couldn't do it" }
        }, withDismissAction = true, duration = androidx.compose.material3.SnackbarDuration.Long)
    }

    /** Starts work that should keep going while the parent moves between tabs. */
    fun launch(block: suspend () -> Unit) { scope.launch { block() } }

    fun toast(msg: String) { scope.launch { snackbar.showSnackbar(msg) } }
}

private enum class Tab(val label: String, val icon: ImageVector) {
    OVERVIEW("Overview", Icons.Rounded.Dashboard),
    APPS("Apps", Icons.Rounded.Apps),
    RULES("Settings", Icons.Rounded.Tune),
    WEB("Web", Icons.Rounded.Language),
    MORE("More", Icons.Rounded.MoreHoriz),
}

/**
 * The full control panel for one phone. The manager app and the on-phone control panel
 * both show exactly this screen, so they can always do the same things.
 */
@Composable
fun DeviceScreen(repo: DeviceRepository, me: Me, local: Boolean, onBack: (() -> Unit)? = null) {
    val device by remember(repo) { repo.device() }.collectAsState(initial = null)
    val policy by remember(repo) { repo.policy() }.collectAsState(initial = null)
    val inventory by remember(repo) { repo.inventory() }.collectAsState(initial = Inventory())
    val requests by remember(repo) { repo.requests() }.collectAsState(initial = emptyList())
    DeviceScreenContent(repo, device, policy, inventory, requests, me, local, onBack)
}

/**
 * Things a parent's phone does for the managed phone whenever it has it open, because the managed phone
 * may not change these itself: record this parent's Google account for reset protection, and mark apps
 * a parent installed from here as allowed.
 */
@Composable
private fun ParentUpkeep(repo: DeviceRepository, d: DeviceDoc, p: Policy, inventory: Inventory, me: Me) {
    if (me.uid !in d.managerUids) return
    LaunchedEffect(me.googleId, d.managerGoogleIds[me.uid]) {
        if (me.googleId.isNotEmpty() && d.managerGoogleIds[me.uid] != me.googleId) runCatching { repo.noteGoogleId(me.uid, me.googleId) }
    }
    val commands by remember(repo) { repo.commands() }.collectAsState(initial = emptyList())
    val installed = commands.map { it.second }.filter { it.type == CommandType.INSTALL_APK && it.pkg.isNotBlank() && it.pkg !in p.apps && it.pkg in inventory.apps }.map { it.pkg }.distinct()
    LaunchedEffect(installed) { for (pkg in installed) runCatching { repo.setAppState(pkg, AppState.ALLOWED) } }
}

/** The control panel with its data passed in, so it can also be rendered with sample data. */
@Composable
fun DeviceScreenContent(
    repo: DeviceRepository, d: DeviceDoc?, p: Policy?, inventory: Inventory,
    requests: List<io.github.mrmcyeet.bouncer.core.AppRequest>, me: Me, local: Boolean,
    onBack: (() -> Unit)? = null, initialTab: Int = 0,
) {
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableIntStateOf(initialTab) }
    val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                title = { Text(d?.name?.ifBlank { null } ?: d?.model ?: "Phone") },
                subtitle = { Text(if (local) "Parent controls on this phone" else Tab.entries[tab].label) },
                navigationIcon = {
                    if (onBack != null) IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                },
                scrollBehavior = scroll,
            )
        },
        bottomBar = {
            ShortNavigationBar {
                val pending = requests.count { it.status == AppState.PENDING }
                Tab.entries.forEachIndexed { i, t ->
                    ShortNavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = {
                            if (t == Tab.OVERVIEW && pending > 0) {
                                BadgedBox(badge = { Badge { Text("$pending") } }) { Icon(t.icon, null) }
                            } else Icon(t.icon, null)
                        },
                        label = { Text(t.label) },
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        if (d == null || p == null) {
            CenteredLoading(Modifier.padding(pad))
            return@Scaffold
        }
        val ui = DeviceUi(repo, d, p, inventory, requests, me, local, scope, snackbar)
        ParentUpkeep(repo, d, p, inventory, me)
        val m = Modifier.padding(pad)
        when (Tab.entries[tab]) {
            Tab.OVERVIEW -> OverviewTab(ui, m)
            Tab.APPS -> AppsTab(ui, m)
            Tab.RULES -> RulesTab(ui, m)
            Tab.WEB -> WebTab(ui, m)
            Tab.MORE -> MoreTab(ui, m)
        }
    }
}
