package io.github.mrmcyeet.bouncer.ui

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.mrmcyeet.bouncer.core.Controls
import io.github.mrmcyeet.bouncer.core.chromeSettings
import org.json.JSONArray
import org.json.JSONObject

/** One Chrome enterprise policy, from Chromium's own policy list (see tools/chrome_policies.py). */
internal data class ChromePolicy(
    val name: String,
    val title: String,
    val desc: String,
    val group: String,
    /** First Chrome version on Android that understands it. */
    val min: Int,
    /** "bool", "choice", "int", "text", "list" (one entry per line) or "json". */
    val kind: String,
    /** For "choice": value (number or text) and what it means. */
    val options: List<Pair<Any, String>>,
    val onLabel: String,
    val offLabel: String,
    /** What Chrome does when the policy isn't set, when Chromium says. */
    val default: Any?,
    val example: String,
)

internal object ChromeCatalog {
    /** Shown first, as the ones a parent most often wants. Only those in the list are used. */
    val COMMON = listOf(
        "AIModeSettings", "GeminiSettings", "GeminiActOnWebSettings", "URLBlocklist", "URLAllowlist",
        "IncognitoModeAvailability", "ForceGoogleSafeSearch", "ForceYouTubeRestrict", "SafeSitesFilterBehavior",
        "SafeBrowsingProtectionLevel", "DnsOverHttpsMode", "NTPContentSuggestionsEnabled", "BrowserSignin",
        "SavingBrowserHistoryDisabled", "SearchSuggestEnabled", "ContextualSearchEnabled", "PasswordManagerEnabled",
        "EditBookmarksEnabled", "DownloadRestrictions",
    )

    /** Plainer names for the common ones; Chrome's own wording stays in the description. */
    private val TITLES = mapOf(
        "AIModeSettings" to "AI Mode button (address bar and new tab page)",
        "GeminiSettings" to "Gemini in Chrome (Ask Gemini)",
        "GeminiActOnWebSettings" to "Gemini acting on web pages",
        "URLBlocklist" to "Blocked addresses",
        "URLAllowlist" to "Allowed addresses (exceptions to blocked)",
        "IncognitoModeAvailability" to "Incognito mode",
        "ForceGoogleSafeSearch" to "Google SafeSearch",
        "ForceYouTubeRestrict" to "YouTube Restricted Mode",
        "SafeSitesFilterBehavior" to "Adult site filter (SafeSites)",
        "SafeBrowsingProtectionLevel" to "Safe Browsing",
        "DnsOverHttpsMode" to "Chrome's own secure DNS",
        "NTPContentSuggestionsEnabled" to "Discover feed on the new tab page",
        "BrowserSignin" to "Signing in to Chrome",
        "SavingBrowserHistoryDisabled" to "Stop saving browsing history",
        "SearchSuggestEnabled" to "Search suggestions",
        "ContextualSearchEnabled" to "Touch to Search",
        "PasswordManagerEnabled" to "Saving passwords",
        "EditBookmarksEnabled" to "Editing bookmarks",
        "DownloadRestrictions" to "Download restrictions",
    )

    @Volatile private var cached: List<ChromePolicy>? = null

    fun load(ctx: Context): List<ChromePolicy> = cached ?: synchronized(this) {
        cached ?: parse(ctx.assets.open("chrome_policies.json").bufferedReader().use { it.readText() }).also { cached = it }
    }

    fun parse(json: String): List<ChromePolicy> {
        val arr = JSONArray(json)
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val opts = o.optJSONArray("options")
            val name = o.getString("name")
            val plain = TITLES[name]
            ChromePolicy(
                name = name, title = plain ?: o.getString("title"),
                desc = if (plain == null) o.optString("desc") else o.getString("title") + "\n\n" + o.optString("desc"),
                group = o.getString("group"), min = o.getInt("min"), kind = o.getString("kind"),
                options = if (opts == null) emptyList() else (0 until opts.length()).map { j ->
                    val x = opts.getJSONObject(j); norm(x.get("v"))!! to x.getString("label")
                },
                onLabel = o.optString("on"), offLabel = o.optString("off"),
                default = if (o.has("default")) norm(o.get("default")) else null, example = o.optString("example"),
            )
        }
    }

    /** Numbers arrive as Int from the list and Long from the cloud; compare them as Long. */
    fun norm(v: Any?): Any? = if (v is Number) v.toLong() else v
}

