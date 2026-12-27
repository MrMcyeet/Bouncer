package io.github.mrmcyeet.bouncer.agent

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.util.Log
import io.github.mrmcyeet.bouncer.core.AppState
import io.github.mrmcyeet.bouncer.core.Control
import io.github.mrmcyeet.bouncer.core.ControlKind
import io.github.mrmcyeet.bouncer.core.Controls
import io.github.mrmcyeet.bouncer.core.Hardening
import io.github.mrmcyeet.bouncer.core.Policy
import io.github.mrmcyeet.bouncer.core.chromeSettings

/** Turns a [Policy] into actual Android settings. */
class Enforcer(private val ctx: Context) {
    private val dpm = ctx.getSystemService(DevicePolicyManager::class.java)
    private val admin = AdminReceiver.component(ctx)
    private val scanner = AppScanner(ctx)

    companion object {
        const val CHROME = "com.android.chrome"

        /** System screens allowed apps commonly need (sign-in, permissions, pickers, payments). */
        val LOCK_TASK_HELPERS = listOf(
            "com.google.android.gms", "com.android.vending", "com.google.android.permissioncontroller",
            "com.android.permissioncontroller", "com.google.android.packageinstaller", "com.android.packageinstaller",
            "com.google.android.documentsui", "com.android.documentsui", "com.android.intentresolver",
            "com.google.android.inputmethod.latin", "com.samsung.android.honeyboard",
        )
    }

    val isOwner: Boolean get() = dpm.isDeviceOwnerApp(ctx.packageName)

    fun canDisableStatusBar(): Boolean = isOwner

    /** Controls this phone supports, so the parent apps only show what works here. */
    fun supported(): List<String> = Controls.all.filter { c ->
        when (c.kind) {
            ControlKind.USER_RESTRICTION, ControlKind.DPM -> Build.VERSION.SDK_INT >= c.minSdk
        }
    }.map { it.key }

    /**
     * Applies every control and app rule. Returns control key -> reason for anything that failed.
     */
    /**
     * [resetAccounts] is null while the list of linked parents hasn't loaded, which leaves reset protection as it is.
     * [parentInstalled] are apps a parent sent to the phone, which may open before the parent's phone has recorded them.
     */
    fun apply(policy: Policy, watcherOn: Boolean = true, resetAccounts: List<String>? = null, parentInstalled: Set<String> = emptySet()): Map<String, String> {
        if (!isOwner) return mapOf("owner" to "Bouncer is not the device owner")
        val failures = mutableMapOf<String, String>()
        val supported = supported().toSet()
        // A forced DNS or VPN is pointless if she can change it, so those locks follow automatically.
        val forced = Hardening.forcedControls(policy)
        for (c in Controls.all) {
            if (c.key !in supported) continue
            val on = policy.controls[c.key] == true || c.key in forced
            val err = try { applyControl(c, on) } catch (e: Throwable) { e.message ?: e.javaClass.simpleName }
            if (err != null) failures[c.key] = err
        }
        failures += applyApps(policy, Hardening.pausedForWatcher(policy, watcherOn), parentInstalled)
        failures += applyPerApp(policy)
        applyDns(policy.dnsHost)?.let { failures[Controls.FAIL_DNS] = it }
        applyVpn(policy.vpnPackage, policy.vpnLockdown)?.let { failures[Controls.FAIL_VPN] = it }
        applyChrome(Hardening.chromeSettings(policy))?.let { failures[Controls.FAIL_CHROME] = it }
        applyUserControl(Hardening.protectedFromUserControl(policy))
        if (resetAccounts != null) applyResetAccounts(resetAccounts)?.let { failures[Controls.FAIL_RESET] = it }
        return failures
    }

    private val netPrefs by lazy { ctx.getSharedPreferences("net", Context.MODE_PRIVATE) }

    /** Forces Private DNS to [host], or hands control back when it's blank. Must not run on the main thread. */
    private fun applyDns(host: String): String? = try {
        val applied = netPrefs.getString("dns", "") ?: ""
        when {
            host == applied && (host.isBlank() || dpm.getGlobalPrivateDnsHost(admin) == host) -> null
            host.isBlank() -> { dpm.setGlobalPrivateDnsModeOpportunistic(admin); netPrefs.edit().putString("dns", "").apply(); null }
            else -> when (dpm.setGlobalPrivateDnsModeSpecifiedHost(admin, host)) {
                DevicePolicyManager.PRIVATE_DNS_SET_NO_ERROR -> { netPrefs.edit().putString("dns", host).apply(); null }
                DevicePolicyManager.PRIVATE_DNS_SET_ERROR_HOST_NOT_SERVING -> "$host didn't answer as a DNS server. Check the name, or the phone may be offline. Bouncer will retry."
                else -> "Android couldn't set the DNS server"
            }
        }
    } catch (e: Throwable) { Log.w("Enforcer", "dns", e); e.message ?: "Couldn't set DNS" }

