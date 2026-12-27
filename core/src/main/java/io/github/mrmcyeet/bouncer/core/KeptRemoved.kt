package io.github.mrmcyeet.bouncer.core

/**
 * Built-in apps a parent has removed. The factory copy stays in the system, so a system update can put such an
 * app back for her; the phone then removes it again.
 *
 * [Policy.keepRemoved] holds the answer per package: true = remove it again whenever it comes back, false = it
 * may come back (a parent restored or allowed it). No entry = nothing decided yet.
 */
object KeptRemoved {
    /** A package's situation on the phone. */
    enum class Presence { INSTALLED, REMOVED, OTHER }

    /**
     * Entries to write now: package -> true to start keeping it removed, null to drop the entry. A removed app
     * is kept removed from the moment the phone notices, whoever removed it. "May come back" has done its job
     * once the app is back, and is dropped so that removing the app later counts afresh.
     */
    fun changes(keep: Map<String, Boolean>, known: Set<String>, presence: (String) -> Presence): Map<String, Boolean?> {
        val out = LinkedHashMap<String, Boolean?>()
        for (pkg in known) if (pkg !in keep && presence(pkg) == Presence.REMOVED) out[pkg] = true
        for ((pkg, on) in keep) if (!on && presence(pkg) == Presence.INSTALLED) out[pkg] = null
        return out
    }

    /** Apps that are back on the phone and have to go again. [untouchable] apps are ones the phone needs. */
    fun cameBack(policy: Policy, untouchable: Set<String>, presence: (String) -> Presence): List<String> =
        policy.keepRemoved.filterValues { it }.keys
            .filter { it !in untouchable && it != policy.vpnPackage && presence(it) == Presence.INSTALLED }.sorted()
}
