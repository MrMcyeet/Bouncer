package io.github.mrmcyeet.bouncer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Badge
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.mrmcyeet.bouncer.core.BrowsePage
import io.github.mrmcyeet.bouncer.core.GoogleSearch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Host suffixes that are almost always ad or tracker traffic, hidden by the filter. */
private val TRACKER_SUFFIXES = listOf(
    "doubleclick.net", "googlesyndication.com", "googleadservices.com", "google-analytics.com",
    "googletagmanager.com", "adservice.google.com", "scorecardresearch.com", "amazon-adsystem.com",
    "adnxs.com", "criteo.com", "taboola.com", "outbrain.com", "crashlytics.com", "app-measurement.com",
    "facebook.net", "branch.io", "appsflyer.com", "adjust.com", "bugsnag.com", "sentry.io", "adsrvr.org",
    "rubiconproject.com", "pubmatic.com", "moatads.com", "quantserve.com", "hotjar.com", "cnstrc.com",
)

/** Helper hosts folded into the site people actually see. */
private val FOLD = mapOf(
    "youtube-nocookie.com" to "youtube.com", "youtu.be" to "youtube.com", "ytimg.com" to "youtube.com",
    "googlevideo.com" to "youtube.com", "redditstatic.com" to "reddit.com", "redd.it" to "reddit.com",
    "discordapp.com" to "discord.com", "discord.gg" to "discord.com", "discordsays.com" to "discord.com",
    "fbcdn.net" to "facebook.com", "fb.com" to "facebook.com", "cdninstagram.com" to "instagram.com",
    "twimg.com" to "x.com", "twitter.com" to "x.com", "t.co" to "x.com", "tiktokcdn.com" to "tiktok.com",
    "steamstatic.com" to "steampowered.com", "steamcommunity.com" to "steampowered.com",
    "media-amazon.com" to "amazon.com", "telegram.org" to "t.me", "wikimedia.org" to "wikipedia.org",
    "rbxcdn.com" to "roblox.com", "pinimg.com" to "pinterest.com", "sc-cdn.net" to "snapchat.com",
)

/** Friendly names for well-known sites; anything else shows its address. */
private val NAMES = mapOf(
    "youtube.com" to "YouTube", "google.com" to "Google", "reddit.com" to "Reddit", "discord.com" to "Discord",
    "facebook.com" to "Facebook", "instagram.com" to "Instagram", "x.com" to "X", "tiktok.com" to "TikTok",
    "wikipedia.org" to "Wikipedia", "amazon.com" to "Amazon", "roblox.com" to "Roblox", "steampowered.com" to "Steam",
    "twitch.tv" to "Twitch", "pinterest.com" to "Pinterest", "snapchat.com" to "Snapchat", "t.me" to "Telegram",
    "netflix.com" to "Netflix", "spotify.com" to "Spotify", "github.com" to "GitHub", "walmart.com" to "Walmart",
    "bestbuy.com" to "Best Buy", "fandom.com" to "Fandom", "minecraft.net" to "Minecraft", "duckduckgo.com" to "DuckDuckGo",
    "bing.com" to "Bing", "proton.me" to "Proton", "xbox.com" to "Xbox", "playstation.com" to "PlayStation",
    "newegg.com" to "Newegg", "ebay.com" to "eBay", "quora.com" to "Quora", "tumblr.com" to "Tumblr",
)

/** Second-level labels used under country domains, e.g. bbc.co.uk. */
private val SECOND_LEVEL = setOf("co", "com", "org", "net", "ac", "gov", "edu", "ne", "or")

/** The site a host belongs to: its registrable domain, with known helper domains folded in. */
internal fun siteOf(host: String): String {
    val h = host.lowercase().removePrefix("www.")
    val labels = h.split('.')
    val keep = if (labels.size >= 3 && labels.last().length == 2 && labels[labels.size - 2] in SECOND_LEVEL) 3 else 2
    val base = labels.takeLast(keep).joinToString(".")
    return FOLD[base] ?: base
}

internal fun isTracker(host: String) = TRACKER_SUFFIXES.any { host == it || host.endsWith(".$it") }

