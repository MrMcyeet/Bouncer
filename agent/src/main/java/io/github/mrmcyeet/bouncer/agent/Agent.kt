package io.github.mrmcyeet.bouncer.agent

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.os.BatteryManager
import android.os.Build
import android.util.Log
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.toObject
import io.github.mrmcyeet.bouncer.core.AppInfo
import io.github.mrmcyeet.bouncer.core.AppRequest
import io.github.mrmcyeet.bouncer.core.AppState
import io.github.mrmcyeet.bouncer.core.BouncerFirebase
import io.github.mrmcyeet.bouncer.core.Command
import io.github.mrmcyeet.bouncer.core.CommandType
import io.github.mrmcyeet.bouncer.core.Controls
import io.github.mrmcyeet.bouncer.core.CrashLog
import kotlinx.coroutines.CoroutineExceptionHandler
import io.github.mrmcyeet.bouncer.core.DeviceDoc
import io.github.mrmcyeet.bouncer.core.DeviceRepository
import io.github.mrmcyeet.bouncer.core.Hardening
import io.github.mrmcyeet.bouncer.core.KeptRemoved
import io.github.mrmcyeet.bouncer.core.Pairing
import io.github.mrmcyeet.bouncer.core.Paths
import io.github.mrmcyeet.bouncer.core.Policy
import io.github.mrmcyeet.bouncer.core.ScreenRules
import io.github.mrmcyeet.bouncer.core.chromeSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * The brain of the phone side: signs in, registers the phone, listens for policy changes and
 * commands from the parents, and keeps Android's settings matching the policy.
 */
@SuppressLint("StaticFieldLeak")
object Agent {
    private const val TAG = "Agent"
    private const val REMOVE_RETRY_MS = 60 * 60_000L
    private const val SCREEN_BROWSE_MS = 10 * 60_000L
    private lateinit var ctx: Context
    // Background work must never close the app: note the error and carry on.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default + CoroutineExceptionHandler { _, e -> CrashLog.record(e) })
    private val prefs: SharedPreferences by lazy { ctx.getSharedPreferences("agent", Context.MODE_PRIVATE) }
    private val enforcer by lazy { Enforcer(ctx) }
    private val scanner by lazy { AppScanner(ctx) }
    private val finder by lazy { Finder(ctx) }
    private val applyMutex = Mutex()
    private val listeners = mutableListOf<ListenerRegistration>()
    private val handledCommands = mutableSetOf<String>()
    private var bootJob: Job? = null
    private var packageJob: Job? = null

    private val _deviceId = MutableStateFlow<String?>(null)
    val deviceId: StateFlow<String?> = _deviceId
    private val _policy = MutableStateFlow<Policy?>(null)
    val policy: StateFlow<Policy?> = _policy
    private val _device = MutableStateFlow<DeviceDoc?>(null)
    val device: StateFlow<DeviceDoc?> = _device
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    // Whether the web-activity accessibility service is currently connected.
    @Volatile private var webWatcherOn = false

    fun init(context: Context) { ctx = context.applicationContext }

    val isOwner get() = enforcer.isOwner

    fun repo(): DeviceRepository? = _deviceId.value?.let { id -> DeviceRepository(id, { id }) }

    /** The web-watcher service connected or went away; record it so the parents can see. */
    fun onWebWatcherState(on: Boolean) {
        webWatcherOn = on
        val r = repo() ?: return
        scope.launch {
            runCatching { r.deviceRef.update("status.webLogOn", on && webPolicyOn(), "status.watcherOn", on).await() }
            // Refreshes the "switched off" warning, and pauses or un-pauses the apps that depend on the service.
            if (_policy.value?.let { Hardening.appsNeedingWatcher(it).isNotEmpty() } == true) applyNow(r)
        }
    }

    /** True while Bouncer's own Accessibility page should be kept shut (see [WebWatcher]). */
    fun guardsOwnSwitch(): Boolean = enforcer.isOwner && _policy.value?.let { Hardening.guardsOwnSwitch(it) } == true

