package io.github.mrmcyeet.bouncer.manager

import io.github.mrmcyeet.bouncer.core.KeptRemoved
import io.github.mrmcyeet.bouncer.core.KeptRemoved.Presence
import io.github.mrmcyeet.bouncer.core.Policy
import org.junit.Assert.assertEquals
import org.junit.Test

class KeptRemovedTest {
    private val phone = mutableMapOf<String, Presence>()
    private fun at(pkg: String) = phone[pkg] ?: Presence.OTHER
    private var keep = mapOf<String, Boolean>()
    /** What the phone does on every pass: note changes, then look for apps to remove again. */
    private fun pass(vararg known: String): List<String> {
        for ((pkg, v) in KeptRemoved.changes(keep, known.toSet(), ::at)) keep = if (v == null) keep - pkg else keep + (pkg to v)
        assertEquals("must settle", emptyMap<String, Boolean?>(), KeptRemoved.changes(keep, known.toSet(), ::at))
        return KeptRemoved.cameBack(Policy(keepRemoved = keep), emptySet(), ::at)
    }

    @Test fun removedAppIsRemovedAgainAfterAnUpdate() {
        phone["store"] = Presence.INSTALLED
        assertEquals(emptyList<String>(), pass("store"))
        phone["store"] = Presence.REMOVED
        assertEquals(emptyList<String>(), pass("store"))
        phone["store"] = Presence.INSTALLED // the system update
        assertEquals(listOf("store"), pass("store"))
        phone["store"] = Presence.REMOVED
        assertEquals(emptyList<String>(), pass("store"))
        phone["store"] = Presence.INSTALLED // and the next one
        assertEquals(listOf("store"), pass("store"))
    }

    @Test fun restoredAppStaysUntilRemovedAgain() {
        phone["files"] = Presence.REMOVED; pass("files")
        keep = keep + ("files" to false) // Restore, Allow, or the switch turned off
        assertEquals(emptyList<String>(), pass("files"))
        assertEquals(false, keep["files"]) // not switched back on while it's still away
        phone["files"] = Presence.INSTALLED
        assertEquals(emptyList<String>(), pass("files"))
        phone["files"] = Presence.REMOVED; pass("files")
        phone["files"] = Presence.INSTALLED
        assertEquals(listOf("files"), pass("files"))
    }

    @Test fun neverTouchesTheseApps() {
        phone += mapOf("home" to Presence.INSTALLED, "vpn" to Presence.INSTALLED, "hidden" to Presence.OTHER, "bloat" to Presence.INSTALLED)
        val p = Policy(keepRemoved = phone.mapValues { true }, vpnPackage = "vpn")
        assertEquals(listOf("bloat"), KeptRemoved.cameBack(p, setOf("home"), ::at))
    }

    @Test fun ignoresRemovedAppsNobodyKnowsAbout() {
        phone["factory.leftover"] = Presence.REMOVED
        assertEquals(emptyMap<String, Boolean?>(), KeptRemoved.changes(emptyMap(), setOf("store"), ::at))
    }
}
