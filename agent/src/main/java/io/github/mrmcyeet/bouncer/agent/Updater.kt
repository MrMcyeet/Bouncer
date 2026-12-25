package io.github.mrmcyeet.bouncer.agent

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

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

    private fun download(ctx: Context, url: String, name: String, onPercent: (Int) -> Unit = {}): File {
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
        val total = conn.contentLengthLong
        conn.inputStream.use { input ->
            file.outputStream().use { out ->
                val buf = ByteArray(64 * 1024)
                var done = 0L
                while (true) {
                    val n = input.read(buf); if (n < 0) break
                    out.write(buf, 0, n); done += n
                    if (done > MAX_APK_BYTES) error("That file is too big")
                    if (total > 0) onPercent((done * 100 / total).toInt())
                }
            }
        }
        return file
    }

    private fun archiveInfo(ctx: Context, file: File): PackageInfo =
        ctx.packageManager.getPackageArchiveInfo(file.path, PackageManager.PackageInfoFlags.of(0))
            ?: error("That isn't an Android app (APK) file")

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
    suspend fun installFromUrl(ctx: Context, url: String, commandId: String, onPercent: (Int) -> Unit = {}): Pair<String, String> = withContext(Dispatchers.IO) {
        installApk(ctx, download(ctx, url, "install-$commandId.apk", onPercent), commandId)
    }

    /** Same, for a file a parent sent from their own phone ("file:<id>:<parts>"). The parts are deleted afterwards. */
    suspend fun installFromUpload(ctx: Context, repo: io.github.mrmcyeet.bouncer.core.DeviceRepository, ref: String, commandId: String, onPercent: (Int) -> Unit = {}): Pair<String, String> = withContext(Dispatchers.IO) {
        val bits = ref.split(':')
        val id = bits.getOrNull(1)?.takeIf { it.isNotBlank() } ?: error("Bad file reference")
        val parts = bits.getOrNull(2)?.toIntOrNull()?.takeIf { it in 1..1000 } ?: error("Bad file reference")
        val file = File(ctx.cacheDir, "install-$commandId.apk")
        try {
            file.outputStream().use { out ->
                for (n in 0 until parts) {
                    out.write(repo.filePart(id, n))
                    onPercent((n + 1) * 100 / parts)
                }
            }
            installApk(ctx, file, commandId)
        } finally {
            repo.deleteFile(id, parts)
            // installApk removes the file once Android has it; this covers failures before that.
            runCatching { file.delete() }
        }
    }

    private fun installApk(ctx: Context, file: File, commandId: String): Pair<String, String> {
        val info = archiveInfo(ctx, file)
        if (info.packageName == ctx.packageName) error("Use \"Update Bouncer\" for Bouncer itself")
        val label = info.applicationInfo?.let { ai ->
            ai.sourceDir = file.path; ai.publicSourceDir = file.path
            runCatching { ctx.packageManager.getApplicationLabel(ai).toString() }.getOrNull()
        } ?: info.packageName
        install(ctx, file, info.packageName, label, commandId)
        return info.packageName to label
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

    /**
     * [builtIn] apps need Android's "delete system app" mode, which removes the app for this user and leaves
     * the factory copy alone. It's what `pm uninstall --user 0` (and debloat tools) use; a plain uninstall of a
     * built-in app ends in DELETE_FAILED_INTERNAL_ERROR. The call that takes this mode only became an official
     * API in Android 15, so on older phones it may not be reachable and we fall back to the plain one.
     */
    fun uninstall(ctx: Context, pkg: String, label: String = pkg, commandId: String? = null, builtIn: Boolean = false) {
        Log.i(TAG, "uninstalling $pkg builtIn=$builtIn")
        val installer = ctx.packageManager.packageInstaller
        val sender = callback(ctx, "uninstall", pkg, label, commandId).intentSender
        if (builtIn) {
            try {
                installer.uninstall(android.content.pm.VersionedPackage(pkg, PackageManager.VERSION_CODE_HIGHEST), DELETE_SYSTEM_APP, sender)
                return
            } catch (e: Throwable) { // NoSuchMethodError on phones where it's still a private call
                Log.w(TAG, "system-app uninstall mode unavailable", e)
            }
        }
        installer.uninstall(pkg, sender)
    }

    private val waiting = ConcurrentHashMap<String, CompletableDeferred<String?>>()

    /** Same as [uninstall], but waits for Android's answer: null when the app is gone, otherwise why it isn't. */
    suspend fun uninstallAndWait(ctx: Context, pkg: String, label: String = pkg, commandId: String? = null, builtIn: Boolean = false): String? {
        val answer = CompletableDeferred<String?>()
        waiting[pkg] = answer
        return try {
            uninstall(ctx, pkg, label, commandId, builtIn)
            withTimeoutOrNull(30_000) { arrayOf(answer.await()) }.let { if (it == null) "Android didn't answer" else it[0] }
        } finally { waiting.remove(pkg, answer) }
    }

    /** [InstallResultReceiver] got the answer for an uninstall. */
    fun uninstallEnded(pkg: String, problem: String?) { waiting[pkg]?.complete(problem) }

    private const val DELETE_SYSTEM_APP = 0x4 // PackageManager.DELETE_SYSTEM_APP, not in the public SDK
}
