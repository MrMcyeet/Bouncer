package io.github.mrmcyeet.bouncer.manager

import io.github.mrmcyeet.bouncer.core.Controls
import io.github.mrmcyeet.bouncer.core.Hardening
import io.github.mrmcyeet.bouncer.core.DeviceDoc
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
        assertEquals(needs, Hardening.pausedForWatcher(rules, watcherOn = false))
        assertTrue(Hardening.pausedForWatcher(rules, watcherOn = true).isEmpty())
        assertTrue(Hardening.pausedForWatcher(rules.copy(controls = mapOf(Controls.GUARD_FAILSAFE to false)), watcherOn = false).isEmpty())
        assertEquals(setOf(Hardening.CHROME), Hardening.appsNeedingWatcher(Policy(webLog = true)))
        assertFalse(Hardening.guardsOwnSwitch(Policy()))
    }

    @Test fun vpnAppCannotBeWipedFromSettings() {
        assertEquals(listOf("com.nextdns.app"), Hardening.protectedFromUserControl(Policy(vpnPackage = "com.nextdns.app")))
        assertTrue(Hardening.protectedFromUserControl(Policy()).isEmpty())
    }

    @Test fun failsafeIsOnUnlessAParentSwitchedItOff() {
        assertTrue(Hardening.failsafeOn(Policy()))
        assertFalse(Hardening.failsafeOn(Policy(controls = mapOf(Controls.GUARD_FAILSAFE to false))))
    }

    @Test fun resetProtectionFollowsTheLinkedParents() {
        val d = DeviceDoc(managerUids = listOf("a", "b", "c"), managerGoogleIds = mapOf("a" to "111", "b" to "222", "gone" to "999", "c" to "not-a-number"))
        assertEquals(listOf("111", "222"), Hardening.resetAccounts(Policy(), d))
        // A removed parent's account drops off, and so does everyone when it's switched off.
        assertEquals(listOf("222"), Hardening.resetAccounts(Policy(), d.copy(managerUids = listOf("b"))))
        assertTrue(Hardening.resetAccounts(Policy(resetProtection = false), d).isEmpty())
        // Nobody recorded yet: stays on Android's default rather than locking to an empty list.
        assertTrue(Hardening.resetAccounts(Policy(), DeviceDoc(managerUids = listOf("a"))).isEmpty())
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
