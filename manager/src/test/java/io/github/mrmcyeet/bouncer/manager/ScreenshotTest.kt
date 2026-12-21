package io.github.mrmcyeet.bouncer.manager

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
        capabilities = Capabilities(controls = Controls.all.map { it.key }, canDisableStatusBar = true),
        status = DeviceStatus(lastSeen = ago(4), appliedAt = ago(4), isDeviceOwner = true, batteryPercent = 72, pendingCount = 2,
            location = io.github.mrmcyeet.bouncer.core.LocationFix(41.8789, -87.6359, 18f, ago(4))),
    )
    private val policy = Policy(
        appPermissions = mapOf("com.sample.camera" to mapOf("ACCESS_FINE_LOCATION" to "deny")),
        controls = Controls.defaults() + mapOf(
            "no_config_wifi" to true, "no_add_wifi_config" to true, "no_config_mobile_networks" to true,
            "no_airplane_mode" to true, "no_config_tethering" to true, "no_modify_accounts" to true,
        ),
        apps = mapOf(
            "com.sample.messages" to AppState.ALLOWED, "com.sample.camera" to AppState.ALLOWED, "com.sample.music" to AppState.ALLOWED,
            "com.sample.homework" to AppState.ALLOWED, "com.sample.maps" to AppState.ALLOWED, "com.sample.browser" to AppState.BLOCKED,
            "com.sample.videos" to AppState.BLOCKED,
        ),
        pinHash = "set", pinSalt = "set", dnsHost = "family.adguard-dns.com",
    )
    private val inventory = Inventory(
        apps = mapOf(
            "com.sample.messages" to AppInfo("Messages", system = false), "com.sample.camera" to AppInfo("Camera", system = false, versionName = "4.2", permissions = mapOf("CAMERA" to true, "RECORD_AUDIO" to true, "ACCESS_FINE_LOCATION" to false, "READ_MEDIA_IMAGES" to true)),
            "com.sample.music" to AppInfo("Music", system = false), "com.sample.homework" to AppInfo("Homework Helper", system = false),
            "com.sample.maps" to AppInfo("Maps", system = false), "com.sample.browser" to AppInfo("Web Browser", system = false),
            "com.sample.videos" to AppInfo("Video Shorts", system = false), "com.sample.game" to AppInfo("Block Builder Game", system = false),
            "com.sample.phone" to AppInfo("Phone", system = true, essential = true),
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

    private fun deviceTab(name: String, tab: Int, local: Boolean = false, before: () -> Unit = {}) {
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
    @Test fun webLog() {
        val now = 1_700_000_000_000L
        fun page(host: String, title: String, minsAgo: Long) =
            io.github.mrmcyeet.bouncer.core.BrowsePage(host, "https://$host/", title, com.google.firebase.Timestamp(java.util.Date(now - minsAgo * 60_000)))
        val pages = listOf(
            page("youtube.com", "Home - YouTube", 3), page("youtube.com", "Some video - YouTube", 12),
            page("youtube.com", "Another video - YouTube", 40), page("en.wikipedia.org", "Octopus - Wikipedia", 55),
            page("roblox.com", "Roblox", 70), page("roblox.com", "Games - Roblox", 73),
            page("discord.com", "Discord", 90), page("google.com", "cute cat videos - Google Search", 95),
            page("doubleclick.net", "", 96), page("app-measurement.com", "", 97),
        )
        rule.setContent {
            BouncerTheme { Surface(Modifier.fillMaxSize()) {
                io.github.mrmcyeet.bouncer.ui.WebContent(pages = pages, noiseHosts = emptySet(), logOn = true, logActive = true, now = now)
            } }
        }
        rule.waitForIdle()
        rule.onRoot().captureRoboImage("$out/17-web-log.png")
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
    @Test fun onPhoneControlPanel() = deviceTab("8-control-panel-on-her-phone", 0, local = true)

    @Test fun catalogIsConsistent() {
        check(Controls.all.map { it.key }.toSet().size == Controls.all.size) { "duplicate control keys" }
    }
}
