package io.github.mrmcyeet.bouncer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.mrmcyeet.bouncer.core.BrowsePage
import kotlin.math.max

/** Host suffixes that are almost always background ad/tracker traffic, hidden by the filter. */
private val TRACKER_SUFFIXES = listOf(
    "doubleclick.net", "googlesyndication.com", "googleadservices.com", "google-analytics.com",
    "googletagmanager.com", "adservice.google.com", "scorecardresearch.com", "amazon-adsystem.com",
    "adnxs.com", "criteo.com", "taboola.com", "outbrain.com", "crashlytics.com", "app-measurement.com",
    "facebook.net", "branch.io", "appsflyer.com", "adjust.com", "bugsnag.com", "sentry.io",
)

private enum class Range(val label: String, val millis: Long) {
    TODAY("Today", 24L * 3600 * 1000), WEEK("7 days", 7L * 24 * 3600 * 1000), ALL("All", Long.MAX_VALUE)
}

private enum class WebView(val label: String) { SITES("Sites"), LOG("Full log") }

private fun isTracker(host: String) = TRACKER_SUFFIXES.any { host == it || host.endsWith(".$it") }

/** One site's rolled-up activity in the chosen range. */
private data class SiteRow(val host: String, val visits: Int, val pages: Int, val lastAt: Long)

/** Counts visits to a host: pages with no gap longer than 10 minutes count as one visit. */
private fun visitsOf(times: List<Long>): Int {
    if (times.isEmpty()) return 0
    val sorted = times.sorted()
    var visits = 1
    for (i in 1 until sorted.size) if (sorted[i] - sorted[i - 1] > 10 * 60 * 1000) visits++
    return visits
}

@Composable
fun WebTab(ui: DeviceUi, modifier: Modifier) {
    val pages by remember(ui.repo) { ui.repo.browsing() }.collectAsState(initial = emptyList())
    val on = ui.policy.webLog
    val active = ui.device.status.webLogOn
    WebContent(
        pages = pages,
        noiseHosts = ui.policy.webNoiseHosts.toSet(),
        logOn = on,
        logActive = active,
        modifier = modifier,
        onSetLog = { v -> ui.act(if (v) "Web log turned on" else "Web log turned off") { ui.repo.setWebLog(v) } },
        onNoise = { host, v -> ui.act(if (v) "Hiding $host" else "Showing $host") { ui.repo.setWebNoise(host, v) } },
    )
}