    /**
     * For pausing apps, "on" means switched on in Android's settings: right after a restart the service takes
     * a moment to connect, and that must not pause anything.
     */
    private fun watcherSwitchedOn() = webWatcherOn || runCatching { WebWatcher.enabledInSettings(ctx) }.getOrDefault(true)

    private var watcherObserver: android.database.ContentObserver? = null

    /** Reacts at once when the accessibility service is switched on or off in Settings. */
    private fun watchAccessibilitySwitch(repo: DeviceRepository) {
        if (watcherObserver != null) return
        val obs = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { scope.launch { applyNow(repo) } }
        }
        runCatching {
            ctx.contentResolver.registerContentObserver(android.provider.Settings.Secure.getUriFor(android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES), false, obs)
            watcherObserver = obs
        }
    }

    // ---- Blocked screens inside apps ----

    /** The app whose screens a parent is looking through, and until when. */
    @Volatile private var browsingApp: String? = null
    @Volatile private var browsingUntil = 0L
    private val seenScreens = LinkedHashSet<String>()
    private var browsingJob: Job? = null

    /** Apps the accessibility service needs to hear from. */
    fun guardedApps(): Set<String> =
        _policy.value?.blockedScreens?.filterValues { it.isNotEmpty() }?.keys.orEmpty() +
            listOfNotNull(browsingApp?.takeIf { System.currentTimeMillis() < browsingUntil })

    fun isBlockedScreen(pkg: String, cls: String): Boolean =
        ScreenRules.isBlocked(cls, _policy.value?.blockedScreens?.get(pkg).orEmpty())

    /** A screen came to the front. Only passed on for the app a parent is looking through right now. */
    fun onScreenSeen(pkg: String, cls: String) {
        if (pkg != browsingApp || System.currentTimeMillis() >= browsingUntil) return
        val r = repo() ?: return
        val list = synchronized(seenScreens) { seenScreens.remove(cls); seenScreens.add(cls); seenScreens.toList().asReversed().take(20) }
        scope.launch { runCatching { r.screensRef.document(pkg).update("seen", list, "updatedAt", FieldValue.serverTimestamp()).await() } }
    }

    /** Sends the parents every screen in [pkg], then reports the ones opened over the next ten minutes. */
    private suspend fun listScreens(repo: DeviceRepository, pkg: String): Int {
        val all = scanner.screens(pkg)
        synchronized(seenScreens) { seenScreens.clear() }
        repo.screensRef.document(pkg).set(mapOf("all" to all, "seen" to emptyList<String>(), "updatedAt" to FieldValue.serverTimestamp())).await()
        browsingApp = pkg
        browsingUntil = System.currentTimeMillis() + SCREEN_BROWSE_MS
        WebWatcher.refresh()
        browsingJob?.cancel()
        browsingJob = scope.launch { delay(SCREEN_BROWSE_MS + 1000); browsingApp = null; WebWatcher.refresh() }
        return all.size
    }

    /** Why an app's blocked screens can't be enforced, if they can't. */
    private fun screenFailures(p: Policy): Map<String, String> = buildMap {
        for ((pkg, rules) in p.blockedScreens) {
            if (rules.isEmpty() || !scanner.isInstalled(pkg)) continue
            if (!webWatcherOn) {
                put(Controls.FAIL_SCREENS + pkg, "Bouncer is switched off under Settings → Accessibility on her phone, so its blocked screens " +
                    if (pkg in Hardening.pausedForWatcher(p, watcherSwitchedOn())) "can't be closed. The app is paused until it's switched back on." else "still open.")
                continue
            }
            val names = runCatching { scanner.screens(pkg).map { it.cls } }.getOrNull() ?: continue
            val missing = rules.filter { rule -> names.none { ScreenRules.matches(rule, it) } }
            if (missing.isNotEmpty()) put(Controls.FAIL_SCREENS + pkg,
                "The app has no screen called " + missing.joinToString { if (it == ScreenRules.SETTINGS) "settings" else ScreenRules.title(it) } + ". Pick it from the app's list of screens instead.")
        }
    }

    private fun webPolicyOn() = _policy.value?.webLog == true

    /** True when Chrome's blocked addresses cover [url] and the allowed addresses don't. */
    fun isBlockedAddress(url: String): Boolean {
        val chrome = _policy.value?.let { Hardening.chromeSettings(it) } ?: return false
        fun list(name: String) = (chrome[name] as? List<*>)?.map { it.toString() }.orEmpty()
        val blocked = list("URLBlocklist")
        return blocked.isNotEmpty() && io.github.mrmcyeet.bouncer.core.UrlRules.isBlocked(url, blocked, list("URLAllowlist"))
    }

    /** The web-watcher offers a page; keep it only when the parent switched the log on. */
    fun logBrowsing(host: String, url: String, title: String) {
        if (!webPolicyOn()) return
        val r = repo() ?: return
        scope.launch { runCatching { r.logPage(host, url, title) } }
    }

    /** Saves the code from the setup QR so the phone links itself to the parent who made it. */
    fun saveEnrollCode(code: String?) {
        if (!code.isNullOrBlank()) prefs.edit().putString("enrollCode", code).apply()
    }

    fun start() {
        if (bootJob?.isActive == true || _deviceId.value != null) return
        bootJob = scope.launch {
            var attempt = 0
            while (isActive) {
                try {
                    boot(); _error.value = null; return@launch
                } catch (e: Throwable) {
                    Log.w(TAG, "boot failed", e)
                    _error.value = e.message
                    attempt++
                    delay((15_000L * attempt).coerceAtMost(5 * 60_000L))
                }
            }
        }
    }

    private suspend fun boot() {
        if (!BouncerFirebase.configured) error("This build of Bouncer has no Firebase settings.")
        val auth = BouncerFirebase.auth
        val uid = auth.currentUser?.uid ?: auth.signInAnonymously().await().user!!.uid
        val repo = DeviceRepository(uid, { uid })
        if (enforcer.isOwner) finder.grantSelfPermissions()
        ensureDeviceDoc(uid, repo)
        _deviceId.value = uid
        runCatching { repo.deviceRef.update("status.lastCrash", CrashLog.read().orEmpty().take(1500)) }
        listen(repo)
        watchAccessibilitySwitch(repo)
        refreshInventory(repo)
        scope.launch { heartbeatLoop(repo) }
    }

    private fun capabilities() = mapOf(
        "controls" to enforcer.supported(),
        "canDisableStatusBar" to enforcer.canDisableStatusBar(),
        "blockScreens" to true,
        "keepRemoved" to true,
    )

    private suspend fun ensureDeviceDoc(uid: String, repo: DeviceRepository) {
        val existing = repo.deviceRef.get().await()
        val common = mapOf(
            "manufacturer" to Build.MANUFACTURER,
            "model" to Build.MODEL,
            "sdkInt" to Build.VERSION.SDK_INT,
            "agentVersion" to BuildConfig.VERSION_NAME,
            "capabilities" to capabilities(),
        )
        if (existing.exists()) {
            repo.deviceRef.update(common + mapOf("status.isDeviceOwner" to enforcer.isOwner, "status.alarmOn" to false)).await()
            return
        }
        // First start: link to the parent who made the setup QR code, if there was one.
        val code = prefs.getString("enrollCode", null)
        var managers = emptyList<String>()
        var emails = emptyMap<String, String>()
        if (code != null) {
            val p = runCatching { BouncerFirebase.db.collection(Paths.PAIRING).document(code).get().await().toObject<Pairing>() }.getOrNull()
            if (p != null && p.deviceId.isEmpty() && (p.expiresAt?.toDate()?.time ?: 0) > System.currentTimeMillis()) {
                managers = listOf(p.createdBy)
                emails = mapOf(p.createdBy to p.createdByEmail)
            }
        }
        repo.deviceRef.set(common + mapOf(
            "name" to Build.MODEL,
            "deviceUid" to uid,
            "managerUids" to managers,
            "managerEmails" to emails,
            "enrollCode" to (if (managers.isEmpty()) "" else code),
            "createdAt" to FieldValue.serverTimestamp(),
            "status" to mapOf("isDeviceOwner" to enforcer.isOwner, "failures" to emptyMap<String, String>()),
        )).await()
        // Starting policy: sensible protections on, and every app already on the phone allowed.
        val supported = enforcer.supported().toSet()
        val essential = scanner.essential()
        val apps = scanner.launchable().filter { it !in essential }.associateWith { AppState.ALLOWED }
        repo.policyRef.set(mapOf(
            "controls" to Controls.defaults().filterKeys { it in supported },
            "apps" to apps,
            "uninstallDenied" to true,
            "updatedAt" to FieldValue.serverTimestamp(),
            "updatedBy" to uid,
        ), SetOptions.merge()).await()
    }

    private fun listen(repo: DeviceRepository) {
        listeners.forEach { it.remove() }; listeners.clear()
        listeners += repo.policyRef.addSnapshotListener { snap, e ->
            if (e != null) { Log.w(TAG, "policy listen", e); return@addSnapshotListener }
            _policy.value = runCatching { snap?.toObject<Policy>() }.onFailure { CrashLog.record(it) }.getOrNull() ?: Policy()
            WebWatcher.refresh()
            scope.launch { applyNow(repo) }
        }
        listeners += repo.deviceRef.addSnapshotListener { snap, _ ->
            val before = _device.value
            runCatching { _device.value = snap?.toObject<DeviceDoc>()?.copy(id = snap.id) }.onFailure { CrashLog.record(it) }
            // The parents who can unlock the phone after a wipe follow the linked parents.
            val now = _device.value
            if (now != null && (before?.managerUids != now.managerUids || before.managerGoogleIds != now.managerGoogleIds)) scope.launch { applyNow(repo) }
        }
        listeners += repo.commandsRef.whereEqualTo("state", "new").addSnapshotListener { snap, e ->
            if (e != null) { Log.w(TAG, "commands listen", e); return@addSnapshotListener }
            snap?.documents?.forEach { d ->
                val c = runCatching { d.toObject<Command>() }.getOrNull() ?: return@forEach
                if (handledCommands.add(d.id)) scope.launch { handleCommand(repo, d.id, c) }
            }
        }
        listeners += repo.requestsRef.addSnapshotListener { snap, _ ->
            val reqs = snap?.documents?.mapNotNull { runCatching { it.toObject<AppRequest>() }.getOrNull() } ?: return@addSnapshotListener
            scope.launch { uninstallDenied(reqs) }
        }
    }

    /** Re-applies the whole policy. Safe to call often. */
    suspend fun applyNow(repo: DeviceRepository) = applyMutex.withLock {
        val p = _policy.value ?: return@withLock
        noteRemovedApps(repo, p)
        val failures = enforcer.apply(p, watcherSwitchedOn(), _device.value?.let { Hardening.resetAccounts(p, it) }, parentInstalled()) + screenFailures(p) + watcherFailure(p) + removeCameBack(p)
        requestNewApps(repo, p)
        refreshInventory(repo) // permission states may have changed; uploads only when something did
        runCatching {
            repo.deviceRef.update(mapOf(
                "status.failures" to failures,
                "status.appliedAt" to FieldValue.serverTimestamp(),
                "status.lastSeen" to FieldValue.serverTimestamp(),
                "status.isDeviceOwner" to enforcer.isOwner,
                "status.webLogOn" to (webWatcherOn && p.webLog),
                "status.watcherOn" to webWatcherOn,
            ))
        }
    }

    /** Tells the parents when Chrome's in-page blocking or the browsing log has lost the service it needs. */
    private fun watcherFailure(p: Policy): Map<String, String> {
        if (webWatcherOn || Hardening.CHROME !in Hardening.appsNeedingWatcher(p)) return emptyMap()
        val paused = Hardening.CHROME in Hardening.pausedForWatcher(p, watcherSwitchedOn())
        return mapOf(Controls.FAIL_WATCHER to "Bouncer is switched off under Settings → Accessibility on her phone, so the browsing log and blocked addresses inside a page aren't working." +
            if (paused) " Chrome is paused until it's switched back on." else "")
    }

    // ---- Apps ----

    /** New installs she isn't allowed yet become requests for the parents. */
    private suspend fun requestNewApps(repo: DeviceRepository, p: Policy) {
        val essential = scanner.essential()
        val requested = prefs.getStringSet("requested", emptySet())!!.toMutableSet()
        var changed = false
        for (pkg in scanner.launchable()) {
            if (pkg in essential || pkg in p.apps || pkg in requested || p.keepRemoved[pkg] == true || pkg in parentInstalled()) continue
            val label = scanner.info(pkg, false)?.label ?: pkg
            runCatching { repo.requestApp(pkg, label, "install") }.onSuccess { requested += pkg; changed = true }
        }
        if (changed) {
            prefs.edit().putStringSet("requested", requested).apply()
            refreshInventory(repo)
        }
    }

    /** Built-in apps the parents know about, including ones removed from the phone. */
    private fun knownApps(p: Policy): Set<String> = p.apps.keys + prefs.getStringSet("removed", emptySet())!!

    private fun noteRemovedApps(repo: DeviceRepository, p: Policy) {
        if (enforcer.isOwner) repo.noteKeepRemoved(KeptRemoved.changes(p.keepRemoved, knownApps(p), scanner::presence))
    }

    private var removeJob: Job? = null
    /** Package -> when removing it again last failed, and why. */
    private val removeFailures = ConcurrentHashMap<String, Pair<Long, String>>()

    /**
     * Starts removing apps that a system update brought back. Returns the ones Android refused to remove,
     * for the parents to see; those stay paused and are tried again every hour.
     */
    private fun removeCameBack(p: Policy): Map<String, String> {
        if (!enforcer.isOwner) return emptyMap()
        val back = KeptRemoved.cameBack(p, scanner.essential(), scanner::presence)
        removeFailures.keys.retainAll(back.toSet())
        // Its own job: Android announces each removal, which cancels and restarts the work in packageJob.
        if (back.any { dueForRemoval(it) } && removeJob?.isActive != true) removeJob = scope.launch { removeAgain() }
        return removeFailures.entries.associate { (pkg, f) ->
            Controls.FAIL_REMOVE + pkg to "You removed this built-in app and it came back, but Android wouldn't remove it again (${f.second}). It's paused for now. In Apps, tap it and use Hide instead."
        }
    }

    private fun dueForRemoval(pkg: String): Boolean = (removeFailures[pkg]?.first ?: 0L).let { System.currentTimeMillis() - it !in 0 until REMOVE_RETRY_MS }

    private suspend fun removeAgain() {
        applyMutex.withLock {
            // Read again under the lock: a parent may have restored one meanwhile.
            val due = _policy.value?.let { KeptRemoved.cameBack(it, scanner.essential(), scanner::presence) }.orEmpty().filter { dueForRemoval(it) }
            try {
                for (pkg in due) {
                    if (_policy.value?.keepRemoved?.get(pkg) != true) continue
                    enforcer.liftUninstallLocks(pkg)
                    val problem = runCatching { Updater.uninstallAndWait(ctx, pkg, builtIn = true) }.getOrElse { it.message ?: it.javaClass.simpleName }
                    // Android can also report success after only taking off the app's updates.
                    if (scanner.presence(pkg) == KeptRemoved.Presence.INSTALLED) removeFailures[pkg] = System.currentTimeMillis() to (problem ?: "it only removed the app's updates")
                    Log.i(TAG, "removed $pkg again: ${problem ?: "ok"}")
                }
            } finally { _policy.value?.let { enforcer.restoreUninstallLocks(it) } }
        }
        onPackagesChanged()
    }

    private suspend fun uninstallDenied(reqs: List<AppRequest>) {
        val p = _policy.value ?: return
        if (!p.uninstallDenied) return
        for (r in reqs) {
            if (r.status != AppState.BLOCKED || r.source != "install") continue
            if (!scanner.isInstalled(r.packageName) || scanner.isSystem(r.packageName)) continue
            enforcer.liftUninstallLocks(r.packageName); relockSoon(); Updater.uninstall(ctx, r.packageName)
        }
    }

    /**
     * Apps a parent installed from their phone. The phone can't change its own rules, so it remembers these
     * itself and lets them open; the parent's phone records them as allowed (see the command's "pkg").
     */
    private fun parentInstalled(): Set<String> = prefs.getStringSet("parentInstalled", emptySet())!!.toSet()

    /** A brand new app arrived: pause it straight away instead of waiting for the next full apply. */
    fun onPackageAdded(pkg: String) {
        val p = _policy.value ?: return
        runCatching { enforcer.pauseNewApp(p, pkg, parentInstalled()) }
    }

    /**
     * Uninstalling needs two locks lifted for a moment. Put them back shortly after even if Android never
     * reports how the uninstall ended.
     */
    private fun relockSoon() {
        scope.launch {
            delay(20_000)
            _policy.value?.let { enforcer.restoreUninstallLocks(it) }
        }
    }

    fun onPackagesChanged() {
        val r = repo() ?: return
        packageJob?.cancel()
        packageJob = scope.launch {
            delay(1500) // several broadcasts arrive per install
            WebWatcher.refresh()
            applyNow(r)
            refreshInventory(r)
        }
    }

    private suspend fun refreshInventory(repo: DeviceRepository) {
        val essential = scanner.essential()
        // Disabled apps no longer show up as openable, but the parents still need to see them to switch them back on.
        val disabled = _policy.value?.apps?.filterValues { it == AppState.DISABLED }?.keys.orEmpty()
        // Removed built-in apps the parents know about stay listed too, so they can be restored.
        val removed = (knownApps(_policy.value ?: Policy()) + _policy.value?.keepRemoved?.keys.orEmpty()).filter { scanner.isRemovedSystem(it) }
        val apps: Map<String, AppInfo> = (scanner.launchable() + disabled + removed).mapNotNull { pkg -> scanner.info(pkg, pkg in essential)?.let { pkg to it } }.toMap()
        val hash = MessageDigest.getInstance("SHA-256").digest(apps.toSortedMap().toString().toByteArray()).joinToString("") { "%02x".format(it) }
        if (hash != prefs.getString("inventoryHash", null)) {
            runCatching {
                repo.inventoryRef.set(mapOf("apps" to apps, "updatedAt" to FieldValue.serverTimestamp())).await()
                prefs.edit().putString("inventoryHash", hash).apply()
            }.onFailure { Log.w(TAG, "inventory upload", it) }
        }
        val uploaded = prefs.getStringSet("icons", emptySet())!!.toMutableSet()
        for (pkg in apps.keys - uploaded) {
            val png = scanner.iconPng(pkg) ?: continue
            runCatching { repo.iconsRef.document(pkg).set(mapOf("png" to png)).await() }.onSuccess { uploaded += pkg }
        }
        prefs.edit().putStringSet("icons", uploaded).apply()
        // Drop requests that no longer matter: installs she has since removed, and anything a parent denied
        // that isn't on the phone (denied requests aren't kept).
        runCatching {
            for (d in repo.requestsRef.get().await().documents) {
                val r = runCatching { d.toObject<AppRequest>() }.getOrNull() ?: continue
                if (r.packageName.isBlank() || scanner.isInstalled(r.packageName)) continue
                if (r.status == AppState.BLOCKED || (r.status == AppState.PENDING && r.source == "install")) {
                    d.reference.delete()
                    prefs.edit().putStringSet("requested", prefs.getStringSet("requested", emptySet())!! - r.packageName).apply()
                }
            }
        }
    }

    // ---- Commands ----

    private suspend fun finish(repo: DeviceRepository, id: String, ok: Boolean, result: String = "") {
        runCatching { repo.commandsRef.document(id).update(mapOf("state" to if (ok) "done" else "failed", "result" to result, "progress" to -1)).await() }
    }

    /** An install or uninstall finished: put any lifted locks back and refresh the app list. */
    fun afterPackageWork() { onPackagesChanged() }

    /** Called when Android reports how a silent install or uninstall ended. */
    fun reportCommand(commandId: String, ok: Boolean, result: String) {
        val uid = BouncerFirebase.auth.currentUser?.uid ?: return
        val r = DeviceRepository(uid, { uid })
        scope.launch { finish(r, commandId, ok, result); if (_deviceId.value != null) onPackagesChanged() }
    }

    private suspend fun handleCommand(repo: DeviceRepository, id: String, c: Command) {
        Log.i(TAG, "command ${c.type}")
        try {
            when (c.type) {
                CommandType.LOCK -> { enforcer.lockNow(); finish(repo, id, true) }
                CommandType.SYNC -> { refreshInventory(repo); applyNow(repo); finish(repo, id, true, "Synced") }
                CommandType.REBOOT -> { finish(repo, id, true); delay(1000); enforcer.reboot() }
                CommandType.UPDATE_AGENT -> finish(repo, id, true, Updater.update(ctx, c.arg))
                CommandType.UNINSTALL_APP -> {
                    val pkg = c.arg
                    when {
                        pkg == ctx.packageName -> finish(repo, id, false, "Bouncer can't uninstall itself. Use Stop managing this phone.")
                        !scanner.isInstalled(pkg) -> { prefs.edit().putStringSet("removed", prefs.getStringSet("removed", emptySet())!! + pkg).apply(); repo.noteKeepRemoved(mapOf(pkg to true)); refreshInventory(repo); finish(repo, id, true, "Already not installed") }
                        pkg in scanner.essential() -> finish(repo, id, false, "The phone needs this app, so Bouncer won't remove it.")
                        else -> {
                            val label = scanner.info(pkg, false)?.label ?: pkg
                            // Remembered so a removed built-in app stays listed and can be restored.
                            if (scanner.isSystem(pkg)) prefs.edit().putStringSet("removed", prefs.getStringSet("removed", emptySet())!! + pkg).apply()
                            repo.commandsRef.document(id).update(mapOf("state" to "running", "result" to "Uninstalling $label")).await()
                            // "May come back" ends here; once the app is gone, it's noted as one to keep removed.
                            if (_policy.value?.keepRemoved?.get(pkg) == false) repo.noteKeepRemoved(mapOf(pkg to null))
                            applyMutex.withLock { // so nothing puts the locks back halfway
                                if (!scanner.isInstalled(pkg)) finish(repo, id, true, "Uninstalled $label")
                                else { enforcer.liftUninstallLocks(pkg); Updater.uninstallAndWait(ctx, pkg, label, id, builtIn = scanner.isSystem(pkg)) }
                            }
                        }
                    }
                }
                CommandType.RESTORE_APP -> {
                    repo.noteKeepRemoved(mapOf(c.arg to false)) // or it would be removed again straight away
                    enforcer.restoreSystemApp(c.arg)
                    if (scanner.isRemovedSystem(c.arg)) finish(repo, id, false, "Android wouldn't restore it")
                    else { finish(repo, id, true, "Restored " + (scanner.info(c.arg, false)?.label ?: c.arg)); onPackagesChanged() }
                }
                CommandType.LIST_SCREENS -> {
                    if (!scanner.isInstalled(c.arg)) finish(repo, id, false, "That app isn't on the phone")
                    else finish(repo, id, true, "Found ${listScreens(repo, c.arg)} screens")
                }
                CommandType.LOCATE -> finish(repo, id, true, if (reportLocation(repo, forceOn = true)) "Location updated" else "Couldn't get a location")
                CommandType.FIND -> {
                    val what = c.arg.split(',').map { it.trim() }.toSet()
                    val notes = finder.startAlarm("ring" in what, "flash" in what, "vibrate" in what) {
                        repo.deviceRef.update("status.alarmOn", false)
                    }
                    repo.deviceRef.update("status.alarmOn", true)
                    finish(repo, id, true, if (notes.isEmpty()) "Alarm started" else "Alarm started, but " + notes.joinToString(", "))
                    reportLocation(repo, forceOn = true)
                }
                CommandType.STOP_FIND -> { finder.stopAlarm(); finish(repo, id, true, "Alarm stopped") }
                CommandType.ADD_WIFI -> {
                    // Don't leave the password sitting in the command.
                    val ssid = runCatching { org.json.JSONObject(c.arg).optString("ssid") }.getOrDefault("")
                    repo.commandsRef.document(id).update("arg", ssid)
                    finish(repo, id, true, "Saved Wi‑Fi network " + WifiSetup.add(ctx, c.arg))
                }
                CommandType.INSTALL_APK -> {
                    val doc = repo.commandsRef.document(id)
                    doc.update(mapOf("state" to "running", "result" to "Downloading", "progress" to 0)).await()
                    // Report every few percent, not every block, to keep the chatter down.
                    var last = 0
                    val onPercent = { pct: Int -> if (pct >= last + 4 || (pct == 100 && last != 100)) { last = pct; doc.update("progress", pct) } }
                    val (pkg, label) =
                        if (c.arg.startsWith("file:")) Updater.installFromUpload(ctx, repo, c.arg, id, onPercent)
                        else Updater.installFromUrl(ctx, c.arg, id, onPercent)
                    // A parent chose this app, so it's allowed straight away.
                    prefs.edit().putStringSet("parentInstalled", parentInstalled() + pkg).apply()
                    doc.update(mapOf("result" to "Installing $label", "progress" to -1, "pkg" to pkg)).await()
                }
                CommandType.REMOVE_MANAGEMENT -> {
                    finish(repo, id, true, "Left management")
                    runCatching { repo.deviceRef.update("status.isDeviceOwner", false).await() }
                    listeners.forEach { it.remove() }
                    enforcer.releaseAll()
                    enforcer.leaveManagement()
                    _policy.value = Policy() // stop enforcing blocked screens and addresses too
                    WebWatcher.refresh()
                }
                else -> finish(repo, id, false, "Unknown command")
            }
        } catch (e: Throwable) {
            Log.w(TAG, "command failed", e)
            finish(repo, id, false, e.message ?: e.javaClass.simpleName)
        }
    }

    /** Uploads where the phone is. Returns false when no position was available. */
    private suspend fun reportLocation(repo: DeviceRepository, forceOn: Boolean): Boolean {
        val loc = runCatching { finder.locate(forceOn) }.getOrNull() ?: return false
        runCatching {
            repo.deviceRef.update(mapOf(
                "status.location" to mapOf(
                    "lat" to loc.latitude, "lng" to loc.longitude, "accuracyMeters" to loc.accuracy,
                    "at" to com.google.firebase.Timestamp(java.util.Date(loc.time)),
                ),
                "status.lastSeen" to FieldValue.serverTimestamp(),
            ))
        }
        return true
    }

    private suspend fun heartbeatLoop(repo: DeviceRepository) {
        while (scope.isActive) {
            val battery = ctx.getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
            runCatching {
                repo.deviceRef.update(mapOf("status.lastSeen" to FieldValue.serverTimestamp(), "status.batteryPercent" to battery)).await()
            }
            reportLocation(repo, forceOn = false)
            runCatching { repo.trimBrowsing() }
            delay(15 * 60_000L)
            refreshInventory(repo)
            applyNow(repo) // puts back anything that drifted, such as a changed DNS setting
        }
    }
}
