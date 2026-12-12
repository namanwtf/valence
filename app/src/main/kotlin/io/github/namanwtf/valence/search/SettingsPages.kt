package io.github.namanwtf.valence.search

import android.content.Intent
import android.provider.Settings

/**
 * Pages of the phone's own settings that search can open, with the words people type for them. Opening one is a plain
 * intent to the system Settings app: Valence reads nothing. A page the phone does not have falls back to the main
 * Settings screen.
 */
data class SettingsPage(val label: String, val keywords: List<String>, val action: String) {
    fun intent(): Intent = Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    companion object {
        /** Valence's own settings: found as "Home settings", opened in Valence rather than in the system. */
        const val VALENCE = "io.github.namanwtf.valence.HOME_SETTINGS"

        val all = listOf(
            SettingsPage("Home settings", listOf("valence launcher icons icon pack grid dock gestures now page backup restore"), VALENCE),
            SettingsPage("Wi-Fi", listOf("wifi wireless network internet hotspot"), Settings.ACTION_WIFI_SETTINGS),
            SettingsPage("Mobile network", listOf("mobile data cellular sim roaming 5g lte"), Settings.ACTION_WIRELESS_SETTINGS),
            SettingsPage("Bluetooth", listOf("bluetooth headphones earbuds pair devices"), Settings.ACTION_BLUETOOTH_SETTINGS),
            SettingsPage("Airplane mode", listOf("flight mode offline"), Settings.ACTION_AIRPLANE_MODE_SETTINGS),
            SettingsPage("Display", listOf("brightness screen dark theme font size timeout refresh rate"), Settings.ACTION_DISPLAY_SETTINGS),
            SettingsPage("Sound and vibration", listOf("volume ringtone vibration silent mute"), Settings.ACTION_SOUND_SETTINGS),
            SettingsPage("Do not disturb", listOf("dnd focus quiet silence"), "android.settings.ZEN_MODE_SETTINGS"),
            SettingsPage("Notifications", listOf("alerts badges dots"), "android.settings.NOTIFICATION_SETTINGS"),
            SettingsPage("Battery", listOf("power saver charging battery usage"), Settings.ACTION_BATTERY_SAVER_SETTINGS),
            SettingsPage("Apps", listOf("applications installed permissions uninstall"), Settings.ACTION_APPLICATION_SETTINGS),
            SettingsPage("Default apps", listOf("home app launcher browser phone sms default"), Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
            SettingsPage("Storage", listOf("space memory files free up"), Settings.ACTION_INTERNAL_STORAGE_SETTINGS),
            SettingsPage("Location", listOf("gps location services"), Settings.ACTION_LOCATION_SOURCE_SETTINGS),
            SettingsPage("Security", listOf("lock screen pin password fingerprint face unlock"), Settings.ACTION_SECURITY_SETTINGS),
            SettingsPage("Privacy", listOf("permissions privacy dashboard"), Settings.ACTION_PRIVACY_SETTINGS),
            SettingsPage("Accessibility", listOf("talkback magnification captions accessibility"), Settings.ACTION_ACCESSIBILITY_SETTINGS),
            SettingsPage("Date and time", listOf("clock time zone date"), Settings.ACTION_DATE_SETTINGS),
            SettingsPage("Languages", listOf("language locale region"), Settings.ACTION_LOCALE_SETTINGS),
            SettingsPage("Keyboard", listOf("keyboard input method typing ime"), Settings.ACTION_INPUT_METHOD_SETTINGS),
            SettingsPage("Accounts", listOf("accounts sync users"), Settings.ACTION_SYNC_SETTINGS),
            SettingsPage("NFC", listOf("nfc tap to pay contactless"), Settings.ACTION_NFC_SETTINGS),
            SettingsPage("VPN", listOf("vpn private network"), Settings.ACTION_VPN_SETTINGS),
            SettingsPage("Cast", listOf("cast screen mirror tv"), Settings.ACTION_CAST_SETTINGS),
            SettingsPage("Data usage", listOf("data usage saver"), "android.settings.DATA_USAGE_SETTINGS"),
            SettingsPage("About phone", listOf("about device model android version build number"), Settings.ACTION_DEVICE_INFO_SETTINGS),
            SettingsPage("Developer options", listOf("developer usb debugging adb"), Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
        )
    }
}
