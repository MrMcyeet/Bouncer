package io.github.mrmcyeet.bouncer.agent

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.provider.Telephony
import android.telecom.TelecomManager
import android.util.Base64
import io.github.mrmcyeet.bouncer.core.AppInfo
import io.github.mrmcyeet.bouncer.core.AppScreen
import io.github.mrmcyeet.bouncer.core.KeptRemoved
import java.io.ByteArrayOutputStream

/** Finds the apps she can open, and which of them must never be paused. */
class AppScanner(private val ctx: Context) {
    companion object { const val PERM_PREFIX = "android.permission." }

    private val pm = ctx.packageManager

    /** Packages that show up in the app drawer. */
    fun launchable(): Set<String> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DISABLED_COMPONENTS.toLong()))
            .map { it.activityInfo.packageName }.toSet()
    }

    /** Things the phone needs to work, or that would lock her out of calling for help. */
    fun essential(): Set<String> {
        val set = mutableSetOf(
            ctx.packageName,
            "com.android.settings",
            "com.android.systemui",
            "com.google.android.gms",
            "com.google.android.permissioncontroller",
            "com.android.permissioncontroller",
            "com.google.android.packageinstaller",
            "com.android.packageinstaller",
            "com.android.emergency",
            "com.google.android.apps.safetyhub",
            "com.samsung.android.emergency",
        )
        // Home screens and the phone app (so emergency calls always work), but only the ones that came with the
        // phone. An app from the Play Store can also call itself a home screen or a dialer, and must still
        // wait for a parent like any other install.
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        pm.queryIntentActivities(home, PackageManager.ResolveInfoFlags.of(0)).forEach { set += it.activityInfo.packageName }
        runCatching { ctx.getSystemService(TelecomManager::class.java).defaultDialerPackage }.getOrNull()?.let { set += it }
        runCatching { ctx.getSystemService(TelecomManager::class.java).systemDialerPackage }.getOrNull()?.let { set += it }
        set.retainAll { it == ctx.packageName || isSystem(it) }
        return set
    }

    fun defaultSms(): String? = runCatching { Telephony.Sms.getDefaultSmsPackage(ctx) }.getOrNull()

    fun info(pkg: String, essential: Boolean): AppInfo? = try {
        // Also finds apps Bouncer has disabled (Android treats those like uninstalled ones).
        val pi = pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of((PackageManager.MATCH_UNINSTALLED_PACKAGES or PackageManager.GET_PERMISSIONS).toLong()))
        val ai = pi.applicationInfo ?: return null
        val system = (ai.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0
        val removed = (ai.flags and ApplicationInfo.FLAG_INSTALLED) == 0 // gone for this user, not just disabled
        if (removed && !system) return null
        AppInfo(
            removed = removed,
            permissions = if (removed) emptyMap() else sensitivePermissions(pi),
            label = pm.getApplicationLabel(ai).toString(),
            system = (ai.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP)) != 0,
            versionName = pi.versionName ?: "",
            installedAt = pi.firstInstallTime,
            essential = essential,
            vpn = pkg in vpnApps(),
        )
    } catch (_: PackageManager.NameNotFoundException) { null }

    private val dangerous = HashMap<String, Boolean>()

    /** The app's runtime ("dangerous") Android permissions -> granted right now. Keys drop the "android.permission." prefix. */
    private fun sensitivePermissions(pi: android.content.pm.PackageInfo): Map<String, Boolean> {
        val names = pi.requestedPermissions ?: return emptyMap()
        val flags = pi.requestedPermissionsFlags
        val out = sortedMapOf<String, Boolean>()
        for ((i, name) in names.withIndex()) {
            if (!name.startsWith(PERM_PREFIX)) continue
            val isDangerous = dangerous.getOrPut(name) {
                runCatching { pm.getPermissionInfo(name, 0).protection == android.content.pm.PermissionInfo.PROTECTION_DANGEROUS }.getOrDefault(false)
            }
            if (isDangerous) out[name.removePrefix(PERM_PREFIX)] = flags != null && (flags[i] and android.content.pm.PackageInfo.REQUESTED_PERMISSION_GRANTED) != 0
        }
        return out
    }

    /** Every screen the app declares. Shortcut names (aliases) are folded into the real screen behind them. */
    fun screens(pkg: String): List<AppScreen> {
        val flags = PackageManager.PackageInfoFlags.of((PackageManager.GET_ACTIVITIES or PackageManager.MATCH_DISABLED_COMPONENTS).toLong())
        val declared = pm.getPackageInfo(pkg, flags).activities.orEmpty()
        val launch = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(pkg)
        val main = pm.queryIntentActivities(launch, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DISABLED_COMPONENTS.toLong()))
            .map { it.activityInfo.targetActivity ?: it.activityInfo.name }.toSet()
        val appLabel = runCatching { pm.getApplicationLabel(pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))).toString() }.getOrDefault("")
        return declared.groupBy { it.targetActivity ?: it.name }.map { (cls, infos) ->
            val label = infos.firstNotNullOfOrNull { i -> runCatching { i.loadLabel(pm).toString() }.getOrNull()?.takeIf { it.isNotBlank() && it != appLabel && it != i.name } }
            AppScreen(cls, label.orEmpty().take(80), cls in main)
        }.sortedBy { it.cls }
    }

    /** Apps that declare a VPN service. */
    fun vpnApps(): Set<String> = runCatching {
        pm.queryIntentServices(Intent("android.net.VpnService"), PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DISABLED_COMPONENTS.toLong()))
            .map { it.serviceInfo.packageName }.toSet()
    }.getOrDefault(emptySet())

    /**
     * [includeDisabled] also counts apps Bouncer has disabled. It does not count built-in apps that were
     * removed for this user (for example with adb or a debloat tool): Android still knows those, but there
     * is nothing left to disable.
     */
    fun isInstalled(pkg: String, includeDisabled: Boolean = false): Boolean = try {
        if (!includeDisabled) { pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0)); true }
        else (pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(PackageManager.MATCH_UNINSTALLED_PACKAGES.toLong())).flags and ApplicationInfo.FLAG_INSTALLED) != 0
    } catch (_: PackageManager.NameNotFoundException) { false }

    /** A built-in app that was removed for this user and could be restored. */
    fun isRemovedSystem(pkg: String): Boolean = try {
        val f = pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(PackageManager.MATCH_UNINSTALLED_PACKAGES.toLong())).flags
        (f and ApplicationInfo.FLAG_SYSTEM) != 0 && (f and ApplicationInfo.FLAG_INSTALLED) == 0
    } catch (_: PackageManager.NameNotFoundException) { false }

    fun presence(pkg: String): KeptRemoved.Presence = when {
        isRemovedSystem(pkg) -> KeptRemoved.Presence.REMOVED
        isInstalled(pkg) && isSystem(pkg) -> KeptRemoved.Presence.INSTALLED
        else -> KeptRemoved.Presence.OTHER // not a built-in app, unknown here, or hidden by a parent
    }

    fun isSystem(pkg: String): Boolean = try {
        (pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0)).flags and ApplicationInfo.FLAG_SYSTEM) != 0
    } catch (_: PackageManager.NameNotFoundException) { false }

    /** App icon as a small Base64 PNG for the parent apps. */
    fun iconPng(pkg: String, sizePx: Int = 96): String? = try {
        val d = pm.getApplicationIcon(pkg)
        val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, sizePx, sizePx)
        d.draw(Canvas(bmp))
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    } catch (_: Throwable) { null }
}