    /** Keeps [pkg] connected as a VPN. Bouncer itself is exempt from lockdown so it can always sync. */
    private fun applyVpn(pkg: String, lockdown: Boolean): String? = try {
        val current = dpm.getAlwaysOnVpnPackage(admin).orEmpty()
        when {
            pkg.isBlank() -> { if (current.isNotEmpty()) dpm.setAlwaysOnVpnPackage(admin, null, false); null }
            current == pkg && dpm.isAlwaysOnVpnLockdownEnabled(admin) == lockdown -> null
            else -> { dpm.setAlwaysOnVpnPackage(admin, pkg, lockdown, setOf(ctx.packageName, "com.google.android.gms")); null }
        }
    } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
        "The VPN app isn't installed on the phone"
    } catch (_: UnsupportedOperationException) {
        "That app doesn't support always-on VPN"
    } catch (e: Throwable) { Log.w("Enforcer", "vpn", e); e.message ?: "Couldn't set the VPN" }

    /**
     * Sends Chrome its enterprise policies as app restrictions. Chrome reads them live, and chrome://policy
     * on the phone shows what it received. A policy Chrome's version doesn't know is ignored by Chrome.
     */
    private fun applyChrome(settings: Map<String, Any>): String? = try {
        val wanted = Bundle()
        for ((name, v) in settings) when (v) {
            is Boolean -> wanted.putBoolean(name, v)
            is Number -> wanted.putInt(name, v.toInt())
            is String -> if (v.isNotBlank()) wanted.putString(name, v)
            is List<*> -> v.map { it.toString().trim() }.filter { it.isNotEmpty() }.takeIf { it.isNotEmpty() }?.let { wanted.putStringArray(name, it.toTypedArray()) }
        }
        if (describe(dpm.getApplicationRestrictions(admin, CHROME)) != describe(wanted)) dpm.setApplicationRestrictions(admin, CHROME, wanted)
        null
    } catch (e: Throwable) { Log.w("Enforcer", "chrome", e); e.message ?: "Couldn't send Chrome its settings" }

    /** Apps she can't force stop or wipe from Settings, on top of Bouncer itself. */
    private fun applyUserControl(pkgs: List<String>) {
        if (Build.VERSION.SDK_INT < 30) return
        runCatching {
            val want = pkgs.filter { scanner.isInstalled(it) }
            if (dpm.getUserControlDisabledPackages(admin).toSet() != want.toSet()) dpm.setUserControlDisabledPackages(admin, want)
        }.onFailure { Log.w("Enforcer", "user control", it) }
    }

    /**
     * Decides who may set the phone up again after a wipe from the recovery menu, which no lock can prevent.
     * With parents' Google accounts listed, the wiped phone stays stuck at setup until one of them signs in.
     */
    private fun applyResetAccounts(ids: List<String>): String? {
        if (Build.VERSION.SDK_INT < 30) return if (ids.isEmpty()) null else "This phone's Android is too old for reset protection"
        return try {
            val want = ids.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
            val current = dpm.getFactoryResetProtectionPolicy(admin)
            val have = current?.takeIf { it.isFactoryResetProtectionEnabled }?.factoryResetProtectionAccounts.orEmpty()
            if (want.toSet() != have.toSet() || (want.isEmpty() && current != null)) {
                dpm.setFactoryResetProtectionPolicy(admin, if (want.isEmpty()) null else
                    android.app.admin.FactoryResetProtectionPolicy.Builder()
                        .setFactoryResetProtectionAccounts(want).setFactoryResetProtectionEnabled(true).build())
                // Google's services keep their own copy of the list and need telling that it changed.
                ctx.sendBroadcast(android.content.Intent("com.google.android.gms.auth.FRP_CONFIG_CHANGED")
                    .setPackage("com.google.android.gms").addFlags(0x01000000)) // FLAG_RECEIVER_INCLUDE_BACKGROUND, not in the public SDK
            }
            null
        } catch (_: UnsupportedOperationException) {
            if (ids.isEmpty()) null else "This phone doesn't support reset protection"
        } catch (e: Throwable) { Log.w("Enforcer", "frp", e); e.message ?: "Couldn't set reset protection" }
    }

    /** A bundle's contents as text, so two can be compared. */
    @Suppress("DEPRECATION")
    private fun describe(b: Bundle) = b.keySet().sorted().joinToString("\n") { k ->
        val v = b.get(k)
        "$k=" + if (v is Array<*>) v.joinToString("\u0001") else v.toString()
    }

    private fun applyControl(c: Control, on: Boolean): String? = when (c.kind) {
        ControlKind.USER_RESTRICTION -> {
            val name = Controls.restrictionName(c.key)
            if (on) dpm.addUserRestriction(admin, name) else dpm.clearUserRestriction(admin, name); null
        }
        ControlKind.DPM -> when (c.key) {
            Controls.CAMERA -> { dpm.setCameraDisabled(admin, on); null }
            Controls.SCREEN_CAPTURE -> { dpm.setScreenCaptureDisabled(admin, on); null }
            Controls.STATUS_BAR_DPM -> if (dpm.setStatusBarDisabled(admin, on)) null else "Android refused (another lock may be active)"
            Controls.AUTO_TIME -> { if (Build.VERSION.SDK_INT >= 30) dpm.setAutoTimeEnabled(admin, on); null }
            Controls.HOME_MODE -> null // applied in applyApps, which knows the allowed apps
            Controls.GUARD_FAILSAFE -> null // applied in applyApps, which knows whether the service is on
            else -> "Unknown control"
        }
    }

    /** Per-app permissions, uninstall protection and the mobile data block. */
    private fun applyPerApp(policy: Policy): Map<String, String> {
        val failures = mutableMapOf<String, String>()
        val prefs = ctx.getSharedPreferences("apps", Context.MODE_PRIVATE)
        try {
            // Entries are "package|PERMISSION|state". Only changes are sent to Android.
            val want = policy.appPermissions.flatMap { (pkg, perms) -> perms.map { (perm, state) -> Triple(pkg, perm, state) } }
                .filter { it.first != ctx.packageName && scanner.isInstalled(it.first) }
            val before = prefs.getStringSet("perms", emptySet())!!.toSet()
            val done = mutableSetOf<String>()
            for ((pkg, perm, state) in want) {
                val key = "$pkg|$perm|$state"
                if (key in before) { done += key; continue }
                val grant = if (state == io.github.mrmcyeet.bouncer.core.PermState.GRANT) DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED else DevicePolicyManager.PERMISSION_GRANT_STATE_DENIED
                if (runCatching { dpm.setPermissionGrantState(admin, pkg, AppScanner.PERM_PREFIX + perm, grant) }.getOrDefault(false)) done += key
                else failures["perm:$pkg"] = "Android wouldn't set the $perm permission"
            }
            // Anything a parent set earlier and has now handed back to her.
            val still = want.map { "${it.first}|${it.second}" }.toSet()
            for (old in before) {
                val (pkg, perm) = old.split('|').let { (it.getOrNull(0) ?: continue) to (it.getOrNull(1) ?: continue) }
                if ("$pkg|$perm" !in still) runCatching { dpm.setPermissionGrantState(admin, pkg, AppScanner.PERM_PREFIX + perm, DevicePolicyManager.PERMISSION_GRANT_STATE_DEFAULT) }
            }
            if (done != before) prefs.edit().putStringSet("perms", done).apply()
        } catch (e: Throwable) { Log.w("Enforcer", "permissions", e); failures["apps.permissions"] = e.message ?: "Couldn't set app permissions" }
        try {
            val want = policy.uninstallBlocked.filter { scanner.isInstalled(it) }.toSet()
            val before = prefs.getStringSet("ublock", emptySet())!!.toSet()
            for (pkg in want - before) dpm.setUninstallBlocked(admin, pkg, true)
            for (pkg in before - want) runCatching { dpm.setUninstallBlocked(admin, pkg, false) }
            if (want != before) prefs.edit().putStringSet("ublock", want).apply()
        } catch (e: Throwable) { Log.w("Enforcer", "uninstall block", e); failures["apps.uninstallBlocked"] = e.message ?: "Couldn't protect apps from uninstalling" }
        try {
            val want = policy.noMobileData.filter { scanner.isInstalled(it) }.toSet()
            val before = prefs.getStringSet("nodata", emptySet())!!.toSet()
            if (want != before) {
                val refused = dpm.setMeteredDataDisabledPackages(admin, want.toList())
                refused.forEach { failures["data:$it"] = "Android won't block mobile data for this app" }
                prefs.edit().putStringSet("nodata", want).apply()
            }
        } catch (e: Throwable) { Log.w("Enforcer", "metered", e); failures["apps.noMobileData"] = e.message ?: "Couldn't block mobile data for apps" }
        return failures
    }

    /** Pauses every app she may not use; un-pauses the rest. */
    private fun applyApps(policy: Policy, guardPaused: Set<String> = emptySet(), parentInstalled: Set<String> = emptySet()): Map<String, String> {
        val essential = scanner.essential()
        val failures = mutableMapOf<String, String>()
        // Disabled apps first: hiding one takes it out of the list of apps she could open.
        try {
            val prefs = ctx.getSharedPreferences("apps", Context.MODE_PRIVATE)
            val before = prefs.getStringSet("disabled", emptySet())!!.toSet()
            val want = policy.apps.filterValues { it == AppState.DISABLED }.keys
                .filter { it !in essential && it != policy.vpnPackage && scanner.isInstalled(it, includeDisabled = true) }.toSet()
            val done = mutableSetOf<String>()
            for (pkg in want) {
                if (dpm.isApplicationHidden(admin, pkg) || dpm.setApplicationHidden(admin, pkg, true)) done += pkg
                else failures["app:$pkg"] = "Android won't hide this app"
            }
            for (pkg in before - want) runCatching { dpm.setApplicationHidden(admin, pkg, false) }
            if (done != before) prefs.edit().putStringSet("disabled", done).apply()
        } catch (e: Throwable) {
            Log.w("Enforcer", "disable failed", e)
            failures["apps.disable"] = e.message ?: "Couldn't disable apps"
        }
        val launchable = scanner.launchable()
        // The always-on VPN app has to be able to run, whatever the app list says.
        val vpn = policy.vpnPackage
        // A removed app that came back stays shut while it waits to be removed again. [guardPaused] apps are
        // allowed, but their rules can't be enforced right now, so they wait too.
        fun mayOpen(pkg: String) = (policy.apps[pkg] == AppState.ALLOWED || (pkg !in policy.apps && pkg in parentInstalled)) && policy.keepRemoved[pkg] != true && pkg !in guardPaused
        val blocked = launchable.filter { it !in essential && it != vpn && !mayOpen(it) }
        val allowed = launchable.filter { it in essential || it == vpn || mayOpen(it) }
        try {
            val toSuspend = blocked.filter { !isSuspended(it) }
            if (toSuspend.isNotEmpty()) {
                val failed = dpm.setPackagesSuspended(admin, toSuspend.toTypedArray(), true)
                failed.forEach { failures["app:$it"] = "Android won't pause this app" }
            }
            val toResume = allowed.filter { isSuspended(it) }
            if (toResume.isNotEmpty()) dpm.setPackagesSuspended(admin, toResume.toTypedArray(), false)
        } catch (e: Throwable) {
            Log.w("Enforcer", "suspend failed", e)
            failures["apps"] = e.message ?: "Couldn't pause apps"
        }
        try {
            applyHomeMode(policy.controls[Controls.HOME_MODE] == true, allowed.toSet() + essential)
        } catch (e: Throwable) {
            Log.w("Enforcer", "home mode failed", e)
            failures[Controls.HOME_MODE] = e.message ?: "Couldn't switch home screen"
        }
        return failures
    }

    /**
     * Bouncer home screen mode (Android "lock task" mode). Notifications stay, quick settings go,
     * and only allowlisted apps can start, so allowed apps can't open other apps.
     */
    private fun applyHomeMode(on: Boolean, allowed: Set<String>) {
        val home = android.content.ComponentName(ctx, HomeActivity::class.java)
        val pm = ctx.packageManager
        if (on) {
            pm.setComponentEnabledSetting(home, android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED, android.content.pm.PackageManager.DONT_KILL_APP)
            val filter = android.content.IntentFilter(android.content.Intent.ACTION_MAIN).apply {
                addCategory(android.content.Intent.CATEGORY_HOME); addCategory(android.content.Intent.CATEGORY_DEFAULT)
            }
            dpm.addPersistentPreferredActivity(admin, filter, home)
            dpm.setLockTaskPackages(admin, (allowed + ctx.packageName + LOCK_TASK_HELPERS).toTypedArray())
            dpm.setLockTaskFeatures(admin,
                DevicePolicyManager.LOCK_TASK_FEATURE_HOME or
                    DevicePolicyManager.LOCK_TASK_FEATURE_NOTIFICATIONS or
                    DevicePolicyManager.LOCK_TASK_FEATURE_SYSTEM_INFO or
                    DevicePolicyManager.LOCK_TASK_FEATURE_GLOBAL_ACTIONS or
                    DevicePolicyManager.LOCK_TASK_FEATURE_KEYGUARD)
            HomeActivity.refresh()
        } else {
            dpm.clearPackagePersistentPreferredActivities(admin, ctx.packageName)
            dpm.setLockTaskPackages(admin, emptyArray()) // ends lock task for everyone
            pm.setComponentEnabledSetting(home, android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED, android.content.pm.PackageManager.DONT_KILL_APP)
        }
    }

    /**
     * Pauses an app the moment it lands on the phone, unless a parent has already allowed it. The full
     * [apply] follows a little later; this closes the gap in which a fresh install could be opened.
     */
    fun pauseNewApp(policy: Policy, pkg: String, parentInstalled: Set<String> = emptySet()) {
        if (!isOwner || pkg == policy.vpnPackage || policy.apps[pkg] == AppState.ALLOWED || pkg in parentInstalled) return
        if (pkg in scanner.essential() || pkg !in scanner.launchable()) return
        runCatching { dpm.setPackagesSuspended(admin, arrayOf(pkg), true) }.onFailure { Log.w("Enforcer", "pause new app", it) }
    }

    /** Puts back the locks [liftUninstallLocks] took off, without waiting for a full apply. */
    fun restoreUninstallLocks(policy: Policy) {
        for (key in listOf("no_uninstall_apps", "no_control_apps")) {
            if (policy.controls[key] == true) runCatching { dpm.addUserRestriction(admin, key) }
        }
    }

    private fun isSuspended(pkg: String) = try { dpm.isPackageSuspended(admin, pkg) } catch (_: Throwable) { false }

    /** Undoes everything. Used right before leaving management. */
    fun releaseAll() {
        runCatching { applyDns("") }
        runCatching { applyVpn("", false) }
        runCatching { applyChrome(emptyMap()) }
        runCatching { applyUserControl(emptyList()) }
        runCatching { applyResetAccounts(emptyList()) }
        runCatching { applyHomeMode(false, emptySet()) }
        runCatching { applyPerApp(Policy()) }
        runCatching {
            val prefs = ctx.getSharedPreferences("apps", Context.MODE_PRIVATE)
            prefs.getStringSet("disabled", emptySet())!!.forEach { runCatching { dpm.setApplicationHidden(admin, it, false) } }
            prefs.edit().remove("disabled").apply()
        }
        for (c in Controls.all) runCatching { applyControl(c, false) }
        runCatching {
            val all = scanner.launchable().filter { isSuspended(it) }
            if (all.isNotEmpty()) dpm.setPackagesSuspended(admin, all.toTypedArray(), false)
        }
    }

    /** Brings back a built-in app that was removed for this user. */
    fun restoreSystemApp(pkg: String) {
        runCatching { dpm.enableSystemApp(admin, pkg) }
        if (scanner.isRemovedSystem(pkg)) dpm.installExistingPackage(admin, pkg)
    }

    /**
     * Android refuses every uninstall, even the device owner's, while the "uninstalling apps" or
     * "disable, force stop, clear data" locks are on. Lift them for a moment; the next apply puts them back.
     */
    fun liftUninstallLocks(pkg: String) {
        for (r in listOf("no_uninstall_apps", "no_control_apps")) runCatching { dpm.clearUserRestriction(admin, r) }
        runCatching { dpm.setUninstallBlocked(admin, pkg, false) }
        ctx.getSharedPreferences("apps", Context.MODE_PRIVATE).let { p -> p.edit().putStringSet("ublock", p.getStringSet("ublock", emptySet())!! - pkg).apply() }
    }

    fun lockNow() = dpm.lockNow()
    fun reboot() = dpm.reboot(admin)

    @Suppress("DEPRECATION")
    fun leaveManagement() = dpm.clearDeviceOwnerApp(ctx.packageName)
}
