package io.github.mrmcyeet.bouncer.core

/**
 * Rules that close the gaps between Bouncer's separate protections. Each one answers "if she can't do X,
 * what else must be locked so there's no way round it?". Kept free of Android calls so it can be tested.
 */
object Hardening {
    const val CHROME = "com.android.chrome"

    /** True when the phone's web traffic is being filtered by a forced DNS server or an always-on VPN. */
    fun filtersWeb(p: Policy) = p.dnsHost.isNotBlank() || p.vpnPackage.isNotBlank()

    /**
     * Locks that follow automatically, whatever the switches say. A forced DNS server or VPN is pointless
     * if she can change it, and any VPN app would carry traffic straight past a forced DNS server.
     */
    fun forcedControls(p: Policy): Set<String> = buildSet {
        if (p.dnsHost.isNotBlank()) add(Controls.LOCK_PRIVATE_DNS)
        if (filtersWeb(p)) add(Controls.LOCK_VPN)
    }

    /**
     * Chrome can look names up through its own "secure DNS" provider, which skips the phone's forced DNS
     * server entirely. While the web is filtered, that is switched off unless a parent chose a value.
     */
    fun chromeSettings(p: Policy): Map<String, Any> {
        val all = LinkedHashMap(p.chromeSettings())
        if (filtersWeb(p) && "DnsOverHttpsMode" !in all) all["DnsOverHttpsMode"] = "off"
        return all
    }

    private fun urlList(p: Policy, name: String) = (p.chromeSettings()[name] as? List<*>)?.map { it.toString() }.orEmpty().filter { it.isNotBlank() }

    /**
     * Apps whose rules only hold while Bouncer's accessibility service is running: apps with a blocked
     * screen, and Chrome when its addresses are blocked or logged.
     */
    fun appsNeedingWatcher(p: Policy): Set<String> = buildSet {
        addAll(p.blockedScreens.filterValues { it.isNotEmpty() }.keys)
        if (p.webLog || urlList(p, "URLBlocklist").isNotEmpty()) add(CHROME)
    }

    /** Apps to pause because the accessibility service they depend on has been switched off. */
    fun pausedForWatcher(p: Policy, watcherOn: Boolean): Set<String> =
        if (!watcherOn && p.controls[Controls.GUARD_FAILSAFE] == true) appsNeedingWatcher(p) else emptySet()

    /** Bouncer's own accessibility page in Settings is closed while anything depends on the service. */
    fun guardsOwnSwitch(p: Policy): Boolean = appsNeedingWatcher(p).isNotEmpty()

    /**
     * Apps she must not be able to force stop or wipe from Settings even when the general lock is off:
     * clearing the VPN app's data signs it out, which leaves the phone unfiltered.
     */
    fun protectedFromUserControl(p: Policy): List<String> = listOfNotNull(p.vpnPackage.takeIf { it.isNotBlank() })

    /**
     * The first parent PIN may be chosen on the phone itself only during setup, before any parent's phone is
     * linked. After that it has to come from a parent's phone, or she could pick the PIN herself.
     */
    fun canSetFirstPinOnPhone(p: Policy, managerCount: Int): Boolean = p.pinHash.isEmpty() && managerCount == 0
}

/** Wrong-PIN lockout that can't be shortened by restarting the phone or moving its clock. */
object PinLockout {
    const val FREE_TRIES = 4

    /** How long to wait after the [fails]th wrong PIN in a row: nothing at first, then 30 s doubling up to 64 min. */
    fun waitMs(fails: Int): Long = if (fails <= FREE_TRIES) 0L else 30_000L shl (fails - FREE_TRIES - 1).coerceAtMost(7)

    /**
     * Milliseconds still to wait. [failedAt] is the clock time of the last wrong PIN. A clock that now reads
     * earlier than that was moved back, so the wait starts over instead of ending.
     */
    fun remainingMs(fails: Int, failedAt: Long, now: Long): Long {
        val wait = waitMs(fails)
        if (wait == 0L) return 0L
        if (now < failedAt) return wait
        return (failedAt + wait - now).coerceAtLeast(0L)
    }
}
