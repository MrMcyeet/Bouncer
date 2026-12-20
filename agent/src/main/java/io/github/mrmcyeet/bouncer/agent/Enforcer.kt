package io.github.mrmcyeet.bouncer.agent

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.os.Build
import android.util.Log
import io.github.mrmcyeet.bouncer.core.AppState
import io.github.mrmcyeet.bouncer.core.Control
import io.github.mrmcyeet.bouncer.core.ControlKind
import io.github.mrmcyeet.bouncer.core.Controls
import io.github.mrmcyeet.bouncer.core.Policy

/** Turns a [Policy] into actual Android settings. */
class Enforcer(private val ctx: Context) {
    private val dpm = ctx.getSystemService(DevicePolicyManager::class.java)
    private val admin = AdminReceiver.component(ctx)
    private val scanner = AppScanner(ctx)

    companion object {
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
    fun apply(policy: Policy): Map<String, String> {
        if (!isOwner) return mapOf("owner" to "Bouncer is not the device owner")
        val failures = mutableMapOf<String, String>()
        val supported = supported().toSet()
        for (c in Controls.all) {
            if (c.key !in supported) continue
            // A forced DNS or VPN is pointless if she can change it, so those locks follow automatically.
            val on = policy.controls[c.key] == true ||
                (c.key == Controls.LOCK_PRIVATE_DNS && policy.dnsHost.isNotBlank()) ||
                (c.key == Controls.LOCK_VPN && policy.vpnPackage.isNotBlank())
            val err = try { applyControl(c, on) } catch (e: Throwable) { e.message ?: e.javaClass.simpleName }
            if (err != null) failures[c.key] = err
        }
        failures += applyApps(policy)
        applyDns(policy.dnsHost)?.let { failures[Controls.FAIL_DNS] = it }
        applyVpn(policy.vpnPackage, policy.vpnLockdown)?.let { failures[Controls.FAIL_VPN] = it }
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

    private fun applyControl(c: Control, on: Boolean): String? = when (c.kind) {
        ControlKind.USER_RESTRICTION -> {
            if (on) dpm.addUserRestriction(admin, c.key) else dpm.clearUserRestriction(admin, c.key); null
        }
        ControlKind.DPM -> when (c.key) {
            Controls.CAMERA -> { dpm.setCameraDisabled(admin, on); null }
            Controls.SCREEN_CAPTURE -> { dpm.setScreenCaptureDisabled(admin, on); null }
            Controls.STATUS_BAR_DPM -> if (dpm.setStatusBarDisabled(admin, on)) null else "Android refused (another lock may be active)"
            Controls.AUTO_TIME -> { if (Build.VERSION.SDK_INT >= 30) dpm.setAutoTimeEnabled(admin, on); null }
            Controls.HOME_MODE -> null // applied in applyApps, which knows the allowed apps
            else -> "Unknown control"
        }
    }

    /** Pauses every app she may not use; un-pauses the rest. */
    private fun applyApps(policy: Policy): Map<String, String> {
        val launchable = scanner.launchable()
        val essential = scanner.essential()
        // The always-on VPN app follows its own switch, whatever the app list says: either fully usable,
        // or paused so she can't open it. Pausing only blocks its screens; Android still runs its VPN service.
        val vpn = policy.vpnPackage.ifBlank { null }
        fun isAllowed(pkg: String) = if (pkg == vpn) !policy.vpnHidden else pkg in essential || policy.apps[pkg] == AppState.ALLOWED
        val blocked = launchable.filter { !isAllowed(it) }
        val allowed = launchable.filter { isAllowed(it) }
        val failures = mutableMapOf<String, String>()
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
            applyHomeMode(policy.controls[Controls.HOME_MODE] == true, (allowed.toSet() + essential) - blocked.toSet())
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

    private fun isSuspended(pkg: String) = try { dpm.isPackageSuspended(admin, pkg) } catch (_: Throwable) { false }

    /** Undoes everything. Used right before leaving management. */
    fun releaseAll() {
        runCatching { applyDns("") }
        runCatching { applyVpn("", false) }
        runCatching { applyHomeMode(false, emptySet()) }
        for (c in Controls.all) runCatching { applyControl(c, false) }
        runCatching {
            val all = scanner.launchable().filter { isSuspended(it) }
            if (all.isNotEmpty()) dpm.setPackagesSuspended(admin, all.toTypedArray(), false)
        }
    }

    fun lockNow() = dpm.lockNow()
    fun reboot() = dpm.reboot(admin)

    @Suppress("DEPRECATION")
    fun leaveManagement() = dpm.clearDeviceOwnerApp(ctx.packageName)
}
