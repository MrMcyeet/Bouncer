package io.github.mrmcyeet.bouncer.manager

import io.github.mrmcyeet.bouncer.core.Controls
import io.github.mrmcyeet.bouncer.core.Hardening
import io.github.mrmcyeet.bouncer.core.PinLockout
import io.github.mrmcyeet.bouncer.core.Policy
import io.github.mrmcyeet.bouncer.core.ScreenRules
import io.github.mrmcyeet.bouncer.core.UrlRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Each test is a way round Bouncer that must stay closed. */
class HardeningTest {
    @Test fun forcedDnsAlsoLocksVpnSettings() {
        assertEquals(setOf(Controls.LOCK_PRIVATE_DNS, Controls.LOCK_VPN), Hardening.forcedControls(Policy(dnsHost = "abc.dns.nextdns.io")))
        assertEquals(setOf(Controls.LOCK_VPN), Hardening.forcedControls(Policy(vpnPackage = "com.nextdns.app")))
        assertTrue(Hardening.forcedControls(Policy()).isEmpty())
    }

    @Test fun chromeOwnDnsIsOffWhileTheWebIsFiltered() {
        assertEquals("off", Hardening.chromeSettings(Policy(dnsHost = "abc.dns.nextdns.io"))["DnsOverHttpsMode"])
        assertEquals("off", Hardening.chromeSettings(Policy(vpnPackage = "com.nextdns.app"))["DnsOverHttpsMode"])
        assertFalse("DnsOverHttpsMode" in Hardening.chromeSettings(Policy()))
        // A parent's own choice wins.
        assertEquals("automatic", Hardening.chromeSettings(Policy(dnsHost = "x.example", chrome = mapOf("DnsOverHttpsMode" to "automatic")))["DnsOverHttpsMode"])
    }

    @Test fun appsPauseWhenAccessibilityIsOffOnlyIfAsked() {
        val rules = Policy(
            blockedScreens = mapOf("com.google.android.youtube" to listOf(ScreenRules.SETTINGS), "com.other" to emptyList()),
            chrome = mapOf("URLBlocklist" to listOf("reddit.com/answers")),
        )
        val needs = setOf("com.google.android.youtube", Hardening.CHROME)
        assertEquals(needs, Hardening.appsNeedingWatcher(rules))
        assertTrue(Hardening.guardsOwnSwitch(rules))
        assertTrue(Hardening.pausedForWatcher(rules, watcherOn = false).isEmpty())
        val failsafe = rules.copy(controls = mapOf(Controls.GUARD_FAILSAFE to true))
        assertEquals(needs, Hardening.pausedForWatcher(failsafe, watcherOn = false))
        assertTrue(Hardening.pausedForWatcher(failsafe, watcherOn = true).isEmpty())
        assertEquals(setOf(Hardening.CHROME), Hardening.appsNeedingWatcher(Policy(webLog = true)))
        assertFalse(Hardening.guardsOwnSwitch(Policy()))
    }

    @Test fun vpnAppCannotBeWipedFromSettings() {
        assertEquals(listOf("com.nextdns.app"), Hardening.protectedFromUserControl(Policy(vpnPackage = "com.nextdns.app")))
        assertTrue(Hardening.protectedFromUserControl(Policy()).isEmpty())
    }

    @Test fun firstPinOnThePhoneOnlyBeforeAParentIsLinked() {
        assertTrue(Hardening.canSetFirstPinOnPhone(Policy(), managerCount = 0))
        assertFalse(Hardening.canSetFirstPinOnPhone(Policy(), managerCount = 1))
        assertFalse(Hardening.canSetFirstPinOnPhone(Policy(pinHash = "h", pinSalt = "s"), managerCount = 0))
    }

    @Test fun failsafeIsOnForNewPhones() {
        assertTrue(Controls.defaults()[Controls.GUARD_FAILSAFE] == true)
    }

