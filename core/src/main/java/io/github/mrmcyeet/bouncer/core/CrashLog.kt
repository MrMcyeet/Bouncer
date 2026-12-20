package io.github.mrmcyeet.bouncer.core

import android.content.Context
import android.util.Log
import java.io.File
import java.util.Date

/** Remembers the last error that closed (or nearly closed) the app, so it can be shown and reported. */
object CrashLog {
    private var file: File? = null

    fun install(ctx: Context) {
        file = File(ctx.filesDir, "last_crash.txt")
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            record(e)
            previous?.uncaughtException(t, e)
        }
    }

    fun record(e: Throwable) {
        Log.e("Bouncer", "error", e)
        runCatching { file?.writeText(Date().toString() + "\n" + Log.getStackTraceString(e).take(6000)) }
    }

    fun read(): String? = runCatching { file?.takeIf { it.exists() }?.readText()?.takeIf { it.isNotBlank() } }.getOrNull()

    fun clear() { runCatching { file?.delete() } }
}
