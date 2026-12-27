package io.github.mrmcyeet.bouncer.manager

import com.google.firebase.Timestamp
import com.google.firebase.firestore.util.CustomClassMapper
import io.github.mrmcyeet.bouncer.core.AppInfo
import io.github.mrmcyeet.bouncer.core.AppState
import io.github.mrmcyeet.bouncer.core.Capabilities
import io.github.mrmcyeet.bouncer.core.ConfigCopy
import io.github.mrmcyeet.bouncer.core.DeviceDoc
import io.github.mrmcyeet.bouncer.core.Policy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ConfigCopyTest {
    /** A policy with every field set to something other than its default. */
    private val full = Policy(
        controls = mapOf("no_config_wifi" to true, "no_sms" to false), apps = mapOf("a" to "allowed", "b" to "blocked", "c" to "disabled"),
        dnsHost = "dns.example", vpnPackage = "v", vpnLockdown = false, appPermissions = mapOf("a" to mapOf("CAMERA" to "deny")),
        uninstallBlocked = listOf("a"), noMobileData = listOf("a"), webLog = true, webNoiseHosts = listOf("ads.example"),
        chrome = mapOf("AIModeSettings" to 1L, "URLBlocklist" to listOf("x.com")), blockedScreens = mapOf("a" to listOf("*settings")), keepRemoved = mapOf("bloat" to true),
        chromeAiModeOff = true, chromeGeminiOff = true, chromeBlockedUrls = listOf("y.com"),
        uninstallDenied = false, resetProtection = false, pinHash = "h", pinSalt = "s", biometricUnlock = true, updatedAt = Timestamp.now(), updatedBy = "p1",
    )
    @Suppress("UNCHECKED_CAST")
    private fun raw(p: Policy) = CustomClassMapper.convertToPlainJavaTypes(p) as Map<String, Any?>
    private fun app(system: Boolean = false, essential: Boolean = false, removed: Boolean = false) = AppInfo("L", system = system, essential = essential, removed = removed)

    @Test fun copiesEveryField() {
        val defaults = raw(Policy())
        val unset = raw(full).filter { (k, v) -> v == defaults[k] }.keys
        assertEquals("give new Policy fields a value in this test", emptySet<String>(), unset)
        val copied = ConfigCopy.policy(raw(full), raw(Policy(dnsHost = "old", apps = mapOf("a" to "blocked"))), emptyMap())
        assertEquals(raw(full) - listOf("updatedAt", "updatedBy"), copied)
    }

    @Test fun copiesFieldsThisVersionDoesNotKnow() =
        assertEquals("x", ConfigCopy.policy(raw(full) + ("fromTheFuture" to "x"), raw(Policy()), emptyMap())["fromTheFuture"])

    @Test fun secondPhonesOwnSettingsAreReplacedNotMixed() {
        val copied = ConfigCopy.policy(mapOf("controls" to mapOf("k1" to true)), raw(full), emptyMap())
        assertEquals(mapOf("k1" to true), copied["controls"])
        assertFalse("dnsHost" in copied); assertFalse("chrome" in copied); assertFalse("biometricUnlock" in copied)
    }

    @Test fun keepsAnswersOnlyForAppsTheFirstPhoneNeverHad() {
        val to = raw(Policy(
            apps = mapOf("a" to "blocked", "waiting" to "allowed", "maker.camera" to "allowed", "dialer" to "allowed"),
            appPermissions = mapOf("a" to mapOf("X" to "deny"), "waiting" to mapOf("X" to "deny"), "maker.camera" to mapOf("X" to "deny")),
            uninstallBlocked = listOf("waiting", "maker.camera"),
        ))
        // "waiting" is on the first phone with no answer yet; "dialer" is always open there, so it has none either.
        val copied = ConfigCopy.policy(raw(full), to, mapOf("a" to app(), "waiting" to app(), "dialer" to app(essential = true)))
        assertEquals(full.apps + mapOf("maker.camera" to "allowed", "dialer" to "allowed"), copied["apps"])
        assertEquals(full.appPermissions + mapOf("maker.camera" to mapOf("X" to "deny")), copied["appPermissions"])
        assertEquals(listOf("a", "maker.camera"), copied["uninstallBlocked"])
    }

    @Test fun neverWipesTheSecondPhonesPin() {
        val copied = ConfigCopy.policy(raw(full.copy(pinHash = "", pinSalt = "")), raw(Policy(pinHash = "h2", pinSalt = "s2")), emptyMap())
        assertEquals("h2", copied["pinHash"]); assertEquals("s2", copied["pinSalt"])
    }

    @Test fun oldAnswersToRequestsDoNotOutliveTheCopy() {
        val apps = mapOf("a" to app(), "waiting" to app())
        fun drops(pkg: String, status: String) = ConfigCopy.dropsRequest(pkg, status, raw(full), apps)
        assertTrue(drops("a", AppState.BLOCKED))        // denied there, allowed here: must not be uninstalled later
        assertTrue(drops("a", AppState.PENDING))        // answered by the copy
        assertTrue(drops("waiting", AppState.BLOCKED))
        assertFalse(drops("waiting", AppState.PENDING)) // still needs an answer
        assertFalse(drops("other", AppState.BLOCKED))   // the second phone's own app, its answer is kept
    }

    @Test fun planListsWhatElseHappens() {
        val plan = ConfigCopy.plan(
            DeviceDoc("1", managerUids = listOf("me", "p2"), managerEmails = mapOf("me" to "me@x", "p2" to "p2@x")),
            DeviceDoc("2", managerUids = listOf("me", "p3"), capabilities = Capabilities(listOf("no_sms"))),
            Policy(controls = mapOf("no_sms" to true, "no_config_wifi" to true), apps = mapOf("game" to "allowed", "denied" to "blocked")), Policy(pinHash = "h"),
            mapOf("bloat" to app(true, removed = true), "vital" to app(true, removed = true), "back" to app(true), "game" to app(), "denied" to app()),
            mapOf("bloat" to app(true), "vital" to app(true, essential = true), "back" to app(true, removed = true), "own" to app(true), "ownRemoved" to app(true, removed = true)),
        )
        assertEquals(mapOf("p2" to "p2@x"), plan.addParents)
        assertEquals(listOf("bloat"), plan.remove.map { it.pkg })
        assertEquals(listOf("back"), plan.restore.map { it.pkg })
        assertEquals(listOf("game"), plan.missing.map { it.pkg })
        assertEquals(1, plan.unsupported.size)
        assertTrue(plan.keepsPin)
    }
}
