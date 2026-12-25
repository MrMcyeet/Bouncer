package io.github.mrmcyeet.bouncer.core

import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import com.google.firebase.firestore.toObject
import kotlinx.coroutines.tasks.await

/** An app named in a [CopyPlan]. */
data class CopyApp(val pkg: String, val label: String)

/** What copying one phone's setup to another will do beyond replacing its settings, so a parent can agree to it first. */
data class CopyPlan(
    /** Parents (uid -> email) who manage the first phone but not the second, and will be added to it. */
    val addParents: Map<String, String> = emptyMap(),
    /** Built-in apps removed from the first phone but still on the second. */
    val remove: List<CopyApp> = emptyList(),
    /** Built-in apps removed from the second phone but present on the first. */
    val restore: List<CopyApp> = emptyList(),
    /** Allowed apps the second phone doesn't have. Their rules are copied and wait for the app to be installed. */
    val missing: List<CopyApp> = emptyList(),
    /** Locks switched on for the first phone that the second phone's Android can't do. */
    val unsupported: List<String> = emptyList(),
    /** The first phone has no parent PIN, so the second keeps the one it has. */
    val keepsPin: Boolean = false,
)

/**
 * Copies everything configured on one phone to another, except its name.
 *
 * The policy is copied field by field as Firestore holds it, not through [Policy], so a setting added in a
 * later version is copied too without anything to remember here.
 */
object ConfigCopy {
    /** Policy fields that hold one entry per app: maps keyed by package, then lists of packages. */
    private val APP_MAPS = listOf("apps", "appPermissions", "blockedScreens", "keepRemoved")
    private val APP_LISTS = listOf("uninstallBlocked", "noMobileData")
    private val PIN = listOf("pinHash", "pinSalt")
    private val META = listOf("updatedAt", "updatedBy")

    private fun Map<String, Any?>.map(field: String) = (this[field] as? Map<*, *>).orEmpty().entries.associate { it.key.toString() to it.value }
    private fun Map<String, Any?>.list(field: String) = (this[field] as? List<*>).orEmpty().map { it.toString() }
    private fun Map<String, Any?>.text(field: String) = this[field] as? String ?: ""

    /**
     * The second phone's new policy: the first phone's, exactly. The one thing kept is what a parent decided
     * about apps the first phone has never had (another maker's camera, say). The first phone has no answer for
     * those, and dropping the old one would pause them.
     */
    fun policy(from: Map<String, Any?>, to: Map<String, Any?>, fromApps: Map<String, AppInfo>): Map<String, Any?> {
        val out = LinkedHashMap(from)
        META.forEach { out.remove(it) }
        val decided = from.map("apps").keys
        // Always-open and removed apps have no allow/block answer on the first phone either.
        val answered = decided + fromApps.filterValues { !it.essential && !it.removed }.keys
        val known = decided + fromApps.keys
        for (f in APP_MAPS) {
            val keep = to.map(f).filterKeys { it !in if (f == "apps") answered else known }
            if (keep.isNotEmpty()) out[f] = keep + from.map(f)
        }
        for (f in APP_LISTS) {
            val keep = to.list(f).filter { it !in known }
            if (keep.isNotEmpty()) out[f] = (from.list(f) + keep).distinct()
        }
        // No PIN isn't a setting worth copying: it would let her choose the PIN on the second phone herself.
        if (from.text("pinHash").isEmpty()) for (f in PIN) if (to.text(f).isNotEmpty()) out[f] = to[f]
        return out
    }

    /**
     * Whether the second phone's record of a request should go. Once the copied policy answers for the app, an
     * old answer must not outlive it: the phone uninstalls an app whose request says it was denied.
     */
    fun dropsRequest(pkg: String, status: String, from: Map<String, Any?>, fromApps: Map<String, AppInfo>): Boolean {
        val decision = from.map("apps")[pkg] as? String ?: AppState.PENDING
        if (decision != AppState.PENDING) return true
        val app = fromApps[pkg]
        return status != AppState.PENDING && app != null && !app.essential && !app.removed
    }

    fun plan(from: DeviceDoc, to: DeviceDoc, fromPolicy: Policy, toPolicy: Policy, fromApps: Map<String, AppInfo>, toApps: Map<String, AppInfo>): CopyPlan {
        fun pick(apps: Map<String, AppInfo>, test: (String, AppInfo) -> Boolean) =
            apps.filter { (pkg, a) -> test(pkg, a) }.map { (pkg, a) -> CopyApp(pkg, a.label.ifBlank { pkg }) }.sortedBy { it.label.lowercase() }
        return CopyPlan(
            addParents = from.managerUids.filter { it !in to.managerUids }.associateWith { from.managerEmails[it] ?: "" },
            remove = pick(toApps) { pkg, a -> a.system && !a.essential && !a.removed && fromApps[pkg]?.removed == true },
            restore = pick(toApps) { pkg, a -> a.removed && fromApps[pkg]?.removed == false },
            missing = pick(fromApps) { pkg, a -> !a.system && !a.removed && fromPolicy.apps[pkg] == AppState.ALLOWED && pkg !in toApps },
            unsupported = Controls.all.filter { fromPolicy.controls[it.key] == true && it.key !in to.capabilities.controls }.map { it.title },
            keepsPin = fromPolicy.pinHash.isEmpty() && toPolicy.pinHash.isNotEmpty(),
        )
    }

    private fun DocumentSnapshot.apps() = toObject<Inventory>()?.apps.orEmpty()
    private fun DocumentSnapshot.policyData() = data ?: error("One of the phones has no settings saved yet. Open it once, then try again.")
    private fun DocumentSnapshot.device() = toObject<DeviceDoc>()?.copy(id = id) ?: error("That phone no longer exists.")

    /** Reads both phones from the server and works out what a copy would do. Changes nothing. */
    suspend fun preview(from: DeviceRepository, to: DeviceRepository): CopyPlan {
        val (a, b) = listOf(from, to).map { r ->
            val policy = r.policyRef.get(Source.SERVER).await().also { it.policyData() }
            Triple(r.deviceRef.get(Source.SERVER).await().device(), policy.toObject<Policy>()!!, r.inventoryRef.get(Source.SERVER).await().apps())
        }
        return plan(a.first, b.first, a.second, b.second, a.third, b.third)
    }

    /**
     * Copies the settings and parents in one step: either all of it is saved or none of it is. Built-in apps
     * are removed and restored afterwards, by commands to the phone.
     */
    suspend fun copy(db: FirebaseFirestore, from: DeviceRepository, to: DeviceRepository, addParents: Map<String, String>, actor: String) {
        val requests = to.requestsRef.get(Source.SERVER).await().documents
        db.runTransaction { tx ->
            val source = tx.get(from.policyRef).policyData()
            val sourceApps = tx.get(from.inventoryRef).apps()
            val target = tx.get(to.policyRef).policyData()
            // No merge: settings the first phone doesn't have go back to their defaults.
            tx.set(to.policyRef, policy(source, target, sourceApps) + mapOf("updatedAt" to FieldValue.serverTimestamp(), "updatedBy" to actor))
            for (d in requests) if (dropsRequest(d.id, d.getString("status") ?: AppState.PENDING, source, sourceApps)) tx.delete(d.reference)
            for ((uid, email) in addParents)
                tx.update(to.deviceRef, FieldPath.of("managerUids"), FieldValue.arrayUnion(uid), FieldPath.of("managerEmails", uid), email)
            null
        }.await()
    }
}