/** Chrome's address lists: it reads this many entries of each, from the top, and skips the rest without saying so. */
const val CHROME_LIST_LIMIT = 1000
private val LIMITED_LISTS = setOf("URLBlocklist", "URLAllowlist", "IncognitoModeUrlBlocklist", "IncognitoModeUrlAllowlist")

/** The warning for a list with [count] entries that is longer than Chrome reads, or null when it fits. */
fun chromeListWarning(policy: String, count: Int): String? {
    if (policy !in LIMITED_LISTS || count <= CHROME_LIST_LIMIT) return null
    val over = count - CHROME_LIST_LIMIT
    return "%,d entries. Chrome only uses the first %,d, so the last %s ignored.".format(
        count, CHROME_LIST_LIMIT, if (over == 1) "one is" else "%,d are".format(over),
    )
}

/** The value as a short line of text for a row. */
private fun ChromePolicy.describe(v: Any?): String = when {
    v == null -> "Not set"
    kind == "bool" -> if (v == true) "Forced on" else "Forced off"
    kind == "choice" -> options.firstOrNull { it.first == ChromeCatalog.norm(v) }?.second ?: v.toString()
    v is List<*> -> v.joinToString(" · ")
    else -> v.toString().replace('\n', ' ')
}

private fun matches(p: ChromePolicy, q: String) =
    q.split(' ').filter { it.isNotBlank() }.all { w -> p.title.contains(w, true) || p.name.contains(w, true) || p.desc.contains(w, true) }

/** Chrome's settings: every policy Chrome on Android accepts, searchable, with the browsing log on top. */
@Composable
internal fun ChromePage(ui: DeviceUi, modifier: Modifier, onOpenLog: () -> Unit) {
    val ctx = LocalContext.current
    val all = remember { ChromeCatalog.load(ctx) }
    val byName = remember(all) { all.associateBy { it.name } }
    val groups = remember(all) { all.groupBy { it.group }.toList().sortedWith(compareBy({ it.first == "Everything else" }, { it.first })) }
    val set = ui.policy.chromeSettings()
    var query by rememberSaveable { mutableStateOf("") }
    var open by rememberSaveable { mutableStateOf(setOf<String>()) }
    var editing by remember { mutableStateOf<ChromePolicy?>(null) }

    val chrome = ui.inventory.apps["com.android.chrome"]?.takeIf { !it.removed }
    val major = chrome?.versionName?.substringBefore('.')?.toIntOrNull()
    val row: @Composable (ChromePolicy, Int, Int) -> Unit = { p, i, n ->
        PolicyRow(p, ChromeCatalog.norm(set[p.name]), major, segment(i, n), onOpen = { editing = p }) { v ->
            ui.act { ui.repo.setChromePolicy(ui.policy, p.name, v) }
        }
    }

    LazyColumn(modifier.fillMaxWidth()) {
        item {
            Card(
                onClick = onOpenLog,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
            ) {
                ListItem(
                    headlineContent = { Text("Browsing log") },
                    supportingContent = {
                        Text(
                            when {
                                !ui.policy.webLog -> "Off. Open to turn it on."
                                !ui.device.status.webLogOn -> "On, but not able to read the browser yet"
                                else -> "The sites and pages she opened"
                            },
                        )
                    },
                    leadingContent = { ShapeBadge(Icons.Rounded.History, 40.dp, MaterialTheme.colorScheme.surface, MaterialTheme.colorScheme.primary) },
                    trailingContent = { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null) },
                    colors = ListItemDefaults.colors(
                        containerColor = Color.Transparent, headlineColor = MaterialTheme.colorScheme.onSecondaryContainer,
                        supportingColor = MaterialTheme.colorScheme.onSecondaryContainer, trailingIconColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ),
                )
            }
        }
        item {
            SectionTitle("Chrome settings")
            Text(
                when {
                    chrome == null -> "Chrome isn't on the phone. Anything set here waits for it."
                    chrome.versionName.isBlank() -> "Chrome follows these and she can't change them."
                    else -> "Chrome ${chrome.versionName} follows these and she can't change them."
                } + " Only Chrome obeys them, not other browsers. To check what arrived, open chrome://policy on her phone.",
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
            ui.device.status.failures[Controls.FAIL_CHROME]?.let {
                Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            }
        }
        item {
            OutlinedTextField(
                query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                placeholder = { Text("Search ${all.size} settings") }, singleLine = true, shape = MaterialTheme.shapes.extraLarge,
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "Clear search") } },
            )
        }

        if (query.isNotBlank()) {
            val found = all.filter { matches(it, query) }
            if (found.isEmpty()) item { EmptyState(Icons.Rounded.Search, "Nothing matches", "Try a different word, such as incognito, history or camera.") }
            itemsIndexed(found, key = { _, it -> "s:" + it.name }) { i, it -> row(it, i, found.size) }
        } else {
            val mine = set.keys.sorted()
            if (mine.isNotEmpty()) {
                item { SectionTitle("Set by you (${mine.size})") }
                itemsIndexed(mine, key = { _, it -> "m:$it" }) { i, name ->
                    val p = byName[name]
                    if (p != null) row(p, i, mine.size)
                    else ListItem( // set earlier, but no longer in Chrome's list
                        headlineContent = { Text(name) },
                        supportingContent = { Text("Chrome no longer lists this setting. Tap to remove it.") },
                        trailingContent = { Icon(Icons.Rounded.Close, null) },
                        colors = rowColors(),
                        modifier = Modifier.rowFrame(segment(i, mine.size)).clickable { ui.act("$name removed") { ui.repo.setChromePolicy(ui.policy, name, null) } },
                    )
                }
            }
            item { SectionTitle("Common for parents") }
            val common = ChromeCatalog.COMMON.mapNotNull { byName[it] }
            itemsIndexed(common, key = { _, it -> "c:" + it.name }) { i, it -> row(it, i, common.size) }
            item { SectionTitle("Everything Chrome allows") }
            groups.forEach { (group, list) ->
                val expanded = group in open
                item(key = "g:$group") {
                    ListItem(
                        // A group is its own button; opened, its settings hang underneath as one block.
                        modifier = Modifier.padding(top = 6.dp).rowFrame(segment(0, if (expanded) list.size + 1 else 1))
                            .clickable { open = if (expanded) open - group else open + group },
                        colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainerHighest),
                        headlineContent = { Text(group, fontWeight = FontWeight.SemiBold) },
                        supportingContent = {
                            val n = list.count { it.name in set }
                            Text("${list.size} settings" + if (n > 0) " · $n set" else "")
                        },
                        trailingContent = { Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, if (expanded) "Collapse" else "Expand") },
                    )
                }
                if (expanded) itemsIndexed(list, key = { _, it -> "g:" + it.name }) { i, it -> row(it, i + 1, list.size + 1) }
            }
        }
        item { Spacer(Modifier.size(24.dp)) }
    }

    editing?.let { p -> PolicyDialog(ui, p, ChromeCatalog.norm(set[p.name]), major) { editing = null } }
}

