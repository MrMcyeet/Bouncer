package io.github.mrmcyeet.bouncer.manager

import com.google.firebase.Timestamp
import com.google.firebase.firestore.util.CustomClassMapper
import io.github.mrmcyeet.bouncer.core.AppInfo
import io.github.mrmcyeet.bouncer.core.AppRequest
import io.github.mrmcyeet.bouncer.core.BrowsePage
import io.github.mrmcyeet.bouncer.core.Capabilities
import io.github.mrmcyeet.bouncer.core.Command
import io.github.mrmcyeet.bouncer.core.DeviceDoc
import io.github.mrmcyeet.bouncer.core.DeviceStatus
import io.github.mrmcyeet.bouncer.core.Inventory
import io.github.mrmcyeet.bouncer.core.LocationFix
import io.github.mrmcyeet.bouncer.core.Pairing
import io.github.mrmcyeet.bouncer.core.Policy
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Checks Firestore's own mapper can read every document shape the two apps write. */
@RunWith(RobolectricTestRunner::class)
class ModelMappingTest {
    private inline fun <reified T : Any> read(map: Map<String, Any?>): T = CustomClassMapper.convertToCustomClass(map, T::class.java, null)
    private inline fun <reified T : Any> roundTrip(v: T) = assertEquals(v, read<T>(@Suppress("UNCHECKED_CAST") (CustomClassMapper.convertToPlainJavaTypes(v) as Map<String, Any?>)))
    private val now = Timestamp.now()

    @Test fun deviceDocAsThePhoneWritesIt() {
        val d: DeviceDoc = read(mapOf(
            "manufacturer" to "motorola", "model" to "moto g", "sdkInt" to 34L, "agentVersion" to "0.4.0",
            "capabilities" to mapOf("controls" to listOf("no_config_wifi"), "canDisableStatusBar" to true),
            "name" to "moto g", "deviceUid" to "u1", "managerUids" to listOf("p1"), "managerEmails" to mapOf("p1" to "a@x"),
            "enrollCode" to "CODE", "joinCode" to "J", "createdAt" to null,
            "status" to mapOf(
                "isDeviceOwner" to true, "failures" to mapOf("x" to "y"), "alarmOn" to false, "webLogOn" to true, "batteryPercent" to 80L,
                "lastSeen" to now, "appliedAt" to null,
                "location" to mapOf("lat" to 1.5, "lng" to 2.5, "accuracyMeters" to 12.0, "at" to now),
            ),
        ))
        assertEquals("moto g", d.model); assertEquals(34, d.sdkInt); assertEquals(listOf("p1"), d.managerUids)
        assertEquals(true, d.capabilities.canDisableStatusBar)
        assertEquals(true, d.status.isDeviceOwner); assertEquals(80, d.status.batteryPercent)
        assertEquals(12f, d.status.location!!.accuracyMeters); assertEquals(now, d.status.lastSeen)
    }

    @Test fun policyAsWritten() {
        val p: Policy = read(mapOf("controls" to mapOf("no_config_wifi" to true), "apps" to mapOf("a.b" to "allowed"),
            "uninstallDenied" to false, "updatedAt" to null, "updatedBy" to "u1", "dnsHost" to "h", "vpnPackage" to "v", "vpnLockdown" to false, "futureField" to 1L))
        assertEquals(true, p.controls["no_config_wifi"]); assertEquals("allowed", p.apps["a.b"])
        assertEquals(false, p.uninstallDenied); assertEquals(false, p.vpnLockdown); assertEquals("h", p.dnsHost)
    }

    /** Every lock must use a name Android really has; a wrong name is silently ignored by the phone. */
    @Test fun lockNamesAreRealAndroidNames() {
        val real = android.os.UserManager::class.java.fields.filter { it.name.startsWith("DISALLOW_") }.map { it.get(null) as String }.toSet()
        val hiddenFromApps = setOf("no_add_clone_profile") // exists in Android but isn't in the public list
        val wrong = io.github.mrmcyeet.bouncer.core.Controls.all
            .filter { it.kind == io.github.mrmcyeet.bouncer.core.ControlKind.USER_RESTRICTION }
            .map { io.github.mrmcyeet.bouncer.core.Controls.restrictionName(it.key) }
            .filter { it !in real && it !in hiddenFromApps }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test fun roundTrips() {
        roundTrip(Policy(controls = mapOf("a" to true), apps = mapOf("b" to "blocked"), appPermissions = mapOf("a.b" to mapOf("CAMERA" to "grant")), uninstallBlocked = listOf("a.b"), noMobileData = listOf("c.d"), blockedScreens = mapOf("a.b" to listOf("*settings", "a.b.XActivity")), keepRemoved = mapOf("a.b" to true, "c.d" to false), webLog = true, webNoiseHosts = listOf("x.com"), chrome = mapOf("AIModeSettings" to 1L, "ForceGoogleSafeSearch" to true, "URLBlocklist" to listOf("google.com/ai"), "HomepageLocation" to "x"), pinHash = "h", biometricUnlock = true, updatedAt = now))
        roundTrip(DeviceDoc(name = "n", sdkInt = 3, capabilities = Capabilities(listOf("a"), true),
            status = DeviceStatus(lastSeen = now, appliedAt = now, isDeviceOwner = true, failures = mapOf("a" to "b"), batteryPercent = 5, pendingCount = 2, location = null, alarmOn = true, webLogOn = true, lastCrash = "trace")))
        roundTrip(Inventory(mapOf("a.b" to AppInfo("L", true, "1", 5L, true, true, true)), now))
        roundTrip(io.github.mrmcyeet.bouncer.core.AppScreens(listOf(io.github.mrmcyeet.bouncer.core.AppScreen("a.b.C", "C", true)), listOf("a.b.C"), now))
        roundTrip(AppRequest("p", "l", "ask", "n", "allowed", now, "d", now))
        roundTrip(Command("lock", "a", "c", now, "done", "r"))
        roundTrip(Pairing("d", "c", "e", now))
        roundTrip(BrowsePage("youtube.com", "https://youtube.com/", "Home", now))
    }
}
