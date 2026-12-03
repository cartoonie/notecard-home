package dev.ethan.notecard.home.model

import java.net.URLEncoder
import java.text.Normalizer
import kotlin.math.pow

/*
 * The parts of search that don't need a phone: building the Brave address, ranking matches, the
 * list of settings shortcuts, and the usage counts behind the suggested row. Unit tested.
 */

/** Web search goes to Brave Search, opened in the Brave browser. */
object BraveSearch {
    const val PACKAGE = "com.brave.browser"
    const val SEARCH = "https://search.brave.com/search?q="

    /** What to do with a query. */
    sealed class Plan {
        /** Open [url] in Brave. */
        data class Brave(val url: String) : Plan()
        /** Brave isn't installed: offer to open [url] in the default browser instead. */
        data class OfferDefault(val url: String) : Plan()
        /** Brave isn't installed and you chose "always use my default browser": just open it. */
        data class Default(val url: String) : Plan()
        /** Nothing to search for. */
        object Nothing : Plan()
    }

    /** The Brave Search address for [query], or null if there's nothing to search for. Something
     *  that's plainly a web address (starts with http:// or https://, or www.) opens as itself. */
    fun url(query: String): String? {
        val q = query.trim()
        if (q.isEmpty()) return null
        if (!q.contains(' ')) {
            val lower = q.lowercase()
            if (lower.startsWith("https://") || lower.startsWith("http://")) return q
            if (lower.startsWith("www.") && lower.length > 4 && lower.substring(4).contains('.')) return "https://$q"
        }
        return SEARCH + URLEncoder.encode(q.take(2000), "UTF-8").replace("+", "%20")
    }

    fun plan(query: String, braveInstalled: Boolean, alwaysDefault: Boolean = false): Plan {
        val u = url(query) ?: return Plan.Nothing
        return when {
            braveInstalled -> Plan.Brave(u)
            alwaysDefault -> Plan.Default(u)
            else -> Plan.OfferDefault(u)
        }
    }
}

/** How well a label matches what's typed. Higher is better; 0 means no match. */
object SearchMatch {
    fun norm(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase().trim()

    private fun words(s: String) = s.split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

    fun score(query: String, label: String, keywords: List<String> = emptyList()): Int {
        val q = norm(query)
        if (q.isEmpty()) return 0
        val l = norm(label)
        val ws = words(l)
        return when {
            l == q -> 1000
            l.startsWith(q) -> 800
            ws.any { it.startsWith(q) } -> 600
            q.length >= 2 && ws.size >= 2 && ws.joinToString("") { it.take(1) }.startsWith(q) -> 500
            l.contains(q) -> 300
            keywords.any { k -> norm(k).let { it == q || it.startsWith(q) || words(it).any { w -> w.startsWith(q) } } } -> 200
            else -> 0
        }
    }

    /** The items matching [query], best first (ties in label order). */
    fun <T> rank(query: String, items: List<T>, label: (T) -> String, keywords: (T) -> List<String> = { emptyList() }): List<T> =
        items.map { it to score(query, label(it), keywords(it)) }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<T, Int>> { it.second }.thenBy { norm(label(it.first)) })
            .map { it.first }
}

/** A shortcut into the phone's Settings app. [action] is a Settings intent action. */
class SettingShortcut(val label: String, val action: String, val keywords: List<String>)

