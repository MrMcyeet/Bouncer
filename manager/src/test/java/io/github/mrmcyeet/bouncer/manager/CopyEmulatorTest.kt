package io.github.mrmcyeet.bouncer.manager

import android.app.Application
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.google.firebase.firestore.SetOptions
import io.github.mrmcyeet.bouncer.core.BouncerFirebase
import io.github.mrmcyeet.bouncer.core.DeviceRepository
import io.github.mrmcyeet.bouncer.ui.CopyProgress
import io.github.mrmcyeet.bouncer.ui.runCopy
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

/**
 * A whole copy through a real Firestore, with a pretend phone answering commands. Skipped unless
 * BOUNCER_FIRESTORE_EMULATOR is host:port of a Firestore emulator with open rules (rules.test.mjs checks the real ones).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class CopyEmulatorTest {
    @Test fun copiesOnePhoneToAnother() {
        val at = System.getenv("BOUNCER_FIRESTORE_EMULATOR").orEmpty()
        assumeTrue(at.isNotEmpty())
        BouncerFirebase.init(ApplicationProvider.getApplicationContext(), "demo-copy", "1:1:android:1", "demo-key")
        val db = BouncerFirebase.db
        db.useEmulator(at.substringBefore(':'), at.substringAfter(':').toInt())
        val from = DeviceRepository("one", { "me" }, db)
        val to = from.otherPhone("two")
        val work = CoroutineScope(Dispatchers.Default).async { withTimeout(45_000) {
            fun app(system: Boolean, removed: Boolean) = mapOf("label" to "L", "system" to system, "removed" to removed)
            val source = mapOf("controls" to mapOf("no_sms" to true), "apps" to mapOf("com.game" to "allowed"), "dnsHost" to "dns.example",
                "chrome" to mapOf("AIModeSettings" to 1L, "URLBlocklist" to listOf("x.com")), "pinHash" to "h", "pinSalt" to "s", "futureField" to 7L)
            from.deviceRef.set(mapOf("name" to "One", "managerUids" to listOf("me", "p2"), "managerEmails" to mapOf("me" to "me@x", "p2" to "p2@x.com"))).await()
            from.policyRef.set(source).await()
            from.inventoryRef.set(mapOf("apps" to mapOf("com.bloat" to app(true, true), "com.game" to app(false, false)))).await()
            to.deviceRef.set(mapOf("name" to "Two", "managerUids" to listOf("me"), "managerEmails" to mapOf("me" to "me@x"))).await()
            to.policyRef.set(mapOf("vpnPackage" to "old.vpn", "apps" to mapOf("com.game" to "blocked", "maker.camera" to "allowed"))).await()
            to.inventoryRef.set(mapOf("apps" to mapOf("com.bloat" to app(true, false), "com.game" to app(false, false)))).await()
            to.requestsRef.document("com.game").set(mapOf("packageName" to "com.game", "status" to "blocked", "source" to "install")).await()

            val asked = CopyOnWriteArrayList<String>()
            to.commandsRef.whereEqualTo("state", "new").addSnapshotListener { s, _ ->
                s?.documentChanges?.filter { it.type == com.google.firebase.firestore.DocumentChange.Type.ADDED }?.forEach { c ->
                    val type = c.document.getString("type")!!
                    asked += type + c.document.getString("arg")
                    c.document.reference.set(mapOf("state" to if (type == "sync") "done" else "failed", "result" to "refused"), SetOptions.merge())
                }
            }

            val plan = from.previewCopyTo(to)
            assertEquals(listOf("com.bloat"), plan.remove.map { it.pkg })
            var last: CopyProgress? = null
            runCopy(from, to, plan) { last = it }

            val policy = to.policyRef.get().await().data!!
            assertEquals(source + ("apps" to mapOf("com.game" to "allowed", "maker.camera" to "allowed")), policy - listOf("updatedAt", "updatedBy"))
            assertEquals("me", policy["updatedBy"])
            assertFalse(to.requestsRef.document("com.game").get().await().exists())
            val phone = to.deviceRef.get().await()
            assertEquals("Two", phone.getString("name"))
            assertEquals(listOf("me", "p2"), phone.get("managerUids"))
            assertEquals(mapOf("me" to "me@x", "p2" to "p2@x.com"), phone.get("managerEmails"))
            assertEquals(listOf("sync", "uninstall_appcom.bloat"), asked.toList())
            assertTrue(last!!.done); assertFalse(last!!.failed); assertEquals(listOf("L: refused"), last!!.notes)
            assertEquals(source, from.policyRef.get().await().data) // the first phone is untouched
        } }
        // Firestore calls listeners on the main thread, which is this one.
        while (!work.isCompleted) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20) }
        runBlocking { work.await() }
    }
}
