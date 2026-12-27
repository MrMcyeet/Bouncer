package io.github.mrmcyeet.bouncer.core

import com.google.firebase.Timestamp
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.snapshots
import com.google.firebase.firestore.toObject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.concurrent.ConcurrentHashMap

/** Paths used by every part of Bouncer. Keep in sync with firestore.rules. */
object Paths {
    const val DEVICES = "devices"
    const val PAIRING = "pairing"
}

/**
 * Reads and changes one managed phone. Used by the manager app, and by the phone's own
 * control panel, so both stay in sync through Firestore (which also queues writes offline).
 */
class DeviceRepository(
    val deviceId: String,
    private val actor: () -> String,
    private val db: FirebaseFirestore = BouncerFirebase.db,
) {
    val deviceRef = db.collection(Paths.DEVICES).document(deviceId)
    val policyRef = deviceRef.collection("config").document("policy")
    val inventoryRef = deviceRef.collection("inventory").document("apps")
    val requestsRef = deviceRef.collection("requests")
    val commandsRef = deviceRef.collection("commands")
    val iconsRef = deviceRef.collection("icons")
    val webRef = deviceRef.collection("web")
    val screensRef = deviceRef.collection("screens")

    fun device(): Flow<DeviceDoc?> = deviceRef.snapshots().map { s -> s.toObject<DeviceDoc>()?.copy(id = s.id) }.quiet()
    fun policy(): Flow<Policy> = policyRef.snapshots().map { it.toObject<Policy>() ?: Policy() }.quiet()
    fun inventory(): Flow<Inventory> = inventoryRef.snapshots().map { it.toObject<Inventory>() ?: Inventory() }.quiet()
    fun requests(): Flow<List<AppRequest>> = requestsRef.orderBy("createdAt", Query.Direction.DESCENDING).limit(100)
        .snapshots().map { q ->
            // Skip records that only hold a parent's decision (made from the Apps tab) with no request behind them.
            q.documents.mapNotNull { it.toObject<AppRequest>() }.filter { it.packageName.isNotBlank() }.distinctBy { it.packageName }
        }.quiet()
    fun commands(): Flow<List<Pair<String, Command>>> = commandsRef.orderBy("createdAt", Query.Direction.DESCENDING).limit(20)
        .snapshots().map { q -> q.documents.mapNotNull { d -> d.toObject<Command>()?.let { d.id to it } } }.quiet()

    /** The screens inside [pkg], once the phone has listed them. */
    fun screens(pkg: String): Flow<AppScreens?> = screensRef.document(pkg).snapshots().map { it.toObject<AppScreens>() }.quiet()

    /** A failed listener must never close the app; the screen just keeps its last values. */
    private fun <T> Flow<T>.quiet(): Flow<T> = catch { CrashLog.record(it) }

    /** The most recent web pages, newest first. */
    fun browsing(limit: Long = 2000): Flow<List<BrowsePage>> =
        webRef.orderBy("at", Query.Direction.DESCENDING).limit(limit).snapshots()
            .map { q -> q.documents.mapNotNull { it.toObject<BrowsePage>() } }.quiet()

    /** The phone adds one page to the log. */
    suspend fun logPage(host: String, url: String, title: String) {
        webRef.add(mapOf("host" to host, "url" to url, "title" to title, "at" to FieldValue.serverTimestamp())).await()
    }

    /** Hide or show a host in the log (the "noise" filter). A parent action. */
    suspend fun setWebNoise(host: String, noise: Boolean) =
        mergePolicy(mapOf("webNoiseHosts" to if (noise) FieldValue.arrayUnion(host) else FieldValue.arrayRemove(host)))

    suspend fun setWebLog(on: Boolean) = mergePolicy(mapOf("webLog" to on))

    /** Drops web-log pages older than [days] so it can't grow without bound. */
    suspend fun trimBrowsing(days: Int = 30) {
        val cutoff = Timestamp(java.util.Date(System.currentTimeMillis() - days * 24L * 3600 * 1000))
        while (true) {
            val snap = webRef.whereLessThan("at", cutoff).orderBy("at").limit(400).get().await()
            if (snap.isEmpty) break
            val batch = db.batch(); snap.documents.forEach { batch.delete(it.reference) }; batch.commit().await()
            if (snap.size() < 400) break
        }
    }

    /** Clears the whole web log. */
    suspend fun clearBrowsing() {
        var last: com.google.firebase.firestore.DocumentSnapshot? = null
        while (true) {
            var q = webRef.orderBy("at").limit(400)
            if (last != null) q = q.startAfter(last)
            val snap = q.get().await()
            if (snap.isEmpty) break
            val batch = db.batch()
            snap.documents.forEach { batch.delete(it.reference) }
            batch.commit().await()
            if (snap.size() < 400) break
            last = snap.documents.last()
        }
    }

    private val iconCache = ConcurrentHashMap<String, String>()
    suspend fun icon(pkg: String): String? {
        iconCache[pkg]?.let { return it }
        return runCatching { iconsRef.document(pkg).get().await().getString("png") }.getOrNull()?.also { iconCache[pkg] = it }
    }

    private fun meta() = mapOf("updatedAt" to FieldValue.serverTimestamp(), "updatedBy" to actor())

    private suspend fun mergePolicy(data: Map<String, Any?>) {
        policyRef.set(data + meta(), SetOptions.merge()).await()
    }

    suspend fun setControl(key: String, restricted: Boolean) = mergePolicy(mapOf("controls" to mapOf(key to restricted)))

    suspend fun setAppState(pkg: String, state: String) {
        val batch = db.batch()
        batch.set(policyRef, mapOf("apps" to mapOf(pkg to state)) + mayComeBack(mapOf(pkg to state)) + meta(), SetOptions.merge())
        if (state != AppState.PENDING) {
            batch.set(requestsRef.document(pkg), mapOf(
                "status" to state, "decidedBy" to actor(), "decidedAt" to FieldValue.serverTimestamp(),
            ), SetOptions.merge())
        }
        batch.commit().await()
    }

    /** Allowing an app also means it may be on the phone, even if it was removed before. */
    private fun mayComeBack(states: Map<String, String>): Map<String, Any> =
        states.filterValues { it == AppState.ALLOWED }.keys.takeIf { it.isNotEmpty() }
            ?.let { pkgs -> mapOf("keepRemoved" to pkgs.associateWith { false }) }.orEmpty()

    /** Whether built-in app [pkg] is removed again when a system update brings it back. */
    suspend fun setKeepRemoved(pkg: String, on: Boolean) = mergePolicy(mapOf("keepRemoved" to mapOf(pkg to on)))

    /**
     * The phone's own notes on removed apps; null drops an entry. Doesn't wait for the server, so it can't
     * hold anything up while the phone is offline.
     */
    fun noteKeepRemoved(entries: Map<String, Boolean?>) {
        if (entries.isEmpty()) return
        policyRef.set(mapOf("keepRemoved" to entries.mapValues { it.value ?: FieldValue.delete() }) + meta(), SetOptions.merge())
    }

    /** Fixes one permission of one app to [state] ([PermState]), or hands it back to her when null. */
    suspend fun setAppPermission(pkg: String, perm: String, state: String?) {
        if (state != null) mergePolicy(mapOf("appPermissions" to mapOf(pkg to mapOf(perm to state))))
        else policyRef.update(
            com.google.firebase.firestore.FieldPath.of("appPermissions", pkg, perm), FieldValue.delete(),
            "updatedAt", FieldValue.serverTimestamp(), "updatedBy", actor(),
        ).await()
    }

    /** Adds or removes [pkg] in one of the per-app lists ("uninstallBlocked", "noMobileData"). */
    suspend fun setAppFlag(list: String, pkg: String, on: Boolean) =
        mergePolicy(mapOf(list to if (on) FieldValue.arrayUnion(pkg) else FieldValue.arrayRemove(pkg)))

    /** Blocks or unblocks one screen inside [pkg]. [rule] is a class name or [ScreenRules.SETTINGS]. */
    suspend fun setScreenBlocked(pkg: String, rule: String, on: Boolean) =
        mergePolicy(mapOf("blockedScreens" to mapOf(pkg to if (on) FieldValue.arrayUnion(rule) else FieldValue.arrayRemove(rule))))

    /** Drops everything Bouncer remembers about an app that isn't on the phone: its request and its allow/block state. */
    suspend fun forgetApp(pkg: String) {
        val batch = db.batch()
        batch.delete(requestsRef.document(pkg))
        batch.update(policyRef, com.google.firebase.firestore.FieldPath.of("apps", pkg), FieldValue.delete(),
            com.google.firebase.firestore.FieldPath.of("appPermissions", pkg), FieldValue.delete(),
            com.google.firebase.firestore.FieldPath.of("blockedScreens", pkg), FieldValue.delete(),
            com.google.firebase.firestore.FieldPath.of("keepRemoved", pkg), FieldValue.delete())
        batch.commit().await()
    }

    suspend fun setAppStates(states: Map<String, String>) = mergePolicy(mapOf("apps" to states) + mayComeBack(states))

    suspend fun setDns(host: String) = mergePolicy(mapOf("dnsHost" to host.trim().lowercase()))
    suspend fun setVpn(pkg: String, lockdown: Boolean) = mergePolicy(mapOf("vpnPackage" to pkg, "vpnLockdown" to lockdown))
    /**
     * Sets one Chrome policy, or clears it when [value] is null. [current] is the policy as loaded, so the
     * older switches move into the new map the first time anything changes.
     */
    suspend fun setChromePolicy(current: Policy, name: String, value: Any?) {
        val map = HashMap<String, Any>(current.chromeSettings().filterKeys { it !in current.chrome })
        map[name] = value ?: FieldValue.delete()
        mergePolicy(mapOf("chrome" to map, "chromeAiModeOff" to false, "chromeGeminiOff" to false, "chromeBlockedUrls" to emptyList<String>()))
    }
    suspend fun setUninstallDenied(value: Boolean) = mergePolicy(mapOf("uninstallDenied" to value))
    suspend fun setResetProtection(value: Boolean) = mergePolicy(mapOf("resetProtection" to value))

    /** Records the signed-in parent's Google account number, which reset protection needs. */
    suspend fun noteGoogleId(uid: String, googleId: String) { deviceRef.update("managerGoogleIds.$uid", googleId).await() }


    suspend fun rename(name: String) { deviceRef.update("name", name.trim()).await() }

    /** Returns the new command's id, which [command] can follow. */
    suspend fun sendCommand(type: String, arg: String = ""): String = commandsRef.add(mapOf(
        "type" to type, "arg" to arg, "createdBy" to actor(),
        "createdAt" to FieldValue.serverTimestamp(), "state" to "new", "result" to "", "progress" to -1,
    )).await().id

    /** Live state of one command, for progress displays. */
    fun command(id: String): Flow<Command?> = commandsRef.document(id).snapshots().map { it.toObject<Command>() }.quiet()

    // ---- File transfer: a parent's phone hands a file to the managed phone in small parts through Firestore. ----

    val filesRef = deviceRef.collection("files")

    /**
     * Uploads a file in parts. Returns the "file:<id>:<parts>" reference to put in a command.
     * [onProgress] gets the bytes sent so far. Needs a connection: each part waits for the server.
     */
    suspend fun uploadFile(input: java.io.InputStream, onProgress: (Long) -> Unit): String {
        val id = java.util.UUID.randomUUID().toString().replace("-", "").take(16)
        var parts = 0
        var sent = 0L
        try {
            val buf = ByteArray(FILE_PART_BYTES)
            while (true) {
                var n = 0
                while (n < buf.size) { val r = input.read(buf, n, buf.size - n); if (r < 0) break; n += r }
                if (n == 0) break
                if (sent + n > MAX_FILE_BYTES) error("That file is too big to send (limit ${MAX_FILE_BYTES / 1024 / 1024} MB). Use a link instead.")
                filesRef.document("${id}_$parts").set(mapOf(
                    "data" to com.google.firebase.firestore.Blob.fromBytes(buf.copyOf(n)), "createdAt" to FieldValue.serverTimestamp(),
                )).await()
                parts++; sent += n
                onProgress(sent)
                if (n < buf.size) break
            }
            if (parts == 0) error("That file is empty")
        } catch (e: Throwable) {
            runCatching { deleteFile(id, parts + 1) }
            throw e
        }
        return "file:$id:$parts"
    }

    /** Reads one part straight from the server. */
    suspend fun filePart(id: String, n: Int): ByteArray =
        filesRef.document("${id}_$n").get(com.google.firebase.firestore.Source.SERVER).await().getBlob("data")?.toBytes()
            ?: error("Part ${n + 1} of the file is missing")

    suspend fun deleteFile(id: String, parts: Int) {
        for (n in 0 until parts) runCatching { filesRef.document("${id}_$n").delete() }
    }

    suspend fun addWifi(ssid: String, password: String, hidden: Boolean) = sendCommand(
        CommandType.ADD_WIFI,
        org.json.JSONObject().put("ssid", ssid).put("password", password).put("hidden", hidden).toString(),
    )

    /** The other phones the parent [uid] manages, for copying this phone's setup to. */
    fun otherPhones(uid: String): Flow<List<DeviceDoc>> = devicesFor(db, uid).map { l -> l.filter { it.id != deviceId } }.quiet()

    fun otherPhone(id: String) = DeviceRepository(id, actor, db)

    suspend fun previewCopyTo(other: DeviceRepository): CopyPlan = ConfigCopy.preview(this, other)

    /** Copies everything configured on this phone, except its name, to [other]. See [ConfigCopy]. */
    suspend fun copySetupTo(other: DeviceRepository, addParents: Map<String, String>) = ConfigCopy.copy(db, this, other, addParents, actor())

    /** Asks for an app from the phone (her side). */
    suspend fun requestApp(pkg: String, label: String, source: String, note: String = "") {
        requestsRef.document(pkg).set(mapOf(
            "packageName" to pkg, "label" to label, "source" to source, "note" to note,
            "status" to AppState.PENDING, "createdAt" to FieldValue.serverTimestamp(),
            "decidedBy" to "", "decidedAt" to null,
        )).await()
    }

    suspend fun deleteRequest(pkg: String) { requestsRef.document(pkg).delete().await() }

    /** Makes a code another parent can enter (or scan) to start managing this phone. */
    suspend fun createInvite(email: String): String = createPairing(db, deviceId, actor(), email, minutes = 30)

    suspend fun removeManager(uid: String) {
        deviceRef.update(mapOf(
            "managerUids" to FieldValue.arrayRemove(uid),
            "managerEmails.$uid" to FieldValue.delete(),
            "managerGoogleIds.$uid" to FieldValue.delete(),
        )).await()
    }

    companion object {
        const val FILE_PART_BYTES = 768 * 1024
        const val MAX_FILE_BYTES = 200L * 1024 * 1024

        suspend fun createPairing(db: FirebaseFirestore, deviceId: String, uid: String, email: String, minutes: Int): String {
            val code = Codes.newCode()
            db.collection(Paths.PAIRING).document(code).set(mapOf(
                "deviceId" to deviceId, "createdBy" to uid, "createdByEmail" to email,
                "expiresAt" to Timestamp(java.util.Date(System.currentTimeMillis() + minutes * 60_000L)),
            )).await()
            return code
        }

        /** Joins a phone as a manager using a code shown on that phone or by another manager. */
        suspend fun joinWithCode(db: FirebaseFirestore, rawCode: String, uid: String, email: String): String {
            val code = Codes.normalize(rawCode)
            val snap = db.collection(Paths.PAIRING).document(code).get().await()
            val pairing = snap.toObject<Pairing>() ?: error("That code doesn't exist or has expired.")
            if (pairing.deviceId.isEmpty()) error("That's a setup code for a new phone, not an invite.")
            val exp = pairing.expiresAt
            if (exp != null && exp.toDate().time < System.currentTimeMillis()) error("That code has expired. Make a new one.")
            db.collection(Paths.DEVICES).document(pairing.deviceId).update(mapOf(
                "managerUids" to FieldValue.arrayUnion(uid),
                "managerEmails.$uid" to email,
                "joinCode" to code,
            )).await()
            return pairing.deviceId
        }

        fun devicesFor(db: FirebaseFirestore, uid: String): Flow<List<DeviceDoc>> =
            db.collection(Paths.DEVICES).whereArrayContains("managerUids", uid).snapshots()
                .map { q -> q.documents.mapNotNull { d -> d.toObject<DeviceDoc>()?.copy(id = d.id) }.sortedBy { it.name } }
    }
}
