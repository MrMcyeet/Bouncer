package io.github.mrmcyeet.bouncer.core

import com.google.firebase.Timestamp

/** State a parent gives an app. Anything not listed is treated as [PENDING]. */
object AppState {
    const val ALLOWED = "allowed"
    const val BLOCKED = "blocked"
    const val PENDING = "pending"
    /** Switched off completely: hidden from the phone and not running. For built-in apps that can't be uninstalled. */
    const val DISABLED = "disabled"
}

/** A parent's fixed answer for one permission of one app. */
object PermState {
    const val GRANT = "grant"
    const val DENY = "deny"
}

/**
 * What the parents want the phone to enforce. Stored at devices/{id}/config/policy.
 * Every field has a default so Firestore can deserialize partial documents.
 */
data class Policy(
    /** Control key (see [Controls]) -> true when the thing is restricted/blocked. */
    val controls: Map<String, Boolean> = emptyMap(),
    /** Package name -> [AppState]. */
    val apps: Map<String, String> = emptyMap(),
    /** Private DNS host the whole phone is forced to use. Empty = not forced. */
    val dnsHost: String = "",
    /** Package of the VPN app kept always on. Empty = none. */
    val vpnPackage: String = "",
    /** Block all internet whenever that VPN isn't connected. */
    val vpnLockdown: Boolean = true,
    /** Package -> permission (short name, e.g. "CAMERA") -> [PermState]. Missing = she decides. */
    val appPermissions: Map<String, Map<String, String>> = emptyMap(),
    /** Apps she can't uninstall. */
    val uninstallBlocked: List<String> = emptyList(),
    /** Apps that may only use Wi‑Fi, never mobile data. */
    val noMobileData: List<String> = emptyList(),
    /** Keep a log of the web pages opened on the phone. */
    val webLog: Boolean = false,
    /** Hosts the parent marked as noise, hidden from the log by default. */
    val webNoiseHosts: List<String> = emptyList(),
    /**
     * Chrome enterprise policies sent to Chrome on the phone: policy name -> value (Boolean, number, text,
     * or a list of text). Policies Chrome wants as a dictionary are kept as JSON text. Missing = not set.
     */
    val chrome: Map<String, Any> = emptyMap(),
    /** Package -> screens inside that app she can't open: class names, or [ScreenRules.SETTINGS]. */
    val blockedScreens: Map<String, List<String>> = emptyMap(),
    /** Built-in app -> whether to remove it again when a system update brings it back. See [KeptRemoved]. */
    val keepRemoved: Map<String, Boolean> = emptyMap(),
    /** Older switches from 0.6.2/0.6.3, folded into [chromeSettings]. */
    val chromeAiModeOff: Boolean = false,
    val chromeGeminiOff: Boolean = false,
    val chromeBlockedUrls: List<String> = emptyList(),
    /**
     * After a wipe from the recovery menu, only a linked parent's Google account can set the phone up again
     * (see [Hardening.resetAccounts]). Off = Android's default: the account that was on the phone, hers.
     */
    val resetProtection: Boolean = true,
    /** Uninstall an app automatically when its install request is denied. */
    val uninstallDenied: Boolean = true,
    /** Unused since 0.9.0, which removed the control panel on the phone itself. Kept so older setups still load. */
    val pinHash: String = "",
    val pinSalt: String = "",
    /** Allow fingerprint/face as well as the PIN on the phone itself. */
    val biometricUnlock: Boolean = false,
    val updatedAt: Timestamp? = null,
    val updatedBy: String = "",
)

/** Every Chrome policy in force: [Policy.chrome] plus the older switches it doesn't already cover. */
fun Policy.chromeSettings(): Map<String, Any> {
    val all = LinkedHashMap<String, Any>()
    if (chromeAiModeOff) all["AIModeSettings"] = 1L
    if (chromeGeminiOff) { all["GeminiSettings"] = 1L; all["GeminiActOnWebSettings"] = 1L }
    if (chromeBlockedUrls.isNotEmpty()) all["URLBlocklist"] = chromeBlockedUrls
    all.putAll(chrome)
    return all
}

/** The root device document: devices/{id}. */
data class DeviceDoc(
    val id: String = "",
    val name: String = "",
    val manufacturer: String = "",
    val model: String = "",
    val sdkInt: Int = 0,
    val agentVersion: String = "",
    /** Firebase uid the phone itself signs in with. */
    val deviceUid: String = "",
    /** uids allowed to manage this phone. */
    val managerUids: List<String> = emptyList(),
    /** uid -> email, for display. */
    val managerEmails: Map<String, String> = emptyMap(),
    /** uid -> that parent's Google account number, recorded by Bouncer Manager when they signed in with Google. */
    val managerGoogleIds: Map<String, String> = emptyMap(),
    val createdAt: Timestamp? = null,
    val capabilities: Capabilities = Capabilities(),
    val status: DeviceStatus = DeviceStatus(),
)

/** What this particular phone can do. The UI only shows controls listed here. */
data class Capabilities(
    val controls: List<String> = emptyList(),
    val canDisableStatusBar: Boolean = false,
    /** The Bouncer version on the phone can block single screens inside apps. */
    val blockScreens: Boolean = false,
    /** The Bouncer version on the phone removes built-in apps again when they come back. */
    val keepRemoved: Boolean = false,
)

