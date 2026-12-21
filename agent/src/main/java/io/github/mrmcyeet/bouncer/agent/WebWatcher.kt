package io.github.mrmcyeet.bouncer.agent

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Keeps the web-activity log the parents can see. It watches the browser, reads the address bar and
 * page title when a page settles, and hands each page to [Agent] (which only keeps it when the parent
 * has the log switched on). It also pulls a tapped link out of an in-app "custom tab" and reopens it
 * in the normal browser, so links open in the real browser instead of a stripped-down window.
 *
 * A device owner can't switch an accessibility service on by itself, so this is enabled once by hand
 * during setup. Bouncer shows in the parent app whether the log is active.
 */
class WebWatcher : AccessibilityService() {

    // Chromium-based browsers (Cromite and the common ones) expose the address in an editable "url_bar".
    // Not shown anywhere in the UI, by request.
    private val urlBarIds = listOf(
        "url_bar", "location_bar_edit_text", "search_box_text", "omnibox_text",
    )

    private var lastHost = ""
    private var lastUrl = ""
    private var lastAt = 0L
    private var lastCustomTabReopen = 0L

    override fun onServiceConnected() {
        Agent.init(applicationContext)
        Agent.onWebWatcherState(true)
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        Agent.onWebWatcherState(false)
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val pkg = event.packageName?.toString() ?: return
        if (pkg !in BROWSERS) return
        val root = runCatching { rootInActiveWindow }.getOrNull() ?: return
        try {
            // An in-app custom tab: lift the link out into the normal browser.
            if (isCustomTab(event, root, pkg)) {
                val url = readUrl(root, pkg)
                if (url != null) reopenInBrowser(pkg, url)
                return
            }
            val url = readUrl(root, pkg) ?: return
            val host = hostOf(url) ?: return
            val now = System.currentTimeMillis()
            // One record per page: ignore the same address, and anything within a couple of seconds.
            if (url == lastUrl) return
            if (host == lastHost && now - lastAt < 2000) return
            lastUrl = url; lastHost = host; lastAt = now
            val title = (event.text.joinToString(" ").takeIf { it.isNotBlank() }
                ?: root.paneTitle?.toString().orEmpty()).trim().take(300)
            Agent.logBrowsing(host, url, title)
        } catch (e: Throwable) {
            Log.w(TAG, "event", e)
        } finally {
            runCatching { root.recycle() }
        }
    }

    /** Finds the address-bar text, or null when the browser isn't showing one (e.g. a menu is open). */
    private fun readUrl(root: AccessibilityNodeInfo, pkg: String): String? {
        for (id in urlBarIds) {
            // The view id is namespaced by the browser's own package.
            val nodes = runCatching { root.findAccessibilityNodeInfosByViewId("$pkg:id/$id") }.getOrNull()
            val hit = nodes?.firstOrNull { !it.text.isNullOrBlank() }
            val text = hit?.text?.toString()
            nodes?.forEach { runCatching { it.recycle() } }
            if (!text.isNullOrBlank()) return normalize(text)
        }
        // Fall back to scanning editable nodes for something that looks like an address.
        return normalize(scanForUrl(root, 0))
    }

    private fun scanForUrl(node: AccessibilityNodeInfo?, depth: Int): String? {
        if (node == null || depth > 25) return null
        if (node.isEditable || node.className?.contains("EditText") == true) {
            val t = node.text?.toString()
            if (!t.isNullOrBlank() && looksLikeUrl(t)) return t
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = scanForUrl(child, depth + 1)
            runCatching { child.recycle() }
            if (found != null) return found
        }
        return null
    }

    private fun isCustomTab(event: AccessibilityEvent, root: AccessibilityNodeInfo, pkg: String): Boolean {
        val cls = event.className?.toString().orEmpty()
        if (cls.contains("CustomTab", ignoreCase = true)) return true
        // Custom tabs show the host app's own close (X) button with this id.
        val x = runCatching { root.findAccessibilityNodeInfosByViewId("$pkg:id/close_button") }.getOrNull()
        val present = !x.isNullOrEmpty()
        x?.forEach { runCatching { it.recycle() } }
        return present
    }

    private fun reopenInBrowser(browserPkg: String, url: String) {
        val now = System.currentTimeMillis()
        if (now - lastCustomTabReopen < 1500) return
        lastCustomTabReopen = now
        val uri = runCatching { Uri.parse(url.let { if (it.contains("://")) it else "https://$it" }) }.getOrNull() ?: return
        if (uri.scheme !in listOf("http", "https")) return
        // A plain, browsable VIEW intent aimed at the browser opens a normal tab, not another custom tab.
        val intent = Intent(Intent.ACTION_VIEW, uri)
            .setPackage(browserPkg)
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { startActivity(intent) }
            .onFailure { Log.w(TAG, "reopen", it) }
        // Close the custom tab behind it.
        performGlobalAction(GLOBAL_ACTION_BACK)
    }

    private fun normalize(raw: String?): String? {
        val t = raw?.trim() ?: return null
        if (t.isBlank() || !looksLikeUrl(t)) return null
        return t
    }

    private fun looksLikeUrl(t: String): Boolean {
        val s = t.trim()
        if (s.contains(' ')) return false
        if (s.startsWith("http://") || s.startsWith("https://")) return true
        // A bare host like "youtube.com" or "en.wikipedia.org/wiki/…".
        val host = s.substringBefore('/')
        return host.contains('.') && !host.endsWith(".") && host.none { it == '@' }
    }

    private fun hostOf(url: String): String? {
        val afterScheme = url.substringAfter("://", url)
        var host = afterScheme.substringBefore('/').substringBefore('?').substringBefore(':').lowercase()
        if (host.startsWith("www.")) host = host.removePrefix("www.")
        return host.takeIf { it.contains('.') }
    }

    companion object {
        private const val TAG = "WebWatcher"
        /** Browsers whose address bar Bouncer can read. Cromite first. Not surfaced in the UI. */
        val BROWSERS = setOf(
            "org.cromite.cromite",
            "com.android.chrome", "com.chrome.beta", "com.chrome.dev",
            "org.chromium.chrome", "com.brave.browser", "com.vivaldi.browser",
            "org.mozilla.firefox", "com.microsoft.emmx", "com.opera.browser", "com.sec.android.app.sbrowser",
        )
    }
}