/** The outline of row [i] of [n] in a block: big corners on the block's ends, small ones between rows. */
internal fun segment(i: Int, n: Int): Shape {
    val top = if (i == 0) 20.dp else 4.dp
    val bottom = if (i == n - 1) 20.dp else 4.dp
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

/** Gives a row its own filled, rounded tile with a sliver of space around it, so it reads as a button. */
internal fun Modifier.rowFrame(shape: Shape) = fillMaxWidth().padding(horizontal = 16.dp, vertical = 1.dp).clip(shape)

@Composable
internal fun rowColors() = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer)

@Composable
private fun PolicyRow(p: ChromePolicy, value: Any?, chromeMajor: Int?, shape: Shape, onOpen: () -> Unit, onSet: (Any?) -> Unit) {
    val tooOld = chromeMajor != null && chromeMajor < p.min
    ListItem(
        modifier = Modifier.rowFrame(shape).clickable(onClick = onOpen),
        colors = rowColors(),
        headlineContent = { Text(p.title) },
        supportingContent = {
            Column {
                Text(
                    p.describe(value), maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = if (value == null) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                )
                chromeListWarning(p.name, (value as? List<*>)?.size ?: 0)?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
                if (tooOld) Text("Needs Chrome ${p.min} or newer", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        },
        trailingContent = if (p.kind != "bool") {
            { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        } else {
            {
                // The switch shows what Chrome does right now: the forced value, or its own default when not set.
                val now = value as? Boolean ?: (p.default as? Boolean ?: false)
                Switch(now, onCheckedChange = { onSet(it) })
            }
        },
    )
}

@Composable
private fun Option(selected: Boolean, title: String, subtitle: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, role = Role.RadioButton, onClick = onClick).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected, onClick = null)
        Column(Modifier.padding(start = 12.dp)) {
            Text(title)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Google's AI Mode pages, offered as a one-tap addition to the blocked addresses. */
private val AI_MODE_ADDRESSES = listOf("google.com/search?udm=50", "google.com/ai")

private fun validJson(s: String) = runCatching { JSONObject(s) }.isSuccess || runCatching { JSONArray(s) }.isSuccess

@Composable
private fun PolicyDialog(ui: DeviceUi, p: ChromePolicy, current: Any?, chromeMajor: Int?, onDismiss: () -> Unit) {
    val picks = p.kind == "bool" || p.kind == "choice"
    var choice by remember { mutableStateOf(current) }
    var text by remember {
        mutableStateOf(
            when (current) {
                null -> ""
                is List<*> -> current.joinToString("\n")
                else -> current.toString()
            },
        )
    }
    val lines = text.lines().map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    val value: Any? = when (p.kind) {
        "bool", "choice" -> choice
        "int" -> text.trim().toLongOrNull()
        "list" -> lines.takeIf { it.isNotEmpty() }
        else -> text.trim().takeIf { it.isNotEmpty() }
    }
    val ok = when (p.kind) {
        "int" -> text.isBlank() || text.trim().toLongOrNull() != null
        "json" -> text.isBlank() || validJson(text.trim())
        else -> true
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(p.title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "${p.name} · Chrome ${p.min} or newer",
                    style = MaterialTheme.typography.labelMedium, fontFamily = FontFamily.Monospace,
                    color = if (chromeMajor != null && chromeMajor < p.min) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                when (p.kind) {
                    "bool" -> {
                        Option(choice == null, "Not set", if (p.default is Boolean) "Chrome's own default: " + (if (p.default) "on" else "off") else "Chrome decides, or she does") { choice = null }
                        Option(choice == true, "Forced on", p.onLabel.ifBlank { null }) { choice = true }
                        Option(choice == false, "Forced off", p.offLabel.ifBlank { null }) { choice = false }
                    }
                    "choice" -> {
                        Option(choice == null, "Not set", p.options.firstOrNull { it.first == p.default }?.let { "Chrome's own default: ${it.second}" } ?: "Chrome decides, or she does") { choice = null }
                        p.options.forEach { (v, label) -> Option(choice == v, label) { choice = v } }
                    }
                    else -> {
                        OutlinedTextField(
                            text, { text = it }, Modifier.fillMaxWidth(), isError = !ok,
                            singleLine = p.kind == "int" || p.kind == "text",
                            minLines = if (p.kind == "list" || p.kind == "json") 3 else 1, maxLines = if (p.kind == "list" || p.kind == "json") 8 else 1,
                            label = {
                                Text(
                                    when (p.kind) {
                                        "int" -> "Number"
                                        "list" -> "One per line"
                                        "json" -> "JSON"
                                        else -> "Value"
                                    },
                                )
                            },
                            supportingText = { Text(if (!ok) (if (p.kind == "json") "This isn't valid JSON yet" else "Whole numbers only") else "Leave empty for not set") },
                            textStyle = if (p.kind == "json") MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace) else MaterialTheme.typography.bodyLarge,
                        )
                        // Only a warning: a list this long can still be saved.
                        if (p.kind == "list") chromeListWarning(p.name, lines.size)?.let {
                            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                        }
                        if (p.name == "URLBlocklist" && AI_MODE_ADDRESSES.any { it !in lines }) TextButton(onClick = {
                            text = (lines + AI_MODE_ADDRESSES.filter { it !in lines }).joinToString("\n")
                        }) { Text("Add Google AI Mode addresses") }
                        if (p.example.isNotBlank()) {
                            Text("Example", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(p.example, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                if (p.desc.isNotBlank()) {
                    HorizontalDivider(Modifier.padding(vertical = 4.dp))
                    Text("From Chrome's documentation", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(p.desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        },
        confirmButton = {
            Button(enabled = ok && (!picks || choice != current), onClick = {
                ui.act(if (value == null) "${p.title}: not set" else "${p.title} sent") { ui.repo.setChromePolicy(ui.policy, p.name, value) }
                onDismiss()
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
