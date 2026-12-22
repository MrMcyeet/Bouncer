package io.github.mrmcyeet.bouncer.core

/**
 * Rules for closing single screens inside an app. A rule is either the full class name of a screen
 * (an Android "activity") or [SETTINGS], which covers whatever settings screens the app has. The second
 * form keeps working when an app update renames or moves its settings.
 */
object ScreenRules {
    const val SETTINGS = "*settings"

    /** "com.x.app.SettingsActivity" -> "SettingsActivity" */
    private fun simpleName(cls: String) = cls.substringAfterLast('.').substringAfterLast('$')

    fun isSettings(cls: String): Boolean = simpleName(cls).let {
        it.contains("settings", ignoreCase = true) || it.contains("preference", ignoreCase = true)
    }

    fun matches(rule: String, cls: String): Boolean = if (rule == SETTINGS) isSettings(cls) else rule == cls

    fun isBlocked(cls: String, rules: Collection<String>): Boolean = rules.any { matches(it, cls) }

    /** Something readable for a screen: "Shell_WatchHistoryActivity" -> "Watch history". */
    fun title(cls: String): String {
        val core = simpleName(cls).removePrefix("Shell_").removeSuffix("Activity").ifBlank { simpleName(cls) }
        val words = core.replace('_', ' ')
            .replace(Regex("(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])"), " ")
            .split(' ').filter { it.isNotBlank() }
        return words.joinToString(" ") { w -> if (w.length > 1 && w.all { !it.isLowerCase() }) w else w.lowercase() }
            .replaceFirstChar { it.uppercase() }
    }
}
