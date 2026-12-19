package io.github.mrmcyeet.bouncer.agent

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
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

    private fun callback(ctx: Context, action: String, pkg: String): PendingIntent {
        val i = Intent(ctx, InstallResultReceiver::class.java).setAction(action).putExtra("pkg", pkg)
        return PendingIntent.getBroadcast(ctx, (action + pkg).hashCode(), i, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    /** Downloads a new Bouncer APK and installs it over this one. */
    suspend fun update(ctx: Context, url: String): String = withContext(Dispatchers.IO) {
        require(url.startsWith("https://")) { "Only https links are allowed" }
        val file = File(ctx.cacheDir, "update.apk")
        var conn = URL(url).openConnection() as HttpURLConnection
        var redirects = 0
        while (conn.responseCode in 300..399 && redirects++ < 5) {
            val next = conn.getHeaderField("Location"); conn.disconnect()
            conn = URL(next).openConnection() as HttpURLConnection
        }
        if (conn.responseCode != 200) error("Download failed (HTTP ${conn.responseCode})")
        conn.inputStream.use { input -> file.outputStream().use { input.copyTo(it) } }
        val info = ctx.packageManager.getPackageArchiveInfo(file.path, PackageManager.PackageInfoFlags.of(0))
            ?: error("That file isn't an Android app")
        if (info.packageName != ctx.packageName) error("That APK isn't Bouncer")
        val current = ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.PackageInfoFlags.of(0)).longVersionCode
        if (info.longVersionCode < current) error("That's an older version (${info.versionName})")
        install(ctx, file, ctx.packageName)
        "Installing ${info.versionName}"
    }

    fun install(ctx: Context, apk: File, pkg: String) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setAppPackageName(pkg) }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, apk.length()).use { out -> apk.inputStream().use { it.copyTo(out) }; session.fsync(out) }
            session.commit(callback(ctx, "install", pkg).intentSender)
        }
    }

    fun uninstall(ctx: Context, pkg: String) {
        Log.i(TAG, "uninstalling $pkg")
        ctx.packageManager.packageInstaller.uninstall(pkg, callback(ctx, "uninstall", pkg).intentSender)
    }
}