object SettingsShortcuts {
    val ALL = listOf(
        SettingShortcut("Wi-Fi", "android.settings.WIFI_SETTINGS", listOf("wifi", "wireless", "internet", "network")),
        SettingShortcut("Bluetooth", "android.settings.BLUETOOTH_SETTINGS", listOf("headphones", "pair", "earbuds")),
        SettingShortcut("Mobile network", "android.settings.NETWORK_OPERATOR_SETTINGS", listOf("data", "sim", "cellular", "roaming")),
        SettingShortcut("Hotspot and tethering", "android.settings.TETHER_SETTINGS", listOf("hotspot", "tether")),
        SettingShortcut("Airplane mode", "android.settings.AIRPLANE_MODE_SETTINGS", listOf("flight", "plane")),
        SettingShortcut("NFC", "android.settings.NFC_SETTINGS", listOf("contactless", "tap", "card")),
        SettingShortcut("Display", "android.settings.DISPLAY_SETTINGS", listOf("brightness", "screen", "dark theme", "font size")),
        SettingShortcut("Wallpaper and style", "android.intent.action.SET_WALLPAPER", listOf("background", "colors", "theme")),
        SettingShortcut("Sound and vibration", "android.settings.SOUND_SETTINGS", listOf("volume", "ringtone", "vibrate", "do not disturb")),
        SettingShortcut("Notifications", "android.settings.NOTIFICATION_SETTINGS", listOf("alerts", "dots")),
        SettingShortcut("Battery", "android.intent.action.POWER_USAGE_SUMMARY", listOf("power", "charge", "saver")),
        SettingShortcut("Storage", "android.settings.INTERNAL_STORAGE_SETTINGS", listOf("space", "files", "memory")),
        SettingShortcut("Apps", "android.settings.MANAGE_APPLICATIONS_SETTINGS", listOf("applications", "uninstall", "permissions")),
        SettingShortcut("Default apps", "android.settings.MANAGE_DEFAULT_APPS_SETTINGS", listOf("home app", "launcher", "browser")),
        SettingShortcut("Location", "android.settings.LOCATION_SOURCE_SETTINGS", listOf("gps")),
        SettingShortcut("Security and privacy", "android.settings.SECURITY_SETTINGS", listOf("lock", "fingerprint", "password", "pin")),
        SettingShortcut("Accessibility", "android.settings.ACCESSIBILITY_SETTINGS", listOf("talkback", "magnification", "captions")),
        SettingShortcut("Date and time", "android.settings.DATE_SETTINGS", listOf("clock", "time zone")),
        SettingShortcut("Languages and input", "android.settings.LOCALE_SETTINGS", listOf("keyboard", "language")),
        SettingShortcut("Developer options", "android.settings.APPLICATION_DEVELOPMENT_SETTINGS", listOf("adb", "usb debugging")),
        SettingShortcut("Settings", "android.settings.SETTINGS", listOf("preferences", "system")),
    )

    fun find(query: String, max: Int = 4): List<SettingShortcut> =
        SearchMatch.rank(query, ALL, { it.label }, { it.keywords }).take(max)
}

/** How often and how recently you opened an app from the launcher. Kept on the phone only. */
class UsageEntry(val key: String, val count: Int, val last: Long)

object Usage {
    /** A launch counts half as much after this many days, so habits can change. */
    const val HALF_LIFE_DAYS = 14.0
    private const val DAY = 86_400_000.0

    fun score(e: UsageEntry, now: Long): Double {
        val age = ((now - e.last).coerceAtLeast(0L)) / DAY
        return e.count * 0.5.pow(age / HALF_LIFE_DAYS)
    }

    /** A launch: one more, and now is the most recent. */
    fun bump(e: UsageEntry?, key: String, now: Long): UsageEntry = UsageEntry(key, ((e?.count ?: 0) + 1).coerceAtMost(1_000_000), now)

    /** The [n] best keys, skipping ones [allowed] says no to (uninstalled apps). */
    fun top(entries: Collection<UsageEntry>, now: Long, n: Int, allowed: (String) -> Boolean = { true }): List<String> =
        entries.filter { it.count > 0 && allowed(it.key) }
            .sortedWith(compareByDescending<UsageEntry> { score(it, now) }.thenByDescending { it.last }.thenBy { it.key })
            .take(n)
            .map { it.key }

    fun encode(e: UsageEntry): String = "${e.count},${e.last}"

    fun decode(key: String, s: String?): UsageEntry? {
        val parts = s?.split(',') ?: return null
        if (parts.size != 2) return null
        val c = parts[0].toIntOrNull() ?: return null
        val t = parts[1].toLongOrNull() ?: return null
        return UsageEntry(key, c, t)
    }
}