data class DeviceStatus(
    val lastSeen: Timestamp? = null,
    val appliedAt: Timestamp? = null,
    // A public field: Firestore would otherwise read a Kotlin "is" property under the name "deviceOwner".
    @JvmField val isDeviceOwner: Boolean = false,
    /** "inactive", "activating", "active", or an error message. */
    /** Control key -> why it could not be applied. */
    val failures: Map<String, String> = emptyMap(),
    val batteryPercent: Int = -1,
    val pendingCount: Int = 0,
    /** Where the phone was the last time it could tell. */
    val location: LocationFix? = null,
    /** True while the find-my-phone alarm is going. */
    val alarmOn: Boolean = false,
    /** True when the web-activity log is switched on and able to read the browser. */
    val webLogOn: Boolean = false,
    /** True while Bouncer's accessibility service is running, which blocked screens and addresses depend on. */
    val watcherOn: Boolean = false,
    /** Last error that closed Bouncer on the phone, for troubleshooting. */
    val lastCrash: String = "",
)

data class LocationFix(
    val lat: Double = 0.0,
    val lng: Double = 0.0,
    val accuracyMeters: Float = 0f,
    val at: Timestamp? = null,
)

/** One installed app as reported by the phone. */
data class AppInfo(
    val label: String = "",
    val system: Boolean = false,
    val versionName: String = "",
    val installedAt: Long = 0,
    /** The app can act as a VPN (so it can be chosen as the always-on VPN). */
    val vpn: Boolean = false,
    /** Bouncer never suspends these (launcher, dialer, Bouncer itself...). */
    val essential: Boolean = false,
    /** A built-in app that has been removed for this user (by Bouncer or a debloat tool). It can be restored. */
    val removed: Boolean = false,
    /** Sensitive permissions the app asks for (short name, e.g. "CAMERA") -> whether it has them right now. */
    val permissions: Map<String, Boolean> = emptyMap(),
)

/** devices/{id}/web/{auto}: one web page opened on the phone. */
data class BrowsePage(
    /** Host only, e.g. "youtube.com", lower-case, with any "www." dropped. */
    val host: String = "",
    /** Full address as it appeared, or just the host when that's all the phone could read. */
    val url: String = "",
    val title: String = "",
    val at: Timestamp? = null,
)

/** One screen (Android "activity") inside an app. */
data class AppScreen(
    val cls: String = "",
    /** The app's own title for it, when it has one. */
    val label: String = "",
    /** The screen the app's icon opens. Blocking it would block the whole app. */
    val main: Boolean = false,
)

/** devices/{id}/screens/{package}: written by the phone when a parent asks for an app's screens. */
data class AppScreens(
    val all: List<AppScreen> = emptyList(),
    /** Class names of screens opened on the phone since the parent asked, newest first. */
    val seen: List<String> = emptyList(),
    val updatedAt: Timestamp? = null,
)

/** devices/{id}/inventory/apps */
data class Inventory(
    val apps: Map<String, AppInfo> = emptyMap(),
    val updatedAt: Timestamp? = null,
)

/** devices/{id}/requests/{package} */
data class AppRequest(
    val packageName: String = "",
    val label: String = "",
    /** "install" when she installed it, "ask" when she asked from Bouncer. */
    val source: String = "install",
    val note: String = "",
    val status: String = AppState.PENDING,
    val createdAt: Timestamp? = null,
    val decidedBy: String = "",
    val decidedAt: Timestamp? = null,
)

object CommandType {
    const val LOCK = "lock"
    const val REBOOT = "reboot"
    const val SYNC = "sync"
    const val UPDATE_AGENT = "update_agent"
    const val UNINSTALL_APP = "uninstall_app"
    /** arg = package of a removed built-in app to bring back. */
    const val RESTORE_APP = "restore_app"
    /** Refresh the phone's location now. */
    const val LOCATE = "locate"
    /** arg = any of "ring", "flash", "vibrate", comma separated. Also refreshes the location. */
    const val FIND = "find"
    const val STOP_FIND = "stop_find"
    /** arg = {"ssid","password","hidden"}. The phone erases the password from the command once used. */
    const val ADD_WIFI = "add_wifi"
    /** arg = https link to an APK file, or "file:<id>:<parts>" for one a parent uploaded (see DeviceRepository.uploadFile). */
    const val INSTALL_APK = "install_apk"
    /** arg = package. The phone lists that app's screens in devices/{id}/screens/{package}. */
    const val LIST_SCREENS = "list_screens"
    const val REMOVE_MANAGEMENT = "remove_management"
}

/** devices/{id}/commands/{auto} */
data class Command(
    val type: String = "",
    val arg: String = "",
    val createdBy: String = "",
    val createdAt: Timestamp? = null,
    /** "new", "running", "done", or "failed". */
    val state: String = "new",
    val result: String = "",
    /** For an install the parent sent: the package that was installed, so their phone can mark it allowed. */
    val pkg: String = "",
    /** 0-100 while a download is running on the phone, otherwise -1. */
    val progress: Int = -1,
)

/** pairing/{code}: lets a new manager join a phone, or a new phone join a manager. */
data class Pairing(
    /** Empty for an enrollment code (phone not set up yet). */
    val deviceId: String = "",
    val createdBy: String = "",
    val createdByEmail: String = "",
    val expiresAt: Timestamp? = null,
)