private enum class Range(val label: String) { TODAY("Today"), WEEK("7 days"), ALL("All") }
private enum class WebView(val label: String) { SITES("Sites"), NEW("New"), LOG("Full log") }

/** One site's activity in the chosen range. */
internal data class SiteRow(
    val site: String,
    val name: String,
    val tracker: Boolean,
    val visits: List<Long>, // start of each visit, newest first
    val records: Int,
    val lastAt: Long,
    val firstSeen: Long, // first page from this site in everything loaded, not just the range
    val hosts: List<String>,
)

/** Pages with no gap over 10 minutes count as one visit; returns each visit's start time, newest first. */
internal fun visitStarts(times: List<Long>): List<Long> {
    if (times.isEmpty()) return emptyList()
    val sorted = times.sorted()
    val starts = mutableListOf(sorted[0])
    for (i in 1 until sorted.size) if (sorted[i] - sorted[i - 1] > 10 * 60 * 1000) starts += sorted[i]
    return starts.reversed()
}

private val BrowsePage.millis get() = at?.toDate()?.time

/**
 * The Google searches among [pages] with when each was made, newest first. Google often changes the rest of
 * the address while the results stay open, so the same search repeated within 10 minutes is listed once.
 */
fun googleSearches(pages: List<BrowsePage>): List<Pair<GoogleSearch, Long>> {
    val out = mutableListOf<Pair<GoogleSearch, Long>>()
    var lastAt = 0L // the latest record of the search at the end of the list
    pages.filter { it.millis != null }.sortedBy { it.millis }.forEach { p ->
        val search = GoogleSearch.of(p.url) ?: return@forEach
        val at = p.millis!!
        if (out.lastOrNull()?.first != search || at - lastAt > 10 * 60 * 1000) out += search to at
        lastAt = at
    }
    return out.reversed()
}

/** The Web tab: Chrome's settings, with the browsing log one tap away. */
@Composable
fun WebTab(ui: DeviceUi, modifier: Modifier, startOnLog: Boolean = false) {
    var showLog by rememberSaveable { mutableStateOf(startOnLog) }
    if (!showLog) { ChromePage(ui, modifier) { showLog = true }; return }
    BackHandler { showLog = false }
    Column(modifier) {
        TextButton(onClick = { showLog = false }, Modifier.padding(horizontal = 8.dp)) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, null); Spacer(Modifier.size(8.dp)); Text("Web")
        }
        BrowsingLog(ui, Modifier.weight(1f))
    }
}

@Composable
private fun BrowsingLog(ui: DeviceUi, modifier: Modifier) {
    val pages by remember(ui.repo) { ui.repo.browsing() }.collectAsState(initial = emptyList())
    WebContent(
        pages = pages,
        noiseHosts = ui.policy.webNoiseHosts.toSet(),
        logOn = ui.policy.webLog,
        logActive = ui.device.status.webLogOn,
        modifier = modifier,
        onSetLog = { v -> ui.act(if (v) "Web log turned on" else "Web log turned off") { ui.repo.setWebLog(v) } },
        onNoise = { site, v -> ui.act(if (v) "$site marked as noise" else "$site shown again") { ui.repo.setWebNoise(site, v) } },
    )
}

