package io.github.mrmcyeet.bouncer.manager

import io.github.mrmcyeet.bouncer.core.ScreenRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenRulesTest {
    @Test fun settingsRuleFollowsRenames() {
        val rules = listOf(ScreenRules.SETTINGS)
        for (c in listOf("a.app.settings.SettingsActivity", "a.app.Shell_SettingsActivity", "a.UserPreferencesActivity"))
            assertTrue(c, ScreenRules.isBlocked(c, rules))
        // Only the screen's own name counts, not the folder it lives in.
        for (c in listOf("a.app.settings.AboutActivity", "a.app.HomeActivity", "a.app.WatchWhileActivity"))
            assertFalse(c, ScreenRules.isBlocked(c, rules))
    }

    @Test fun namedScreenIsExact() {
        assertTrue(ScreenRules.isBlocked("a.XActivity", listOf("a.XActivity")))
        assertFalse(ScreenRules.isBlocked("a.XActivity2", listOf("a.XActivity")))
        assertFalse(ScreenRules.isBlocked("a.XActivity", emptyList()))
    }

    @Test fun titles() {
        assertEquals("Watch history", ScreenRules.title("a.b.Shell_WatchHistoryActivity"))
        assertEquals("Settings", ScreenRules.title("a.b.SettingsActivity"))
        assertEquals("QR code", ScreenRules.title("a.b.QRCodeActivity"))
        assertEquals("Activity", ScreenRules.title("a.b.Activity"))
    }
}
