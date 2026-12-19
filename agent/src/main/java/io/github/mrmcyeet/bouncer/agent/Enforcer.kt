package io.github.mrmcyeet.bouncer.agent

import android.app.admin.DevicePolicyManager
import android.content.Context
import android.os.Build
import android.util.Log
import io.github.mrmcyeet.bouncer.agent.knox.KnoxBridge
import io.github.mrmcyeet.bouncer.core.AppState
import io.github.mrmcyeet.bouncer.core.Control
import io.github.mrmcyeet.bouncer.core.ControlKind
import io.github.mrmcyeet.bouncer.core.Controls
import io.github.mrmcyeet.bouncer.core.Policy

/** Turns a [Policy] into actual Android / Knox settings. */
class Enforcer(private val ctx: Context) {
    private val dpm = ctx.getSystemService(DevicePolicyManager::class.java)
    private val admin = AdminReceiver.component(ctx)
    private val scanner = AppScanner(ctx)

    val isOwner: Boolean get() = dpm.isDeviceOwnerApp(ctx.packageName)

    fun canDisableStatusBar(): Boolean = isOwner

    /** Controls this phone supports, so the parent apps only show what works here. */
    fun supported(): List<String> = Controls.all.filter { c ->
        when (c.kind) {
            ControlKind.USER_RESTRICTION, ControlKind.DPM -> Build.VERSION.SDK_INT >= c.minSdk
            ControlKind.KNOX -> KnoxBridge.available && KnoxBridge.supports(c)
        }
    }.map { it.key }

    /**
     * Applies every control and app rule. Returns control key -> reason for anything that failed.
     * [knoxActive] says whether Knox calls are worth attempting.
     */
    fun apply(policy: Policy, knoxActive: Boolean): Map<String, String> {
        if (!isOwner) return mapOf("owner" to "Bouncer is not the device owner")
        val failures = mutableMapOf<String, String>()
        val supported = supported().toSet()
        for (c in Controls.all) {
            if (c.key !in supported) continue
            val on = policy.controls[c.key] == true
            val err = try { applyControl(c, on, knoxActive) } catch (e: Throwable) { e.message ?: e.javaClass.simpleName }
            if (err != null) failures[c.key] = err
        }
        failures += applyApps(policy)
        return failures
    }

    private fun applyControl(c: Control, on: Boolean, knoxActive: Boolean): String? = when (c.kind) {
        ControlKind.USER_RESTRICTION -> {
            if (on) dpm.addUserRestriction(admin, c.key) else dpm.clearUserRestriction(admin, c.key); null
        }
        ControlKind.DPM -> when (c.key) {
            Controls.CAMERA -> { dpm.setCameraDisabled(admin, on); null }
            Controls.SCREEN_CAPTURE -> { dpm.setScreenCaptureDisabled(admin, on); null }
            Controls.STATUS_BAR_DPM -> if (dpm.setStatusBarDisabled(admin, on)) null else "Android refused (another lock may be active)"
            Controls.AUTO_TIME -> { if (Build.VERSION.SDK_INT >= 30) dpm.setAutoTimeEnabled(admin, on); null }
            else -> "Unknown control"
        }
        ControlKind.KNOX -> if (!knoxActive) { if (on) "Waiting for Knox license" else null } else KnoxBridge.apply(ctx, c, on)
    }

    /** Pauses every app she may not use; un-pauses the rest. */
    private fun applyApps(policy: Policy): Map<String, String> {
        val launchable = scanner.launchable()
        val essential = scanner.essential()
        val blocked = launchable.filter { it !in essential && policy.apps[it] != AppState.ALLOWED }
        val allowed = launchable.filter { it in essential || policy.apps[it] == AppState.ALLOWED }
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
        return failures
    }

    private fun isSuspended(pkg: String) = try { dpm.isPackageSuspended(admin, pkg) } catch (_: Throwable) { false }

    /** Undoes everything. Used right before leaving management. */
    fun releaseAll() {
        for (c in Controls.all) runCatching { applyControl(c, false, KnoxBridge.available) }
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