/** The web-activity page, with its data passed in so it can also be drawn from sample pages. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WebContent(
    pages: List<BrowsePage>,
    noiseHosts: Set<String>,
    logOn: Boolean,
    logActive: Boolean,
    modifier: Modifier = Modifier,
    onSetLog: (Boolean) -> Unit = {},
    onNoise: (String, Boolean) -> Unit = { _, _ -> },
    now: Long = System.currentTimeMillis(),
    zone: ZoneId = ZoneId.systemDefault(),
    startView: Int = 0,
    openSite: String? = null,
) {
    var range by rememberSaveable { mutableStateOf(Range.WEEK) }
    var view by rememberSaveable { mutableStateOf(WebView.entries[startView]) }
    var hideNoise by rememberSaveable { mutableStateOf(true) }
    var logShown by rememberSaveable { mutableIntStateOf(60) }
    var sheetSite by remember { mutableStateOf(openSite) }

    // A site is filtered out when it's a known ad/tracker or the parent marked it as noise.
    fun hidden(site: String, host: String) = site in noiseHosts || host in noiseHosts || isTracker(host)

    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val since = when (range) {
        Range.TODAY -> today.atStartOfDay(zone).toInstant().toEpochMilli()
        Range.WEEK -> today.minusDays(6).atStartOfDay(zone).toInstant().toEpochMilli()
        Range.ALL -> Long.MIN_VALUE
    }
    val timed = pages.filter { it.millis != null }
    val firstSeen = timed.groupBy { siteOf(it.host) }.mapValues { (_, ps) -> ps.minOf { it.millis!! } }
    val inRange = timed.filter { it.millis!! >= since }
    val shown = if (hideNoise) inRange.filter { !hidden(siteOf(it.host), it.host) } else inRange
    val filteredOut = inRange.size - shown.size

    val sites = shown.groupBy { siteOf(it.host) }.map { (site, ps) ->
        val times = ps.map { it.millis!! }
        SiteRow(
            site = site, name = NAMES[site] ?: site, tracker = ps.all { isTracker(it.host) },
            visits = visitStarts(times), records = ps.size, lastAt = times.max(),
            firstSeen = firstSeen[site] ?: times.min(), hosts = ps.map { it.host }.distinct(),
        )
    }.sortedWith(compareByDescending<SiteRow> { it.visits.size }.thenByDescending { it.records }.thenByDescending { it.lastAt })
    val newSites = if (range == Range.ALL) emptyList() else sites.filter { it.firstSeen >= since }

    LazyColumn(modifier.fillMaxWidth()) {
        if (!logOn || !logActive) {
            item { LogSwitch(logOn, logActive, onSetLog) }
        }
        if (!logOn) {
            item { EmptyState(Icons.Rounded.Language, "Web log is off", "Turn it on above to start recording the pages opened in the browser.") }
            return@LazyColumn
        }

        item {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
                Range.entries.forEachIndexed { i, r ->
                    SegmentedButton(
                        selected = range == r,
                        onClick = { range = r; logShown = 60 },
                        shape = SegmentedButtonDefaults.itemShape(i, Range.entries.size),
                    ) { Text(r.label) }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(plural(inRange.size, "record"), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("$filteredOut filtered out", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            PrimaryTabRow(selectedTabIndex = view.ordinal, containerColor = MaterialTheme.colorScheme.surface) {
                WebView.entries.forEach { v ->
                    Tab(
                        selected = view == v,
                        onClick = { view = v },
                        text = {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(v.label)
                                if (v == WebView.NEW && newSites.isNotEmpty()) Badge { Text("${newSites.size}") }
                            }
                        },
                    )
                }
            }
        }
        item {
            Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                FilterChip(
                    selected = hideNoise,
                    onClick = { hideNoise = !hideNoise },
                    label = { Text("Hide ads & trackers") },
                    leadingIcon = if (hideNoise) {
                        { Icon(Icons.Rounded.Check, null, Modifier.size(FilterChipDefaults.IconSize)) }
                    } else null,
                )
            }
        }

        when (view) {
            WebView.SITES, WebView.NEW -> {
                val rows = if (view == WebView.NEW) newSites else sites
                item {
                    Note(
                        when {
                            view == WebView.SITES -> "One visit = pages on a site with no 10-minute gap. Tap a site for details."
                            range == Range.ALL -> "Pick Today or 7 days to see which sites are new."
                            else -> "Sites seen for the first time " + (if (range == Range.TODAY) "today." else "in the last 7 days.")
                        },
                    )
                }
                if (rows.isEmpty()) {
                    if (range != Range.ALL || view == WebView.SITES) item {
                        EmptyState(
                            Icons.Rounded.History,
                            if (view == WebView.NEW) "Nothing new" else "Nothing here yet",
                            if (view == WebView.NEW) "No new sites in this time range." else "Pages opened in the browser will show up here.",
                        )
                    }
                } else {
                    items(rows, key = { it.site }) { s ->
                        SiteListRow(s, isNew = range != Range.ALL && s.firstSeen >= since, now = now, zone = zone) { sheetSite = s.site }
                    }
                }
            }
            WebView.LOG -> {
                val log = shown.sortedByDescending { it.millis }
                item { Note("Every page opened in the browser, newest first.") }
                if (log.isEmpty()) {
                    item { EmptyState(Icons.Rounded.History, "Nothing here yet", "Pages opened in the browser will show up here.") }
                }
                var prevDay: LocalDate? = null
                log.take(logShown).forEachIndexed { i, p ->
                    val at = Instant.ofEpochMilli(p.millis!!).atZone(zone)
                    if (at.toLocalDate() != prevDay) {
                        prevDay = at.toLocalDate()
                        val label = dayLabel(at.toLocalDate(), today)
                        item(key = "day-$i") {
                            Text(
                                label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp),
                            )
                        }
                    }
                    item(key = "p-$i-${p.millis}") { LogRow(p, at.format(TIME)) { sheetSite = siteOf(p.host) } }
                }
                if (log.size > logShown) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                            OutlinedButton(onClick = { logShown += 60 }) { Text("Load older") }
                        }
                    }
                }
            }
        }

        if (logActive) {
            item {
                Box(Modifier.fillMaxWidth().padding(top = 16.dp), contentAlignment = Alignment.Center) {
                    TextButton(onClick = { onSetLog(false) }) { Text("Turn off the web log") }
                }
            }
        }
        item { Spacer(Modifier.size(24.dp)) }
    }

    sheetSite?.let { site ->
        // Details cover the chosen range, whether or not the site is filtered out.
        val ps = inRange.filter { siteOf(it.host) == site }
        val times = ps.map { it.millis!! }
        val noised = site in noiseHosts
        val tracker = ps.isNotEmpty() && ps.all { isTracker(it.host) }
        ModalBottomSheet(onDismissRequest = { sheetSite = null }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    SiteBadge(NAMES[site] ?: site, tracker, 48)
                    Column {
                        Text(NAMES[site] ?: site, style = MaterialTheme.typography.titleLarge)
                        Text(
                            site + " · " + (if (tracker) "Ad or tracker" else "Website") + if (noised) " · marked as noise" else "",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Stat("${visitStarts(times).size}", "visits", Modifier.weight(1f))
                    Stat("${ps.size}", "records", Modifier.weight(1f))
                    Stat(firstSeen[site]?.let { shortDay(it, today, zone) } ?: "–", "first seen", Modifier.weight(1f))
                }
                val searches = googleSearches(ps)
                if (searches.isNotEmpty()) SearchList(searches.take(10)) { shortWhen(it, today, zone) }
                if (times.isNotEmpty()) {
                    DetailList("Recent visits", visitStarts(times).take(5).map { shortWhen(it, today, zone) })
                    // Searches have their own list above.
                    val others = ps.filter { GoogleSearch.of(it.url) == null }
                    if (others.isNotEmpty()) DetailList("Recent pages", others.sortedByDescending { it.millis }.take(5).map { it.title.ifBlank { it.url } })
                    DetailList("Addresses", ps.map { it.host }.distinct().take(8))
                }
                FilledTonalButton(onClick = { onNoise(site, !noised); sheetSite = null }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (noised) "Show in the log again" else "Mark as noise")
                }
                if (!noised) {
                    Text(
                        "Noise is hidden while “Hide ads & trackers” is on. It's still recorded.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun LogSwitch(logOn: Boolean, logActive: Boolean, onSetLog: (Boolean) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(16.dp)) {
        ListItem(
            headlineContent = { Text("Keep a web-activity log") },
            supportingContent = {
                Text(
                    if (!logOn) "Off. The phone isn't recording web pages."
                    else "On, but not active yet. Finish turning it on in the phone's Accessibility settings (see below).",
                )
            },
            trailingContent = { Switch(logOn, { onSetLog(it) }) },
            colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            modifier = Modifier.clip(RoundedCornerShape(16.dp)),
        )
        if (logOn) {
            Spacer(Modifier.size(8.dp))
            Text(
                "On her phone: open Settings → Accessibility → Bouncer web-activity log and switch it on. Bouncer can't turn this on by itself.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Note(text: String) = Text(
    text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
)

@Composable
private fun SiteListRow(s: SiteRow, isNew: Boolean, now: Long, zone: ZoneId, onClick: () -> Unit) {
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = { SiteBadge(s.name, s.tracker) },
        headlineContent = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(s.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (s.tracker) Tag("Ads/tracker", tracker = true)
                if (isNew) Tag("New")
            }
        },
        supportingContent = {
            Text(
                (if (s.name != s.site) s.site + " · " else "") + "last " + shortWhen(s.lastAt, today, zone),
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = {
            Column(horizontalAlignment = Alignment.End) {
                Text("${s.visits.size}×", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                Text(if (s.visits.size == 1) "visit" else "visits", style = MaterialTheme.typography.labelSmall)
            }
        },
        colors = clearList,
    )
}

@Composable
private fun LogRow(p: BrowsePage, time: String, onClick: () -> Unit) {
    val tracker = isTracker(p.host)
    val search = remember(p.url) { GoogleSearch.of(p.url) }
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(time, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(64.dp))
        Column(Modifier.weight(1f)) {
            if (search != null) {
                Text(search.words, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Icon(Icons.Rounded.Search, null, Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(search.kind, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }
            } else {
                Text(
                    p.title.ifBlank { p.host }, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge,
                    color = if (tracker) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
                Text(p.url.ifBlank { p.host }.removePrefix("https://").removePrefix("http://"), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (tracker) Tag("Ads/tracker", tracker = true)
    }
}

@Composable
private fun Tag(text: String, tracker: Boolean = false) {
    val bg = if (tracker) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.tertiaryContainer
    val fg = if (tracker) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onTertiaryContainer
    Surface(color = bg, contentColor = fg, shape = RoundedCornerShape(8.dp)) {
        Text(text, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
    }
}

@Composable
private fun Stat(value: String, label: String, modifier: Modifier) {
    Surface(modifier, color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(12.dp)) {
            Text(value, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DetailList(title: String, lines: List<String>) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        lines.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis) }
    }
}

@Composable
private fun SearchList(searches: List<Pair<GoogleSearch, Long>>, whenText: (Long) -> String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Recent searches", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        searches.forEach { (search, at) ->
            Column {
                Text(search.words, style = MaterialTheme.typography.bodyLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text("${search.kind} · ${whenText(at)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun SiteBadge(name: String, tracker: Boolean, sizeDp: Int = 40) {
    val letter = name.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"
    val bg = if (tracker) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer
    val fg = if (tracker) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer
    Box(Modifier.size(sizeDp.dp).clip(CircleShape).background(bg), contentAlignment = Alignment.Center) {
        Text(letter, style = MaterialTheme.typography.titleMedium, color = fg)
    }
}

private val clearList
    @Composable get() = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent)

private val TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
private val DAY = DateTimeFormatter.ofPattern("EEE MMM d", Locale.US)

private fun dayLabel(d: LocalDate, today: LocalDate) = when (d) {
    today -> "Today"
    today.minusDays(1) -> "Yesterday"
    else -> d.format(DAY)
}

/** "Today 4:57 PM", "Yesterday 6:05 PM" or "Mon Dec 14 7:38 PM". */
private fun shortWhen(millis: Long, today: LocalDate, zone: ZoneId): String {
    val at = Instant.ofEpochMilli(millis).atZone(zone)
    return dayLabel(at.toLocalDate(), today) + " " + at.format(TIME)
}

/** "Today", "Yesterday" or "Dec 9". */
private fun shortDay(millis: Long, today: LocalDate, zone: ZoneId): String {
    val d = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
    return if (d == today || d == today.minusDays(1)) dayLabel(d, today) else d.format(MONTH_DAY)
}

private val MONTH_DAY = DateTimeFormatter.ofPattern("MMM d", Locale.US)

private fun plural(n: Int, word: String) = "%,d %s".format(Locale.US, n, if (n == 1) word else word + "s")
