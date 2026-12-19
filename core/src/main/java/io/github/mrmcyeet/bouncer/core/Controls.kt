package io.github.mrmcyeet.bouncer.core

enum class ControlKind { USER_RESTRICTION, DPM, KNOX }

enum class Category(val title: String, val blurb: String) {
    NETWORK("Network & internet", "Wi‑Fi, mobile data, VPN and hotspot settings"),
    DEVICES("Connected devices", "Bluetooth, NFC, USB and printing"),
    LOCATION("Location", "Location settings and sharing"),
    ACCOUNTS("Accounts & privacy", "Accounts, passwords and autofill"),
    DISPLAY("Display & sound", "Brightness, wallpaper and volume"),
    APPS("Apps", "Installing, removing and controlling apps"),
    APPS_IN_APPS("Apps inside apps", "Pop-ups, floating windows and split screen"),
    COMMUNICATION("Calls & messages", "Phone calls and texting"),
    CAMERA("Camera & capture", "Camera, microphone and screenshots"),
    SYSTEM("System & security", "Date, language, reset and other users"),
    SAMSUNG("Samsung Knox", "Extra controls only Samsung phones have"),
}

/** Knox call: target object, method name, and whether the method takes "allow" (true) or "disable" semantics. */
enum class KnoxTarget { RESTRICTION, KIOSK }

data class Control(
    val key: String,
    val kind: ControlKind,
    val category: Category,
    val title: String,
    val description: String,
    val minSdk: Int = 1,
    /** Restricted by default when a phone is first enrolled. */
    val defaultOn: Boolean = false,
    val warning: String? = null,
    val knoxTarget: KnoxTarget? = null,
    val knoxMethod: String? = null,
)

/**
 * Everything Bouncer knows how to control. The phone reports which of these it supports
 * ([Capabilities.controls]); the apps only show those, so the UI adapts to the phone.
 * "Restricted" (switch on) always means the child cannot do the thing.
 */
object Controls {
    private fun ur(key: String, cat: Category, title: String, desc: String, minSdk: Int = 1, def: Boolean = false, warning: String? = null) =
        Control(key, ControlKind.USER_RESTRICTION, cat, title, desc, minSdk, def, warning)

    private fun dpm(key: String, cat: Category, title: String, desc: String, minSdk: Int = 1, def: Boolean = false, warning: String? = null) =
        Control("dpm.$key", ControlKind.DPM, cat, title, desc, minSdk, def, warning)

    private fun knox(key: String, target: KnoxTarget, method: String, title: String, desc: String, def: Boolean = false, warning: String? = null, cat: Category = Category.SAMSUNG) =
        Control("knox.$key", ControlKind.KNOX, cat, title, desc, 1, def, warning, target, method)

    // Status bar / shade keys referenced by the agent.
    const val STATUS_BAR_DPM = "dpm.status_bar"
    const val STATUS_BAR_KNOX = "knox.status_bar_expansion"
    const val CAMERA = "dpm.camera"
    const val SCREEN_CAPTURE = "dpm.screen_capture"
    const val AUTO_TIME = "dpm.auto_time"
    const val HOME_MODE = "dpm.home_mode"

