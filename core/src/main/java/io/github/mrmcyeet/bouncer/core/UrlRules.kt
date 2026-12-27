package io.github.mrmcyeet.bouncer.core

/**
 * Matches addresses against entries written in Chrome's URLBlocklist format:
 * `[scheme://][.]host[:port][/path][?query]`. A host also covers its subdomains unless it starts with
 * a dot; the path is a prefix; every `name=value` in the query must be present, in any order.
 */
object UrlRules {
    private class Parts(val scheme: String, val host: String, val port: String, val path: String, val query: List<String>)

    private fun split(raw: String): Parts? {
        var s = raw.trim()
        if (s.isEmpty()) return null
        val scheme = if (s.contains("://")) s.substringBefore("://").lowercase().also { s = s.substringAfter("://") } else ""
        s = s.substringBefore('#')
        val query = if (s.contains('?')) s.substringAfter('?').split('&').filter { it.isNotEmpty() } else emptyList()
        s = s.substringBefore('?')
        val hostPort = s.substringBefore('/')
        val path = if (s.contains('/')) "/" + s.substringAfter('/') else ""
        val host = hostPort.substringBefore(':').lowercase()
        val port = if (hostPort.contains(':')) hostPort.substringAfter(':') else ""
        return Parts(scheme, host, port, path, query)
    }

    /** True when [url] (with or without its scheme, as an address bar shows it) falls under [pattern]. */
    fun matches(pattern: String, url: String): Boolean {
        val p = split(pattern) ?: return false
        val u = split(url) ?: return false
        if (p.scheme.isNotEmpty() && p.scheme != "*" && u.scheme.isNotEmpty() && p.scheme != u.scheme) return false
        val uHost = u.host.removePrefix("www.")
        when {
            p.host == "*" || p.host.isEmpty() -> {}
            p.host.startsWith(".") -> if (u.host != p.host.drop(1) && uHost != p.host.drop(1).removePrefix("www.")) return false
            else -> {
                val h = p.host.removePrefix("www.")
                if (uHost != h && !uHost.endsWith(".$h")) return false
            }
        }
        if (p.port.isNotEmpty() && p.port != "*" && p.port != u.port) return false
        if (p.path.isNotEmpty() && p.path != "/" && !u.path.startsWith(p.path)) return false
        return p.query.all { want ->
            if (want.endsWith("*")) u.query.any { it.startsWith(want.dropLast(1)) } else want in u.query
        }
    }

    /** True when [url] is on [blocked] and no entry of [allowed] lets it through. */
    fun isBlocked(url: String, blocked: List<String>, allowed: List<String>): Boolean =
        blocked.any { matches(it, url) } && allowed.none { matches(it, url) }
}