    @Test fun pinLockoutSurvivesClockChanges() {
        assertEquals(0L, PinLockout.waitMs(4))
        assertEquals(30_000L, PinLockout.waitMs(5))
        assertEquals(60_000L, PinLockout.waitMs(6))
        assertEquals(30_000L shl 7, PinLockout.waitMs(50))
        val t = 1_000_000_000L
        assertEquals(0L, PinLockout.remainingMs(3, t, t))
        assertEquals(30_000L, PinLockout.remainingMs(5, t, t))
        assertEquals(10_000L, PinLockout.remainingMs(5, t, t + 20_000))
        assertEquals(0L, PinLockout.remainingMs(5, t, t + 30_000))
        // Clock moved back a day: the full wait applies again rather than none.
        assertEquals(30_000L, PinLockout.remainingMs(5, t, t - 86_400_000))
    }

    @Test fun addressRulesIgnoreSpellingTricks() {
        val rule = "reddit.com/answers"
        assertTrue(UrlRules.matches(rule, "reddit.com/Answers"))
        assertTrue(UrlRules.matches(rule, "reddit.com/%61nswers"))
        assertTrue(UrlRules.matches(rule, "reddit.com//answers"))
        assertTrue(UrlRules.matches(rule, "https://reddit.com./answers"))
        assertTrue(UrlRules.matches(rule, "https://user:pw@www.reddit.com/answers"))
        assertTrue(UrlRules.matches(rule, "REDDIT.COM/answers/x"))
        assertFalse(UrlRules.matches(rule, "reddit.com/r/all"))
        assertFalse(UrlRules.matches(rule, "reddit.com/100%"))
        assertTrue(UrlRules.matches("google.com/search?udm=50", "google.com/search?q=a&UDM=50"))
        assertTrue(UrlRules.matches("google.com/search?udm=50", "google.com/search?q=a&udm%3D50"))
        assertTrue(UrlRules.isBlocked("reddit.com/ANSWERS", listOf(rule), emptyList()))
    }

    @Test fun passThroughSitesAreJudgedByThePageBehindThem() {
        val blocked = listOf("youtube.com", "reddit.com/answers")
        assertTrue(UrlRules.isBlocked("youtube-com.translate.goog/watch?v=1&_x_tr_sl=auto", blocked, emptyList()))
        assertTrue(UrlRules.isBlocked("https://www-reddit-com.translate.goog/answers?_x_tr_tl=en", blocked, emptyList()))
        assertFalse(UrlRules.isBlocked("www-reddit-com.translate.goog/r/cats", blocked, emptyList()))
        assertEquals("my-site.example.org/a", UrlRules.targets("my--site-example-org.translate.goog/a").last())
        assertTrue(UrlRules.isBlocked("web.archive.org/web/2024/https://www.youtube.com/feed", blocked, emptyList()))
        assertTrue(UrlRules.isBlocked("12ft.io/proxy?q=https%3A%2F%2Fyoutube.com%2Fwatch", blocked, emptyList()))
        assertTrue(UrlRules.isBlocked("someproxy.example/browse?url=http://m.youtube.com/", blocked, emptyList()))
        assertFalse(UrlRules.isBlocked("web.archive.org/web/2024/https://example.org/", blocked, emptyList()))
        assertTrue(UrlRules.isBlocked("translate.google.com/translate?sl=auto&u=https://youtube.com&x=1", blocked, emptyList()))
        assertTrue(UrlRules.isBlocked("translate.yandex.com/translate?url=https%3A%2F%2Fwww.reddit.com%2Fanswers&lang=en", blocked, emptyList()))
        assertFalse(UrlRules.isBlocked("wikipedia-org.translate.goog/wiki/Cat", blocked, emptyList()))
        // An allowed page stays allowed through a pass-through too.
        assertFalse(UrlRules.isBlocked("youtube-com.translate.goog/kids", blocked, listOf("youtube.com/kids")))
    }
}