    val all: List<Control> = listOf(
        // Network
        ur("no_config_wifi", Category.NETWORK, "Wi‑Fi settings", "Can't change Wi‑Fi networks or settings."),
        ur("no_add_wifi_config", Category.NETWORK, "Adding Wi‑Fi networks", "Can't join new Wi‑Fi networks.", 33),
        ur("no_change_wifi_state", Category.NETWORK, "Turning Wi‑Fi on/off", "Can't turn Wi‑Fi on or off.", 33),
        ur("no_config_mobile_networks", Category.NETWORK, "Mobile network settings", "Can't change mobile network or APN settings."),
        ur("no_data_roaming", Category.NETWORK, "Data roaming", "Can't use mobile data while roaming."),
        ur("no_airplane_mode", Category.NETWORK, "Airplane mode", "Can't turn on airplane mode.", 28),
        ur("no_config_vpn", Category.NETWORK, "VPN settings", "Can't add or change VPNs (blocks filter bypass).", def = true),
        ur("no_config_private_dns", Category.NETWORK, "Private DNS", "Can't change Private DNS (blocks filter bypass).", 29, def = true),
        ur("no_config_tethering", Category.NETWORK, "Hotspot & tethering", "Can't share the phone's connection."),
        ur("no_wifi_tethering", Category.NETWORK, "Wi‑Fi hotspot", "Can't turn on a Wi‑Fi hotspot.", 33),
        ur("no_wifi_direct", Category.NETWORK, "Wi‑Fi Direct", "Can't use Wi‑Fi Direct.", 33),
        ur("no_network_reset", Category.NETWORK, "Network reset", "Can't reset network settings.", def = true),
        ur("no_cellular_2g", Category.NETWORK, "2G networks", "Can't use insecure 2G networks.", 34),
        ur("no_sim_globally", Category.NETWORK, "eSIM changes", "Can't add or remove eSIMs.", 35),
        // Devices
        ur("no_config_bluetooth", Category.DEVICES, "Bluetooth settings", "Can't pair or manage Bluetooth devices."),
        ur("no_bluetooth", Category.DEVICES, "Bluetooth", "Bluetooth is turned off entirely."),
        ur("no_bluetooth_sharing", Category.DEVICES, "Bluetooth file sharing", "Can't send or receive files over Bluetooth."),
        ur("no_near_field_communication_radio", Category.DEVICES, "NFC", "NFC is turned off.", 35),
        ur("no_usb_file_transfer", Category.DEVICES, "USB file transfer", "Can't copy files to or from a computer."),
        ur("no_physical_media", Category.DEVICES, "SD cards & USB drives", "Can't use SD cards or USB storage."),
        ur("no_printing", Category.DEVICES, "Printing", "Can't print.", 28),
        // Location
        ur("no_config_location", Category.LOCATION, "Location settings", "Can't turn location on/off or change its settings.", 28),
        ur("no_share_location", Category.LOCATION, "Location sharing", "Apps can't be granted location sharing settings."),
        // Accounts
        ur("no_modify_accounts", Category.ACCOUNTS, "Add or remove accounts", "Can't add or remove Google or other accounts.", warning = "Sign in to her Google account first, or she won't be able to use the Play Store."),
        ur("no_config_credentials", Category.ACCOUNTS, "Certificates & credentials", "Can't install certificates (blocks traffic interception tools).", def = true),
        ur("no_autofill", Category.ACCOUNTS, "Autofill", "Autofill services are turned off."),
        ur("no_content_capture", Category.ACCOUNTS, "Content capture", "System content capture is turned off.", 29),
        // Display
        ur("no_config_brightness", Category.DISPLAY, "Brightness", "Can't change brightness.", 28),
        ur("no_config_screen_timeout", Category.DISPLAY, "Screen timeout", "Can't change the screen timeout.", 28),
        ur("no_set_wallpaper", Category.DISPLAY, "Wallpaper", "Can't change the wallpaper."),
        ur("no_adjust_volume", Category.DISPLAY, "Volume", "Can't change the volume or mute."),
        ur("no_ambient_display", Category.DISPLAY, "Always On Display", "Always On Display is turned off.", 28),
        // Apps
        ur("no_install_unknown_sources_globally", Category.APPS, "Sideloading", "Can't install apps from outside the Play Store.", 29, def = true),
        ur("no_install_unknown_sources", Category.APPS, "Unknown sources setting", "Can't allow apps to install other apps.", def = true),
        ur("no_uninstall_apps", Category.APPS, "Uninstalling apps", "Can't uninstall apps."),
        ur("no_control_apps", Category.APPS, "Force stop / clear data", "Can't force stop apps or clear their data.", def = true),
        ur("no_config_default_apps", Category.APPS, "Default apps", "Can't change the default browser, launcher or other default apps.", 34),
        ur("no_grant_admin", Category.APPS, "Device admin apps", "Can't make another app a device admin.", 34, def = true),
        ur("no_install_apps", Category.APPS, "All installs", "Blocks every install, including from the Play Store.", warning = "This also blocks Play Store updates. Leave it off: Bouncer already pauses new apps until you approve them."),
        // Apps inside apps
        ur("no_create_windows", Category.APPS_IN_APPS, "Floating windows & overlays", "Apps can't draw over other apps (chat heads, floating players).", def = true),
        knox("multi_window", KnoxTarget.KIOSK, "allowMultiWindowMode", "Split screen & pop-up view", "Turns off split screen and Samsung pop-up windows.", def = true, cat = Category.APPS_IN_APPS),
        // Communication
        ur("no_outgoing_calls", Category.COMMUNICATION, "Outgoing calls", "Can't make calls (emergency calls still work)."),
        ur("no_sms", Category.COMMUNICATION, "Text messages", "Can't send or receive SMS."),
        ur("no_config_cell_broadcasts", Category.COMMUNICATION, "Emergency alert settings", "Can't change emergency alert settings."),
        // Camera
        dpm("camera", Category.CAMERA, "Camera", "The camera is turned off for every app."),
        dpm("screen_capture", Category.CAMERA, "Screenshots & recording", "Can't take screenshots or record the screen."),
        ur("no_camera_toggle", Category.CAMERA, "Camera privacy toggle", "Can't use the camera kill switch.", 31),
        ur("no_microphone_toggle", Category.CAMERA, "Microphone privacy toggle", "Can't use the microphone kill switch.", 31),
        ur("no_unmute_microphone", Category.CAMERA, "Microphone", "The microphone stays muted."),
        // System
        dpm("home_mode", Category.SYSTEM, "Quick settings & normal home screen",
            "Switch off to use Bouncer's home screen instead: she keeps notifications, but quick settings are hidden, only allowed apps show, and apps can't open apps you haven't allowed.",
            warning = "If you switch this off, keep the notification shade switches on so she still sees notifications."),
        dpm("status_bar", Category.SYSTEM, "Notification shade", "The status bar can't be pulled down (notifications and quick settings).", warning = "Uses Knox on Samsung phones when Knox is active."),
        ur("no_config_date_time", Category.SYSTEM, "Date & time", "Can't change the date, time or time zone.", 28, def = true),
        dpm("auto_time", Category.SYSTEM, "Force automatic time", "Time always comes from the network.", 30, def = true),
        ur("no_config_locale", Category.SYSTEM, "Language", "Can't change the language.", 28),
        ur("no_factory_reset", Category.SYSTEM, "Factory reset", "Can't factory reset from Settings.", def = true),
        ur("no_safe_boot", Category.SYSTEM, "Safe mode", "Can't boot into safe mode.", def = true),
        ur("no_debugging_features", Category.SYSTEM, "Developer options", "Can't use developer options or USB debugging.", def = true),
        ur("no_add_user", Category.SYSTEM, "Other users", "Can't add users or guests.", def = true),
        ur("no_user_switch", Category.SYSTEM, "Switching users", "Can't switch users.", 28, def = true),
        ur("no_add_managed_profile", Category.SYSTEM, "Secure Folder & work profiles", "Can't create a Secure Folder or work profile to hide apps.", def = true),
        ur("no_add_clone_profile", Category.SYSTEM, "Dual Messenger / app clones", "Can't clone apps.", 34, def = true),
        ur("no_add_private_profile", Category.SYSTEM, "Private space", "Can't create a private space to hide apps.", 35, def = true),
        ur("no_system_error_dialogs", Category.SYSTEM, "Crash dialogs", "Hides system crash dialogs.", 28),
        // Samsung Knox
        knox("status_bar_expansion", KnoxTarget.RESTRICTION, "allowStatusBarExpansion", "Notification shade (Knox)", "Can't pull down the notification shade or quick settings.", def = true),
        knox("settings_changes", KnoxTarget.RESTRICTION, "allowSettingsChanges", "All settings changes", "Blocks every change in Settings.", warning = "This overrides the per-category list. Usually leave it off."),
        knox("power_off", KnoxTarget.RESTRICTION, "allowPowerOff", "Power off", "Can't turn the phone off."),
        knox("firmware_recovery", KnoxTarget.RESTRICTION, "allowFirmwareRecovery", "Recovery mode", "Can't boot into recovery to wipe the phone.", def = true),
        knox("ota_upgrade", KnoxTarget.RESTRICTION, "allowOTAUpgrade", "System updates", "Can't install system updates.", warning = "Leave this off unless an update breaks something; updates fix security holes."),
        knox("safe_mode", KnoxTarget.RESTRICTION, "allowSafeMode", "Safe mode (Knox)", "Can't boot into safe mode.", def = true),
        knox("developer_mode", KnoxTarget.RESTRICTION, "allowDeveloperMode", "Developer mode (Knox)", "Can't turn on developer mode.", def = true),
        knox("stop_system_app", KnoxTarget.RESTRICTION, "allowStopSystemApp", "Stopping system apps", "Can't force stop system apps."),
        knox("share_list", KnoxTarget.RESTRICTION, "allowShareList", "Share sheet", "Can't use the share menu."),
        knox("clipboard_share", KnoxTarget.RESTRICTION, "allowClipboardShare", "Clipboard sharing", "Can't share the clipboard between apps."),
        knox("smart_clip", KnoxTarget.RESTRICTION, "allowSmartClipMode", "Smart select", "Can't use Smart select."),
        knox("usb_host_storage", KnoxTarget.RESTRICTION, "allowUsbHostStorage", "USB storage (Knox)", "Can't use USB drives."),
        knox("task_manager", KnoxTarget.KIOSK, "allowTaskManager", "Recent apps screen", "Can't open the recent apps screen."),
    )

    val byKey: Map<String, Control> = all.associateBy { it.key }

    fun defaults(): Map<String, Boolean> = all.filter { it.defaultOn }.associate { it.key to true }
}
