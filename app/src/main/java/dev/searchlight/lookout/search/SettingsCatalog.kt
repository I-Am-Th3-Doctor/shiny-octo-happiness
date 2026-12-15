package dev.searchlight.lookout.search

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings

data class SettingEntry(val title: String, val keywords: List<String>, val intents: List<Intent>) {
    val norm = Fuzzy.normalize(title)
    val searchable: List<String> = (listOf(norm) + keywords.map { Fuzzy.normalize(it) }).distinct()

    fun resolve(ctx: Context): Intent? = intents.firstOrNull {
        ctx.packageManager.resolveActivity(it, PackageManager.ResolveInfoFlags.of(0)) != null
    }?.let { Intent(it).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
}

/** Keyword → Android Settings page. Each entry lists fallbacks in order. */
object SettingsCatalog {
    private fun a(action: String) = Intent(action)
    private fun c(pkg: String, cls: String) = Intent().setComponent(ComponentName(pkg, cls))

    fun entries(ctx: Context): List<SettingEntry> = listOf(
        SettingEntry("Wi-Fi", listOf("wifi", "wireless", "network", "internet"), listOf(a(Settings.ACTION_WIFI_SETTINGS))),
        SettingEntry("Bluetooth", listOf("bt", "pairing", "devices"), listOf(a(Settings.ACTION_BLUETOOTH_SETTINGS))),
        SettingEntry("Connected devices", listOf("cast", "nearby share", "android auto", "printing"), listOf(a("android.settings.CONNECTED_DEVICES_SETTINGS"), a(Settings.ACTION_BLUETOOTH_SETTINGS))),
        SettingEntry("Hotspot & tethering", listOf("hotspot", "tethering", "tether", "share internet"),
            listOf(a("android.settings.TETHER_SETTINGS"), c("com.android.settings", "com.android.settings.TetherSettings"), a(Settings.ACTION_WIRELESS_SETTINGS))),
        SettingEntry("Mobile network", listOf("mobile data", "cellular", "sim", "roaming", "apn", "5g"), listOf(a(Settings.ACTION_NETWORK_OPERATOR_SETTINGS), a(Settings.ACTION_DATA_ROAMING_SETTINGS))),
        SettingEntry("Data usage", listOf("data saver", "data limit"), listOf(a(Settings.ACTION_DATA_USAGE_SETTINGS))),
        SettingEntry("Airplane mode", listOf("flight mode", "aeroplane"), listOf(a(Settings.ACTION_AIRPLANE_MODE_SETTINGS))),
        SettingEntry("VPN", listOf("vpn", "private dns"), listOf(a(Settings.ACTION_VPN_SETTINGS))),
        SettingEntry("NFC & payments", listOf("nfc", "tap to pay", "contactless"), listOf(a(Settings.ACTION_NFC_SETTINGS), a(Settings.ACTION_NFC_PAYMENT_SETTINGS))),
        SettingEntry("Battery", listOf("battery", "power", "battery usage", "battery saver", "charging"), listOf(a(Intent.ACTION_POWER_USAGE_SUMMARY), a(Settings.ACTION_BATTERY_SAVER_SETTINGS))),
        SettingEntry("Battery saver", listOf("power saving", "low power"), listOf(a(Settings.ACTION_BATTERY_SAVER_SETTINGS))),
        SettingEntry("Display", listOf("brightness", "screen timeout", "refresh rate", "font size", "screen"), listOf(a(Settings.ACTION_DISPLAY_SETTINGS))),
        SettingEntry("Dark theme", listOf("dark mode", "night mode"), listOf(a("android.settings.DARK_THEME_SETTINGS"), a(Settings.ACTION_DISPLAY_SETTINGS))),
        SettingEntry("Night Light", listOf("blue light", "eye comfort", "night display"), listOf(a(Settings.ACTION_NIGHT_DISPLAY_SETTINGS))),
        SettingEntry("Wallpaper & style", listOf("wallpaper", "theme", "colors", "style"), listOf(a(Intent.ACTION_SET_WALLPAPER))),
        SettingEntry("Sound & vibration", listOf("sound", "volume", "ringtone", "vibration", "silent"), listOf(a(Settings.ACTION_SOUND_SETTINGS))),
        SettingEntry("Do Not Disturb", listOf("dnd", "focus", "quiet", "priority mode"), listOf(a(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS), a("android.settings.ZEN_MODE_SETTINGS"))),
        SettingEntry("Notifications", listOf("notification", "app notifications", "notification history"), listOf(a(Settings.ACTION_ALL_APPS_NOTIFICATION_SETTINGS), a("android.settings.NOTIFICATION_SETTINGS"))),
        SettingEntry("Notification access", listOf("notification listener"), listOf(a(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))),
        SettingEntry("Apps", listOf("applications", "app info", "uninstall", "manage apps"), listOf(a(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS))),
        SettingEntry("Default apps", listOf("default browser", "default launcher", "home app", "default assistant", "digital assistant"), listOf(a(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))),
        SettingEntry("Special app access", listOf("display over other apps", "overlay", "usage access", "all files access"), listOf(a("android.settings.SPECIAL_APPLICATION_SETTINGS"), a(Settings.ACTION_MANAGE_OVERLAY_PERMISSION))),
        SettingEntry("Storage", listOf("space", "free up", "memory", "files"), listOf(a(Settings.ACTION_INTERNAL_STORAGE_SETTINGS))),
        SettingEntry("Location", listOf("gps", "location services"), listOf(a(Settings.ACTION_LOCATION_SOURCE_SETTINGS))),
        SettingEntry("Security", listOf("screen lock", "fingerprint", "face unlock", "pin", "password", "biometrics"), listOf(a(Settings.ACTION_SECURITY_SETTINGS))),
        SettingEntry("Privacy", listOf("permissions", "permission manager", "privacy dashboard"), listOf(a(Settings.ACTION_PRIVACY_SETTINGS))),
        SettingEntry("Accessibility", listOf("a11y", "talkback", "magnification", "captions"), listOf(a(Settings.ACTION_ACCESSIBILITY_SETTINGS))),
        SettingEntry("Developer options", listOf("developer", "usb debugging", "adb", "dev options"), listOf(a(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))),
        SettingEntry("About phone", listOf("build number", "android version", "model", "imei", "phone info"), listOf(a(Settings.ACTION_DEVICE_INFO_SETTINGS))),
        SettingEntry("System update", listOf("software update", "update", "os update"), listOf(a("android.settings.SYSTEM_UPDATE_SETTINGS"), a(Settings.ACTION_DEVICE_INFO_SETTINGS))),
        SettingEntry("Date & time", listOf("time zone", "clock", "24 hour"), listOf(a(Settings.ACTION_DATE_SETTINGS))),
        SettingEntry("Languages", listOf("language", "locale", "region"), listOf(a(Settings.ACTION_LOCALE_SETTINGS))),
        SettingEntry("Keyboard", listOf("input", "gboard", "on-screen keyboard", "autocorrect"), listOf(a(Settings.ACTION_INPUT_METHOD_SETTINGS))),
        SettingEntry("Passwords & accounts", listOf("accounts", "sync", "autofill", "passwords"), listOf(a(Settings.ACTION_SYNC_SETTINGS))),
        SettingEntry("Users", listOf("multiple users", "guest"), listOf(a("android.settings.USER_SETTINGS"))),
        SettingEntry("Cast", listOf("screen cast", "mirror"), listOf(a(Settings.ACTION_CAST_SETTINGS))),
        SettingEntry("Usage access", listOf("app usage", "digital wellbeing", "screen time"), listOf(a(Settings.ACTION_USAGE_ACCESS_SETTINGS))),
        SettingEntry("Lookout app info", listOf("lookout permissions", "restricted settings"),
            listOf(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))),
        SettingEntry("All settings", listOf("settings", "preferences", "system settings"), listOf(a(Settings.ACTION_SETTINGS))),
    )

    fun search(ctx: Context, q: String, limit: Int = 3): List<SettingEntry> {
        if (q.length < 2) return emptyList()
        return entries(ctx).mapNotNull { e ->
            val best = e.searchable.mapNotNull { s ->
                val words = s.split(' ')
                Fuzzy.match(q, s, words, s.replace(" ", ""), Fuzzy.initials(words))
            }.maxByOrNull { it.score }
            if (best == null || best.score < 450) null else e to best.score
        }.sortedByDescending { it.second }.take(limit).map { it.first }
    }
}
