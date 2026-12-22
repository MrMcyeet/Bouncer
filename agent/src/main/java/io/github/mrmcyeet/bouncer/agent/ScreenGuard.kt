package io.github.mrmcyeet.bouncer.agent

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast

/**
 * Closes the screens a parent has blocked inside an app (see [Agent.isBlockedScreen]) by pressing Back as
 * soon as one opens, and Home if Back doesn't get out of it. Android tells the accessibility service the
 * class name of each screen as it comes to the front, so nothing on the screen itself is read.
 */
class ScreenGuard(private val service: AccessibilityService) {
    private val handler = Handler(Looper.getMainLooper())
    /** Package -> the screen it last had in front. */
    private val front = HashMap<String, String>()
    /** "package/class" -> whether the app really declares that screen (dialogs report widget classes). */
    private val declared = HashMap<String, Boolean>()
    private var lastAct = 0L
    private var lastToast = 0L
    private var tries = 0

    /** Returns true when [event] came from a blocked screen, which is now being closed. */
    fun handle(event: AccessibilityEvent, pkg: String): Boolean {
        val opened = if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) event.className?.toString().orEmpty() else ""
        val newScreen = opened.isNotEmpty() && isScreen(pkg, opened)
        if (newScreen) {
            front[pkg] = opened
            Agent.onScreenSeen(pkg, opened)
        }
        val cls = front[pkg] ?: return false
        if (!Agent.isBlockedScreen(pkg, cls)) {
            if (newScreen) tries = 0
            return false
        }
        // A new screen is acted on at once. Other events only matter while the app is really in front.
        if (newScreen) leave(pkg, 300) else if (inFront(pkg)) leave(pkg, RECHECK_MS)
        return true
    }

    private fun leave(pkg: String, minGapMs: Long) {
        val now = SystemClock.uptimeMillis()
        if (now - lastAct < minGapMs) return
        if (now - lastAct > 5000) tries = 0
        lastAct = now
        tries++
        service.performGlobalAction(if (tries > MAX_BACKS) AccessibilityService.GLOBAL_ACTION_HOME else AccessibilityService.GLOBAL_ACTION_BACK)
        if (now - lastToast > 4000) {
            lastToast = now
            runCatching { Toast.makeText(service, "Bouncer: this screen is blocked", Toast.LENGTH_SHORT).show() }
        }
        // Back may only have moved within the blocked screen (a settings sub-page), so look again.
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({
            val cls = front[pkg]
            if (cls != null && Agent.isBlockedScreen(pkg, cls) && inFront(pkg)) leave(pkg, 0)
        }, RECHECK_MS)
    }

    private fun inFront(pkg: String) = runCatching { service.rootInActiveWindow?.packageName?.toString() == pkg }.getOrDefault(false)

    private fun isScreen(pkg: String, cls: String) = declared.getOrPut("$pkg/$cls") {
        runCatching {
            service.packageManager.getActivityInfo(ComponentName(pkg, cls), PackageManager.ComponentInfoFlags.of(PackageManager.MATCH_DISABLED_COMPONENTS.toLong()))
        }.isSuccess
    }

    /** An app may have been updated: forget what was known about its screens. */
    fun reset() { handler.post { declared.clear() } }

    fun stop() = handler.removeCallbacksAndMessages(null)

    private companion object {
        const val RECHECK_MS = 800L
        const val MAX_BACKS = 3
    }
}
