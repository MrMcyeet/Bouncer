package io.github.mrmcyeet.bouncer.agent

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.net.Uri
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast

/**
 * Keeps the web-activity log the parents can see. It watches the browser, reads the address bar and
 * page title when a page settles, and hands each page to [Agent] (which only keeps it when the parent
 * has the log switched on). It also pulls a tapped link out of an in-app "custom tab" and reopens it
 * in the normal browser, so links open in the real browser instead of a stripped-down window.
 *
 * The same service closes the screens a parent has blocked inside apps ([ScreenGuard]). It only receives
 * events from the browser and from apps with a blocked screen; see [updateScope].
 *
 * A device owner can't switch an accessibility service on by itself, so this is enabled once by hand
 * during setup. Bouncer shows in the parent app whether the log is active.
 */
class WebWatcher : AccessibilityService() {

    // Chrome shows the address in an editable "url_bar".
    private val urlBarIds = listOf("url_bar")

    private var lastHost = ""
    private var lastUrl = ""
    private var lastAt = 0L
    private var lastCustomTabReopen = 0L
    private var inCustomTab = false
    private var lastBlockBack = 0L
    private var lastBlockToast = 0L

    private val guard = ScreenGuard(this)

    override fun onServiceConnected() {
        Agent.init(applicationContext)
        running = this
        updateScope()
        Agent.onWebWatcherState(true)
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        running = null
        guard.stop()
        Agent.onWebWatcherState(false)
        return super.onUnbind(intent)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val pkg = event.packageName?.toString() ?: return
        if (pkg in SETTINGS_APPS) { runCatching { guardOwnSwitch() }.onFailure { Log.w(TAG, "own switch", it) } }
        if (runCatching { guard.handle(event, pkg) }.onFailure { Log.w(TAG, "guard", it) }.getOrDefault(false)) return
        if (pkg !in BROWSERS) return
        val root = runCatching { rootInActiveWindow }.getOrNull() ?: return
        try {
            // An in-app custom tab: lift the link out into the normal browser.
            if (isCustomTab(event)) {
                val url = readUrl(root, pkg)
                if (url != null) reopenInBrowser(pkg, url)
                return
            }
            val url = readUrl(root, pkg) ?: return
            val host = hostOf(url) ?: return
            val now = System.currentTimeMillis()
            // Chrome's own blocklist only stops real page loads. A site that swaps pages in place (Reddit,
            // Google's AI Mode tab) slips past it, so when a blocked address shows up here, step back out.
            if (Agent.isBlockedAddress(url)) {
                if (now - lastBlockBack > 800) {
                    lastBlockBack = now
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    if (now - lastBlockToast > 4000) {
                        lastBlockToast = now
                        runCatching { Toast.makeText(this, "Bouncer: this page is blocked", Toast.LENGTH_SHORT).show() }
                    }
                }
            }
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

    private var lastOwnSwitchBack = 0L
    private val ownDescription by lazy { getString(R.string.web_watcher_desc).take(32) } // short, in case the page cuts the text off

    /**
     * Steps back out of Bouncer's own page in Settings → Accessibility, where this service could be switched
     * off. Only while a parent's rules depend on it; the page is recognised by the description shown on it.
     */
    private fun guardOwnSwitch() {
        if (!Agent.guardsOwnSwitch()) return
        val root = rootInActiveWindow ?: return
        if (root.packageName?.toString() !in SETTINGS_APPS) return
        val hits = root.findAccessibilityNodeInfosByText(ownDescription)
        if (hits.isNullOrEmpty()) return
        val now = System.currentTimeMillis()
        if (now - lastOwnSwitchBack < 400) return
        lastOwnSwitchBack = now
        performGlobalAction(GLOBAL_ACTION_BACK)
        if (now - lastBlockToast > 4000) {
            lastBlockToast = now
            runCatching { Toast.makeText(this, "Bouncer: only a parent can change this", Toast.LENGTH_SHORT).show() }
        }
    }

    /** Finds the address-bar text, or null when the browser isn't showing one (e.g. a menu is open). */
    private fun readUrl(root: AccessibilityNodeInfo, pkg: String): String? {
        for (id in urlBarIds) {
            // The view id is namespaced by the browser's own package.
            val nodes = runCatching { root.findAccessibilityNodeInfosByViewId("$pkg:id/$id") }.getOrNull()
            // While she is typing in the address bar its text isn't the page that's open.
            val typing = nodes?.any { it.isFocused } == true
            val hit = nodes?.firstOrNull { !it.text.isNullOrBlank() }
            val text = hit?.text?.toString()
            nodes?.forEach { runCatching { it.recycle() } }
            if (typing) return null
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

    /**
     * True while the browser's front screen is an in-app custom tab. Only the screen's own class name is
     * trusted: a close (X) button also appears on ordinary pages (e.g. the "Sign in with Google" sheet),
     * and treating that as a custom tab reopened the page in a loop.
     */
    private fun isCustomTab(event: AccessibilityEvent): Boolean {
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val cls = event.className?.toString().orEmpty()
            // Dialogs and sheets report widget classes; only a real screen (an Activity) changes the answer.
            if (cls.endsWith("Activity")) inCustomTab = cls.contains("CustomTab", ignoreCase = true)
        }
        return inCustomTab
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

    /** Asks Android for events from just the apps that matter right now. */
    private fun updateScope() {
        guard.reset()
        val want = BROWSERS + Agent.guardedApps() + (if (Agent.guardsOwnSwitch()) SETTINGS_APPS else emptySet())
        val info = serviceInfo ?: return
        if (info.packageNames?.toSet() == want) return
        info.packageNames = want.toTypedArray()
        serviceInfo = info
    }

    companion object {
        @Volatile private var running: WebWatcher? = null

        /** Call when the blocked screens (or the app being looked at) change. */
        fun refresh() { running?.let { w -> runCatching { w.updateScope() }.onFailure { Log.w(TAG, "scope", it) } } }

        private const val TAG = "WebWatcher"
        /** The one browser Bouncer reads (Chrome, by the parent's choice). Apps with blocked screens are added in updateScope. */
        val BROWSERS = setOf("com.android.chrome")
        /** Where Android keeps the Accessibility pages: the Settings app, and Samsung's separate one. */
        val SETTINGS_APPS = setOf("com.android.settings", "com.samsung.accessibility")

        /** Whether the service is switched on in Android's settings, even if it hasn't connected yet. */
        fun enabledInSettings(ctx: android.content.Context): Boolean {
            val on = android.provider.Settings.Secure.getString(ctx.contentResolver, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            val me = android.content.ComponentName(ctx, WebWatcher::class.java)
            return on.split(':').any { android.content.ComponentName.unflattenFromString(it) == me }
        }
    }
}
