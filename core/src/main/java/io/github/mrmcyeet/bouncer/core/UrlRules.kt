package io.github.mrmcyeet.bouncer.core

/**
 * Matches addresses against entries written in Chrome's URLBlocklist format:
 * `[scheme://][.]host[:port][/path][?query]`. A host also covers its subdomains unless it starts with
 * a dot; the path is a prefix; every `name=value` in the query must be present, in any order.
 */
object UrlRules {
    private class Parts(val scheme: String, val host: String, val port: String, val path: String, val query: List<String>)

    private fun split(raw: String, isUrl: Boolean = false): Parts? {
        var s = raw.trim()
        if (s.isEmpty()) return null
        // Only a scheme at the very start counts; "://" further in belongs to an address carried inside this one.
        val scheme = if (Regex("^[A-Za-z*][A-Za-z0-9+.*-]*://").containsMatchIn(s)) s.substringBefore("://").lowercase().also { s = s.substringAfter("://") } else ""
        s = s.substringBefore('#')
        val query = if (s.contains('?')) s.substringAfter('?').split('&').filter { it.isNotEmpty() }.map { if (isUrl) decode(it) else it } else emptyList()
        s = s.substringBefore('?')
        // "name:password@host" is still that host.
        val hostPort = s.substringBefore('/').substringAfterLast('@')
        var path = if (s.contains('/')) "/" + s.substringAfter('/') else ""
        // The same page can be written many ways (%61 for "a", doubled slashes); compare one spelling.
        if (isUrl) path = decode(path).replace(Regex("/{2,}"), "/")
        // "example.com." with a trailing dot is the same site.
        val host = hostPort.substringBefore(':').lowercase().trimEnd('.')
        val port = if (hostPort.contains(':')) hostPort.substringAfter(':') else ""
        return Parts(scheme, host, port, path, query)
    }

    /** Undoes %xx escapes. Text that isn't validly escaped is left as it is. */
    internal fun decode(s: String): String {
        if ('%' !in s) return s
        val out = java.io.ByteArrayOutputStream()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            val hex = if (c == '%' && i + 2 < s.length) s.substring(i + 1, i + 3).toIntOrNull(16) else null
            if (hex != null) { out.write(hex); i += 3 } else { out.write(c.toString().toByteArray()); i++ }
        }
        return out.toString("UTF-8")
    }

    /** True when [url] (with or without its scheme, as an address bar shows it) falls under [pattern]. */
    fun matches(pattern: String, url: String): Boolean {
        val p = split(pattern) ?: return false
        val u = split(url, isUrl = true) ?: return false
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
        // Most sites ignore capitals in a path, so /Answers must not slip past a rule for /answers.
        if (p.path.isNotEmpty() && p.path != "/" && !u.path.startsWith(p.path, ignoreCase = true)) return false
        return p.query.all { want ->
            if (want.endsWith("*")) u.query.any { it.startsWith(want.dropLast(1), ignoreCase = true) } else u.query.any { it.equals(want, ignoreCase = true) }
        }
    }

    /**
     * The pages [url] really shows: itself, plus the page behind it when it is a pass-through address.
     * Google Translate serves youtube.com as "youtube-com.translate.goog", and web proxies and archives carry
     * the real address inside their own ("web.archive.org/web/2024/https://youtube.com/").
     */
    fun targets(url: String): List<String> {
        val out = mutableListOf(url)
        val u = split(url, isUrl = true) ?: return out
        if (u.host.endsWith(".translate.goog")) {
            val real = u.host.removeSuffix(".translate.goog").replace("--", "\u0000").replace('-', '.').replace('\u0000', '-')
            if (real.contains('.')) out += real + u.path + if (u.query.isEmpty()) "" else "?" + u.query.joinToString("&")
        }
        val rest = u.path + if (u.query.isEmpty()) "" else "?" + u.query.joinToString("&")
        // The path was tidied to single slashes, so an address inside it reads "https:/host".
        Regex("https?:/+", RegexOption.IGNORE_CASE).find(rest)?.let { m ->
            val inner = rest.substring(m.range.last + 1)
            out += inner
            // Inside a "?u=..." the address ends at the next "&"; what follows belongs to the outer page.
            if ('&' in inner) out += inner.substringBefore('&')
        }
        return out
    }

    /** True when [url], or the page it passes through to, is on [blocked] and no entry of [allowed] lets it through. */
    fun isBlocked(url: String, blocked: List<String>, allowed: List<String>): Boolean =
        targets(url).any { t -> blocked.any { matches(it, t) } && allowed.none { matches(it, t) } }
}
