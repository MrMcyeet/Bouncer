package io.github.mrmcyeet.bouncer.core

/** What was typed into Google, read back out of the address of its results page. */
data class GoogleSearch(
    /** The search words as typed, e.g. "how to draw a cat". */
    val words: String,
    /** Which part of Google it was, e.g. "Google search" or "Google image search". */
    val kind: String,
) {
    companion object {
        // google.com and its country sites (google.ca, google.co.uk, google.com.au), but not google.example.com.
        private val HOST = Regex("""(www\.|m\.|images\.)?google\.(com|[a-z]{2}|com?\.[a-z]{2})\.?""")
        private val PAGES = setOf("/search", "/ai", "/aimode")

        /** The search behind [url] (with or without its scheme), or null when it isn't a Google results page. */
        fun of(url: String): GoogleSearch? {
            val s = url.trim().replace(Regex("^https?://", RegexOption.IGNORE_CASE), "").substringBefore('#')
            val host = s.substringBefore('?').substringBefore('/').substringBefore(':').lowercase()
            if (!HOST.matches(host)) return null
            val path = s.substringBefore('?').substringAfter('/', "").trimEnd('/')
            if ("/$path" !in PAGES) return null
            val query = s.substringAfter('?', "").split('&').associate { it.substringBefore('=') to it.substringAfter('=', "") }
            val words = UrlRules.decode(query["q"].orEmpty().replace('+', ' ')).replace(Regex("\\s+"), " ").trim()
            if (words.isEmpty()) return null
            return GoogleSearch(words, kindOf("/$path", query["udm"], query["tbm"]))
        }

        /** Google marks the tab with "udm"; older addresses use "tbm". */
        private fun kindOf(path: String, udm: String?, tbm: String?) = when {
            path != "/search" || udm == "50" -> "Google AI Mode"
            udm == "2" || tbm == "isch" -> "Google image search"
            udm == "7" || tbm == "vid" -> "Google video search"
            udm == "28" || tbm == "shop" -> "Google shopping search"
            udm == "12" || tbm == "nws" -> "Google news search"
            else -> "Google search"
        }
    }
}
