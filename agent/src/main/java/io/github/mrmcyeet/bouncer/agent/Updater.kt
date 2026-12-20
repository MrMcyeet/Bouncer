package io.github.mrmcyeet.bouncer.agent

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Silent installs and uninstalls, which only a device owner may do. */
object Updater {
    private const val TAG = "Updater"
    private const val MAX_APK_BYTES = 600L * 1024 * 1024

    /** [commandId] lets [InstallResultReceiver] report the real outcome back to the parents. */
    private fun callback(ctx: Context, action: String, pkg: String, label: String, commandId: String?): PendingIntent {
        val i = Intent(ctx, InstallResultReceiver::class.java).setAction(action)
            .putExtra("pkg", pkg).putExtra("label", label).putExtra("commandId", commandId)
        return PendingIntent.getBroadcast(ctx, (action + pkg + commandId).hashCode(), i, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun download(ctx: Context, url: String, name: String): File {
        require(url.startsWith("https://")) { "Only https links are allowed" }
        val file = File(ctx.cacheDir, name)
        var conn = URL(url).openConnection() as HttpURLConnection
        var redirects = 0
        while (conn.responseCode in 300..399 && redirects++ < 5) {
            val next = conn.getHeaderField("Location") ?: break
            conn.disconnect()
            require(next.startsWith("https://")) { "The link redirects to a non-https address" }
            conn = URL(next).openConnection() as HttpURLConnection
        }
        if (conn.responseCode != 200) error("Download failed (HTTP ${conn.responseCode})")
        if (conn.contentLengthLong > MAX_APK_BYTES) error("That file is too big")
        conn.inputStream.use { input -> file.outputStream().use { input.copyTo(it) } }
        return file
    }

    private fun archiveInfo(ctx: Context, file: File): PackageInfo =
        ctx.packageManager.getPackageArchiveInfo(file.path, PackageManager.PackageInfoFlags.of(0))
            ?: error("That link isn't an Android app (APK) file")

    /** Downloads a new Bouncer APK and installs it over this one. */
    suspend fun update(ctx: Context, url: String): String = withContext(Dispatchers.IO) {
        val file = download(ctx, url, "update.apk")
        val info = archiveInfo(ctx, file)
        if (info.packageName != ctx.packageName) error("That APK isn't Bouncer")
        val current = ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.PackageInfoFlags.of(0)).longVersionCode
        if (info.longVersionCode < current) error("That's an older version (${info.versionName})")
        install(ctx, file, ctx.packageName, "Bouncer", null)
        "Installing ${info.versionName}"
    }

    /**
     * Downloads any APK and installs it without asking on the phone.
     * Returns (package name, label). The final result arrives in [InstallResultReceiver].
     */
    suspend fun installFromUrl(ctx: Context, url: String, commandId: String): Pair<String, String> = withContext(Dispatchers.IO) {
        val file = download(ctx, url, "install-$commandId.apk")
        val info = archiveInfo(ctx, file)
        if (info.packageName == ctx.packageName) error("Use \"Update Bouncer\" for Bouncer itself")
        val label = info.applicationInfo?.let { ai ->
            ai.sourceDir = file.path; ai.publicSourceDir = file.path
            runCatching { ctx.packageManager.getApplicationLabel(ai).toString() }.getOrNull()
        } ?: info.packageName
        install(ctx, file, info.packageName, label, commandId)
        info.packageName to label
    }

    private fun install(ctx: Context, apk: File, pkg: String, label: String, commandId: String?) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(pkg) }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, apk.length()).use { out -> apk.inputStream().use { it.copyTo(out) }; session.fsync(out) }
            session.commit(callback(ctx, "install", pkg, label, commandId).intentSender)
        }
        apk.delete()
    }

    fun uninstall(ctx: Context, pkg: String, label: String = pkg, commandId: String? = null) {
        Log.i(TAG, "uninstalling $pkg")
        ctx.packageManager.packageInstaller.uninstall(pkg, callback(ctx, "uninstall", pkg, label, commandId).intentSender)
    }
}