/** The log itself, with its data passed in so it can be rendered with sample pages. */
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
) {
    var range by rememberSaveable { mutableStateOf(Range.WEEK) }
    var view by rememberSaveable { mutableStateOf(WebView.SITES) }
    var hideNoise by rememberSaveable { mutableStateOf(true) }
    var sheetHost by remember { mutableStateOf<String?>(null) }

    fun hidden(host: String) = host in noiseHosts || isTracker(host)

    val inRange = pages.filter { p -> val t = p.at?.toDate()?.time; t != null && (range == Range.ALL || now - t <= range.millis) }
    val shown = if (hideNoise) inRange.filter { !hidden(it.host) } else inRange
    val filteredOut = inRange.size - shown.size

    LazyColumn(modifier.fillMaxWidth()) {
        item {
            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                ListItem(
                    headlineContent = { Text("Keep a web-activity log") },
                    supportingContent = {
                        Text(
                            when {
                                !logOn -> "Off. The phone isn't recording web pages."
                                logActive -> "On. Pages open in the browser are recorded here."
                                else -> "On, but not yet active. Finish turning it on in the phone's Accessibility settings (see below)."
                            },
                        )
                    },
                    trailingContent = { Switch(logOn, { onSetLog(it) }) },
                    colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
                )
                if (logOn && !logActive) {
                    Spacer(Modifier.size(8.dp))
                    Text(
                        "On her phone: open Settings → Accessibility → Bouncer web-activity log and switch it on. Bouncer can't turn this on by itself. Lock it again afterwards with “Accessibility” under Settings → Device if you keep that open.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (!logOn) {
            item { EmptyState(Icons.Rounded.Language, "Web log is off", "Turn it on above to start recording the pages she opens.") }
            return@LazyColumn
        }

        item {
            LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(Range.entries) { r -> FilterChip(range == r, { range = r }, label = { Text(r.label) }) }
            }
        }
        item {
            LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(WebView.entries) { v -> FilterChip(view == v, { view = v }, label = { Text(v.label) }) }
                item { FilterChip(hideNoise, { hideNoise = !hideNoise }, label = { Text("Hide ads & trackers") }, leadingIcon = { Icon(Icons.Rounded.VisibilityOff, null) }) }
            }
        }
        item {
            Text(
                "${shown.size} " + (if (shown.size == 1) "record" else "records") + if (hideNoise && filteredOut > 0) " · $filteredOut filtered out" else "",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }

        if (shown.isEmpty()) {
            item { EmptyState(Icons.Rounded.History, "Nothing here yet", "Pages open in the browser will show up here.") }
        } else if (view == WebView.SITES) {
            val sites = shown.groupBy { it.host }.map { (host, ps) ->
                SiteRow(host, visitsOf(ps.mapNotNull { it.at?.toDate()?.time }), ps.size, ps.maxOf { it.at?.toDate()?.time ?: 0 })
            }.sortedWith(compareByDescending<SiteRow> { it.visits }.thenByDescending { it.pages })
            items(sites, key = { it.host }) { s ->
                ListItem(
                    leadingContent = { SiteBadge(s.host) },
                    headlineContent = { Text(s.host, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text("${s.visits} " + (if (s.visits == 1) "visit" else "visits") + " · ${s.pages} pages · ${relativeMillis(s.lastAt, now)}") },
                    trailingContent = { AssistChip(onClick = { sheetHost = s.host }, label = { Text("${s.visits}×") }) },
                    modifier = Modifier.clickable { sheetHost = s.host },
                    colors = clearList,
                )
            }
        } else {
            items(shown, key = { (it.at?.toDate()?.time ?: 0).toString() + it.url }) { p ->
                ListItem(
                    leadingContent = { SiteBadge(p.host) },
                    headlineContent = { Text(p.title.ifBlank { p.host }, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    supportingContent = { Text(p.host + " · " + relativeMillis(p.at?.toDate()?.time ?: 0, now), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    colors = clearList,
                )
            }
        }
        item { Spacer(Modifier.size(24.dp)) }
    }

    sheetHost?.let { host ->
        val noised = host in noiseHosts
        AlertDialog(
            onDismissRequest = { sheetHost = null },
            icon = { SiteBadge(host) },
            title = { Text(host) },
            text = { Text(if (noised) "This site is hidden from the log as noise." else "Hide this site from the log, for example a background service you don't care about. It stays recorded, just filtered out.") },
            confirmButton = {
                TextButton(onClick = { onNoise(host, !noised); sheetHost = null }) {
                    Text(if (noised) "Show in the log" else "Mark as noise")
                }
            },
            dismissButton = { TextButton(onClick = { sheetHost = null }) { Text("Close") } },
        )
    }
}

@Composable
private fun SiteBadge(host: String) {
    val letter = host.firstOrNull { it.isLetterOrDigit() }?.uppercaseChar()?.toString() ?: "?"
    Box(
        Modifier.size(40.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) { Text(letter, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondaryContainer) }
}

private val clearList
    @Composable get() = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent)

private fun relativeMillis(at: Long, now: Long): String {
    if (at <= 0) return "unknown"
    val diff = max(0, now - at)
    return when {
        diff < 60_000 -> "just now"
        diff < 3600_000 -> "${diff / 60_000} min ago"
        diff < 24 * 3600_000L -> "${diff / 3600_000} h ago"
        else -> "${diff / (24 * 3600_000L)} d ago"
    }
}
