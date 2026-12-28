package io.github.mrmcyeet.bouncer.manager

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.google.firebase.Timestamp
import io.github.mrmcyeet.bouncer.core.AppInfo
import io.github.mrmcyeet.bouncer.core.AppRequest
import io.github.mrmcyeet.bouncer.core.AppState
import io.github.mrmcyeet.bouncer.core.BouncerFirebase
import io.github.mrmcyeet.bouncer.core.Capabilities
import io.github.mrmcyeet.bouncer.core.Controls
import io.github.mrmcyeet.bouncer.core.DeviceDoc
import io.github.mrmcyeet.bouncer.core.DeviceRepository
import io.github.mrmcyeet.bouncer.core.DeviceStatus
import io.github.mrmcyeet.bouncer.core.Inventory
import io.github.mrmcyeet.bouncer.core.Policy
import io.github.mrmcyeet.bouncer.ui.BouncerTheme
import io.github.mrmcyeet.bouncer.ui.DeviceScreenContent
import io.github.mrmcyeet.bouncer.ui.Me
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Date

/**
 * Renders the real screens with sample data to PNG files (no phone or emulator needed).
 * Run: ./gradlew :manager:testDebugUnitTest -Pscreenshots=/some/dir
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h914dp-420dpi", application = Application::class)
class ScreenshotTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val out = System.getProperty("screenshots") ?: "build/screenshots"
    private val me = Me("parent1", "parent@example.com")
    private fun ago(minutes: Int) = Timestamp(Date(System.currentTimeMillis() - minutes * 60_000L))

    private val device = DeviceDoc(
        id = "phone1", name = "Daughter's phone", manufacturer = "samsung", model = "SM-A536U", sdkInt = 36,
        agentVersion = "0.1.1", deviceUid = "phone1", managerUids = listOf("parent1", "parent2"),
        managerEmails = mapOf("parent1" to "parent@example.com", "parent2" to "other.parent@example.com"),
        capabilities = Capabilities(controls = Controls.all.map { it.key }, canDisableStatusBar = true, blockScreens = true),
        status = DeviceStatus(lastSeen = ago(4), appliedAt = ago(4), isDeviceOwner = true, batteryPercent = 72, pendingCount = 2, watcherOn = true,
            location = io.github.mrmcyeet.bouncer.core.LocationFix(41.8789, -87.6359, 18f, ago(4))),
    )
    private val policy = Policy(
        chrome = mapOf("AIModeSettings" to 1L, "GeminiSettings" to 1L, "URLBlocklist" to listOf("google.com/search?udm=50", "google.com/ai"), "ForceGoogleSafeSearch" to true),
        appPermissions = mapOf("com.sample.camera" to mapOf("ACCESS_FINE_LOCATION" to "deny")),
        controls = Controls.defaults() + mapOf(
            "no_config_wifi" to true, "no_add_wifi_config" to true, "no_config_mobile_networks" to true,
            "no_airplane_mode" to true, "no_config_tethering" to true, "no_modify_accounts" to true,
        ),
        apps = mapOf(
            "com.sample.messages" to AppState.ALLOWED, "com.sample.camera" to AppState.ALLOWED, "com.sample.music" to AppState.ALLOWED,
            "com.sample.homework" to AppState.ALLOWED, "com.sample.maps" to AppState.ALLOWED, "com.sample.browser" to AppState.BLOCKED,
            "com.sample.videos" to AppState.BLOCKED, "com.google.android.youtube" to AppState.ALLOWED,
        ),
        blockedScreens = mapOf("com.google.android.youtube" to listOf("*settings")),
        pinHash = "set", pinSalt = "set", dnsHost = "family.adguard-dns.com",
    )
    private val inventory = Inventory(
        apps = mapOf(
            "com.sample.messages" to AppInfo("Messages", system = false), "com.sample.camera" to AppInfo("Camera", system = false, versionName = "4.2", permissions = mapOf("CAMERA" to true, "RECORD_AUDIO" to true, "ACCESS_FINE_LOCATION" to false, "READ_MEDIA_IMAGES" to true)),
            "com.sample.music" to AppInfo("Music", system = false), "com.sample.homework" to AppInfo("Homework Helper", system = false),
            "com.sample.maps" to AppInfo("Maps", system = false), "com.sample.browser" to AppInfo("Web Browser", system = false), "com.android.chrome" to AppInfo("Chrome", system = true, versionName = "151.0.7812.60"),
            "com.sample.videos" to AppInfo("Video Shorts", system = false), "com.sample.game" to AppInfo("Block Builder Game", system = false),
            "com.sample.phone" to AppInfo("Phone", system = true, essential = true),
            "com.google.android.youtube" to AppInfo("YouTube", system = true, versionName = "21.49"),
            "com.sample.oem" to AppInfo("Phone Maker Extras", system = true),
            "com.sample.filter" to AppInfo("Filter VPN", system = false, vpn = true),
        ),
    )
    private val requests = listOf(
        AppRequest("com.sample.game", "Block Builder Game", "install", "", AppState.PENDING, ago(12)),
        AppRequest("com.sample.chat", "Group Chat", "ask", "Everyone in my class uses it for homework", AppState.PENDING, ago(95)),
    )

    @Before fun setUp() {
        BouncerFirebase.init(ApplicationProvider.getApplicationContext(), "demo-screens", "1:1:android:1", "demo-key")
        BouncerFirebase.db.disableNetwork()
    }

    private fun shot(name: String, content: @Composable () -> Unit) {
        rule.setContent { BouncerTheme { Surface(Modifier.fillMaxSize()) { content() } } }
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("$out/$name.png")
    }

    private fun deviceTab(name: String, tab: Int, local: Boolean = false, policy: Policy = this.policy, before: () -> Unit = {}) {
        val repo = DeviceRepository("phone1", { "parent1" })
        rule.setContent {
            BouncerTheme { Surface(Modifier.fillMaxSize()) { DeviceScreenContent(repo, device, policy, inventory, requests, me, local, onBack = {}, initialTab = tab) } }
        }
        rule.waitForIdle()
        before()
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("$out/$name.png")
    }

    @Test fun signIn() = shot("1-sign-in") { SignInScreen(autoPrompt = false) }
    @Test fun phones() = shot("2-phones") {
        DevicesContent(me, listOf(device, device.copy(id = "phone2", name = "Family tablet", model = "SM-X210", status = device.status.copy(lastSeen = ago(40)))), {}, {}, {}, {})
    }
    @Test fun setup() = shot("3-set-up-new-phone") { SetupScreen(me, onBack = {}) }
    @Test fun overview() = deviceTab("4-overview", 0)
    @Test fun apps() = deviceTab("5-apps", 1)
    @Test fun appDetails() = deviceTab("9-app-details", 1) { rule.onNodeWithText("Camera").performClick() }
    @Test fun disableBuiltIn() = deviceTab("14-disable-built-in-app", 1) {
        rule.onNodeWithText("Phone Maker Extras").performClick()
    }
    @Test fun keptRemoved() = shot("31-keep-it-removed") {
        val gone = inventory.copy(apps = inventory.apps + ("com.sample.store" to AppInfo("Phone Maker Store", system = true, removed = true)))
        DeviceScreenContent(DeviceRepository("phone1", { "parent1" }), device.copy(capabilities = device.capabilities.copy(keepRemoved = true)), policy.copy(keepRemoved = mapOf("com.sample.store" to true)), gone, requests, me, false, onBack = {}, initialTab = 1)
    }.also {
        scrollToKey("Phone Maker Store"); rule.onNodeWithText("Phone Maker Store").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Keep it removed").assertExists()
        rule.onRoot().captureRoboImage("$out/31-keep-it-removed.png")
    }
    private fun scrollToKey(text: String) = rule.onNode(androidx.compose.ui.test.hasScrollToNodeAction())
        .performScrollToNode(androidx.compose.ui.test.hasText(text))
    @Test fun blockedScreens() = deviceTab("24-blocked-screens", 1) {
        scrollToKey("YouTube"); rule.onNodeWithText("YouTube").performClick()
        rule.waitForIdle(); scrollToKey("Actions")
    }
    @Test fun chooseScreen() = shot("25-choose-a-screen") {
        val pkg = "com.google.android.youtube"
        fun s(name: String, main: Boolean = false) = io.github.mrmcyeet.bouncer.core.AppScreen("$pkg.sample.$name", main = main)
        io.github.mrmcyeet.bouncer.ui.ScreensContent(
            "YouTube", setOf("*settings"), watcherOn = true, timedOut = false, onBack = {}, onSet = { _, _ -> },
            screens = io.github.mrmcyeet.bouncer.core.AppScreens(
                listOf(s("HomeActivity", true), s("SettingsActivity"), s("LiveCreationActivity"), s("UploadActivity"), s("SearchActivity")),
                listOf("$pkg.sample.SettingsActivity", "$pkg.sample.UploadActivity", "$pkg.sample.HomeActivity"), ago(0)),
        )
    }

    // Sample browsing on a fixed clock (Mon Dec 21 2026, 5:00 PM, Chicago), several days back.
    private val webNow = java.time.ZonedDateTime.of(2026, 12, 21, 17, 0, 0, 0, java.time.ZoneId.of("America/Chicago"))
    private val webPages: List<io.github.mrmcyeet.bouncer.core.BrowsePage> by lazy {
        fun page(host: String, path: String, title: String, daysAgo: Long, h: Int, m: Int) =
            io.github.mrmcyeet.bouncer.core.BrowsePage(host, "https://$host$path", title,
                Timestamp(Date.from(webNow.minusDays(daysAgo).withHour(h).withMinute(m).toInstant())))
        val list = mutableListOf<io.github.mrmcyeet.bouncer.core.BrowsePage>()
        for (d in 0L..12L) {
            list += page("www.youtube.com", "/", "Home - YouTube", d, 16, 40)
            list += page("www.youtube.com", "/watch?v=a$d", "How octopuses change color - YouTube", d, 16, 44)
            if (d % 2 == 0L) list += page("www.youtube.com", "/watch?v=b$d", "Lofi beats to study to - YouTube", d, 19, 5)
            list += page("www.google.com", "/search?q=homework+help", "homework help - Google Search", d, 15, 30)
            if (d % 3 == 0L) list += page("en.wikipedia.org", "/wiki/Octopus", "Octopus - Wikipedia", d, 15, 33)
            list += page("discord.com", "/channels/@me", "Discord", d, 18, 12)
            if (d % 2 == 1L) list += page("www.roblox.com", "/games", "Games - Roblox", d, 20, 1)
        }
        list += page("www.google.com", "/search?q=how+do+octopuses+change+color%3F&sca_esv=5a1f&source=hp&ei=x9", "", 0, 16, 42)
        list += page("www.google.com", "/search?q=how+do+octopuses+change+color%3F&sca_esv=5a1f&source=hp&ei=x9&sei=k2", "", 0, 16, 43)
        list += page("www.google.com", "/search?q=cute+axolotl+drawing&udm=2&sa=X", "", 0, 16, 50)
        list += page("www.minecraft.net", "/en-us", "Minecraft", 0, 14, 2)
        list += page("www.fandom.com", "/", "Fandom", 1, 21, 15)
        list += page("www.coolmathgames.com", "/0-run", "Run - Cool Math Games", 3, 17, 48)
        list += page("ad.doubleclick.net", "/ddm/clk/123", "", 0, 15, 31)
        list += page("www.googletagmanager.com", "/gtm.js", "", 2, 17, 48)
        list.filter { it.at!!.toDate().time <= webNow.toInstant().toEpochMilli() }.sortedByDescending { it.at }
    }

    @OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)
    private fun webShot(name: String, view: Int = 0, site: String? = null, screen: Boolean = false) {
        rule.setContent {
            BouncerTheme { Surface(Modifier.fillMaxSize()) {
                io.github.mrmcyeet.bouncer.ui.WebContent(
                    pages = webPages, noiseHosts = emptySet(), logOn = true, logActive = true,
                    now = webNow.toInstant().toEpochMilli(), zone = webNow.zone, startView = view, openSite = site,
                )
            } }
        }
        rule.waitForIdle()
        if (screen) com.github.takahirom.roborazzi.captureScreenRoboImage("$out/$name.png")
        else rule.onRoot().captureRoboImage("$out/$name.png")
    }

    @Test fun webSites() = webShot("17-web-sites")
    @Test fun webNew() = webShot("18-web-new", view = 1)
    @Test fun webFullLog() = webShot("19-web-full-log", view = 2)
    @Test fun webFullLogShowsSearchWords() {
        webShot("34-web-google-searches", view = 2)
        // The full log keeps every record, so the repeated search has two rows.
        rule.onAllNodesWithText("how do octopuses change color?").assertCountEquals(2)
        rule.onNodeWithText("Google image search").assertExists()
    }
    @Test fun webGoogleSheet() {
        webShot("35-web-google-details", site = "google.com", screen = true)
        rule.onNodeWithText("Recent searches").assertExists()
        // Two records of the same search, back to back, are one line.
        rule.onAllNodesWithText("how do octopuses change color?").assertCountEquals(1)
    }
    @Test fun webSiteSheet() = webShot("20-web-site-details", site = "youtube.com", screen = true)

    @Test fun webChrome() = deviceTab("21-web-chrome-settings", 3)
    private fun scrollTo(text: String) = rule.onNode(androidx.compose.ui.test.hasScrollToNodeAction())
        .performScrollToNode(androidx.compose.ui.test.hasText(text))
    @Test fun webChromeMore() = deviceTab("22-web-chrome-common", 3) { scrollTo("YouTube Restricted Mode") }
    @Test fun webChromeChoice() = deviceTab("23-web-chrome-choice", 3) { scrollTo("Incognito mode"); rule.onNodeWithText("Incognito mode").performClick() }

    private fun withBlocked(n: Int) = policy.copy(chrome = policy.chrome + ("URLBlocklist" to List(n) { "site$it.example" }))
    @Test fun longBlocklistWarns() = deviceTab("32-web-list-too-long", 3, policy = withBlocked(1240)) {
        scrollTo("Common for parents")
        rule.onAllNodesWithText("the last 240 are ignored", substring = true).onFirst().assertExists()
    }
    @Test fun fullBlocklistDoesNotWarn() = deviceTab("web-list-at-limit", 3, policy = withBlocked(1000)) {
        scrollTo("Common for parents")
        rule.onAllNodesWithText("ignored", substring = true).assertCountEquals(0)
    }
    @Test fun longBlocklistWarnsWhileEditing() {
        rule.setContent { BouncerTheme { Surface(Modifier.fillMaxSize()) {
            DeviceScreenContent(DeviceRepository("phone1", { "parent1" }), device, withBlocked(1240), inventory, requests, me, false, onBack = {}, initialTab = 3)
        } } }
        scrollTo("Blocked addresses")
        // The text field's blinking cursor never lets the clock go idle, so step it by hand.
        rule.mainClock.autoAdvance = false
        rule.onAllNodesWithText("Blocked addresses").onFirst().performClick()
        repeat(5) { rule.mainClock.advanceTimeBy(500); org.robolectric.shadows.ShadowLooper.idleMainLooper(200, java.util.concurrent.TimeUnit.MILLISECONDS) }
        rule.onNode(hasText("the last 240 are ignored", substring = true) and hasAnyAncestor(isDialog())).assertExists()
        com.github.takahirom.roborazzi.captureScreenRoboImage("$out/33-web-list-too-long-editing.png")
    }
    @Test fun warningCountsTheEntriesChromeSkips() {
        fun w(name: String, n: Int) = io.github.mrmcyeet.bouncer.ui.chromeListWarning(name, n)
        for (name in listOf("URLBlocklist", "URLAllowlist")) {
            assertEquals(null, w(name, 1000))
            assertEquals("1,001 entries. Chrome only uses the first 1,000, so the last one is ignored.", w(name, 1001))
            assertEquals("3,000 entries. Chrome only uses the first 1,000, so the last 2,000 are ignored.", w(name, 3000))
        }
        assertEquals(null, w("PopupsBlockedForUrls", 3000))
    }

    @Test fun installProgress() {
        rule.mainClock.autoAdvance = false // the progress bar's wave never stops moving
        rule.setContent {
            BouncerTheme { Surface(Modifier.fillMaxSize()) {
                DeviceScreenContent(DeviceRepository("phone1", { "parent1" }), device, policy, inventory, requests, me, false, onBack = {}, initialTab = 1)
                io.github.mrmcyeet.bouncer.ui.InstallProgressContent("homework-helper.apk", io.github.mrmcyeet.bouncer.ui.InstallStep("Downloading on the phone · 62%", 0.62f)) {}
            } }
        }
        rule.mainClock.advanceTimeBy(1500)
        rule.onRoot().captureRoboImage("$out/15-install-progress.png")
    }

    @Test fun installSteps() {
        val job = io.github.mrmcyeet.bouncer.ui.InstallJob("a.apk")
        fun step(c: io.github.mrmcyeet.bouncer.core.Command?) = io.github.mrmcyeet.bouncer.ui.installStep(job, c)
        job.upload = 0.5f
        org.junit.Assert.assertEquals(0.5f, step(null).progress)
        job.commandId = "c"; job.upload = null
        org.junit.Assert.assertEquals(null, step(io.github.mrmcyeet.bouncer.core.Command(state = "new")).progress)
        org.junit.Assert.assertEquals(0.4f, step(io.github.mrmcyeet.bouncer.core.Command(state = "running", result = "Downloading", progress = 40)).progress)
        org.junit.Assert.assertEquals(null, step(io.github.mrmcyeet.bouncer.core.Command(state = "running", result = "Installing X")).progress)
        org.junit.Assert.assertTrue(step(io.github.mrmcyeet.bouncer.core.Command(state = "done", result = "Installed X")).done)
        org.junit.Assert.assertTrue(step(io.github.mrmcyeet.bouncer.core.Command(state = "failed", result = "nope")).failed)
        job.error = "boom"
        org.junit.Assert.assertTrue(step(null).failed)
    }

    @Test fun findPhone() = deviceTab("10-find-phone", 0) { rule.onNodeWithText("Find phone", substring = true).performClick() }
    @Test fun wifiRow() = deviceTab("11-more-wifi", 4) { rule.onNodeWithText("Add a Wi‑Fi network").performScrollTo() }
    @Test fun dnsDialog() = deviceTab("12-forced-dns", 2) { rule.onNodeWithText("Forced DNS").performClick() }
    @Test fun vpnDialog() = deviceTab("13-always-on-vpn", 2) {
        rule.onNodeWithText("Always-on VPN").performClick()
        rule.onNodeWithText("Filter VPN").performClick()
    }
    @Test fun settings() = deviceTab("6-settings", 2) { rule.onNodeWithText("Connected devices").performClick() }
    @Test fun more() = deviceTab("7-more", 4)
    @Test fun copyRowOnlyInManager() = deviceTab("26-more-copy-setup", 4) { rule.onNodeWithText("Copy setup to another phone").assertExists() }

    @OptIn(com.github.takahirom.roborazzi.ExperimentalRoborazziApi::class)
    @Test fun copySetup() {
        val tablet = device.copy(id = "phone2", name = "Family tablet", model = "SM-X210")
        val plan = io.github.mrmcyeet.bouncer.core.CopyPlan(
            addParents = mapOf("parent2" to "other.parent@example.com"),
            remove = listOf(io.github.mrmcyeet.bouncer.core.CopyApp("com.sample.oem", "Phone Maker Extras")),
            missing = listOf(io.github.mrmcyeet.bouncer.core.CopyApp("com.sample.homework", "Homework Helper")),
        )
        var ran: String? = null
        rule.setContent { BouncerTheme { Surface(Modifier.fillMaxSize()) {
            io.github.mrmcyeet.bouncer.ui.CopySetupContent(device, listOf(tablet), {}, preview = { plan }, run = { phone, p, report ->
                check(p == plan); ran = phone.id
                report(io.github.mrmcyeet.bouncer.ui.CopyProgress("The phone has applied everything.", done = true))
            })
        } } }
        fun snap(name: String) { rule.waitForIdle(); com.github.takahirom.roborazzi.captureScreenRoboImage("$out/$name.png") }
        snap("27-copy-pick-phone")
        rule.onNodeWithText("Family tablet").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Are you sure?").assertExists()
        snap("28-copy-are-you-sure")
        rule.onNodeWithText("Yes, continue").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Are you really sure?").assertExists()
        snap("29-copy-really-sure")
        check(ran == null) { "copied before the second yes" }
        rule.onNodeWithText("Replace it").performClick(); rule.waitForIdle()
        check(ran == "phone2")
        rule.onNodeWithText("Copied to Family tablet").assertExists()
        snap("30-copy-done")
    }

    @Test fun catalogIsConsistent() {
        check(Controls.all.map { it.key }.toSet().size == Controls.all.size) { "duplicate control keys" }
    }
}
