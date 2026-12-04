package dev.ethan.notecard.home

import android.content.Context
import android.content.SharedPreferences
import android.util.AtomicFile
import dev.ethan.notecard.home.model.HomeLayout
import dev.ethan.notecard.home.model.LayoutCodec
import dev.ethan.notecard.home.model.Usage
import dev.ethan.notecard.home.model.UsageEntry
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Where the launcher keeps its things, all on the phone: the layout (files/layout.json), its
 * backups (files/backups/), a few settings and the usage counts behind the suggested row.
 * Nothing from a NoteCard card is ever written here.
 */
class Store(private val c: Context) {
    private val file = AtomicFile(File(c.filesDir, "layout.json"))
    private val backupDir = File(c.filesDir, "backups")
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "home-store").apply { priority = Thread.MIN_PRIORITY } }
    val prefs: SharedPreferences = c.getSharedPreferences("home", Context.MODE_PRIVATE)
    private val usagePrefs: SharedPreferences = c.getSharedPreferences("usage", Context.MODE_PRIVATE)

    // ------------------------------------------------------------------ layout

    /** What happened when the layout was read, for a one-time message. */
    var loadNote: String? = null
        private set

    /** The saved layout, or null if there isn't one yet (first run). A file that can't be read is
     *  kept aside as layout-broken-<time>.json and the newest backup is used instead. */
    fun load(): HomeLayout? {
        if (!file.baseFile.exists()) return null
        return try {
            LayoutCodec.decode(String(file.readFully(), Charsets.UTF_8))
        } catch (e: Exception) {
            Guard.note("layout", e)
            val aside = File(c.filesDir, "layout-broken-${stamp()}.json")
            try { file.baseFile.copyTo(aside, overwrite = true) } catch (_: Exception) { }
            val restored = backups().firstNotNullOfOrNull { f -> try { LayoutCodec.decode(f.readText()) } catch (_: Exception) { null } }
            loadNote = if (restored != null) "Your layout couldn't be read, so the last backup is back." else "Your layout couldn't be read, so it's starting fresh. The old file is kept."
            restored
        }
    }

    private var pending: String? = null

    /** Saves in the background. Quick successive saves write once. */
    fun save(l: HomeLayout) {
        val text = LayoutCodec.encode(l)
        synchronized(this) {
            val first = pending == null
            pending = text
            if (!first) return
        }
        io.execute {
            val t = synchronized(this) { pending.also { pending = null } } ?: return@execute
            write(t)
        }
    }

    /** Saves right now (before an import or a restore replaces the file). */
    fun saveNow(l: HomeLayout) {
        synchronized(this) { pending = null }
        write(LayoutCodec.encode(l))
    }

    private fun write(text: String) {
        val out = try { file.startWrite() } catch (e: Exception) { Guard.note("save", e); return }
        try {
            out.write(text.toByteArray(Charsets.UTF_8))
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
            Guard.note("save", e)
        }
    }

    // ------------------------------------------------------------------ backups

    /** Backups, newest first. */
    fun backups(): List<File> =
        (backupDir.listFiles { f -> f.name.endsWith(".json") } ?: emptyArray()).sortedByDescending { it.lastModified() }

    /** Copies the current layout file into backups/ with [why] in the name. Keeps the newest 12. */
    fun backup(why: String): File? {
        if (!file.baseFile.exists()) return null
        return try {
            backupDir.mkdirs()
            val safe = why.replace(Regex("[^A-Za-z0-9._-]+"), "-").take(40)
            val f = File(backupDir, "layout-${stamp()}-$safe.json")
            file.baseFile.copyTo(f, overwrite = true)
            backups().drop(12).forEach { it.delete() }
            f
        } catch (e: Exception) { Guard.note("backup", e); null }
    }

    /** Backs up the layout once per installed version, before that version reads it. Called when
     *  an update is installed (UpgradeReceiver) and again when the launcher starts, whichever
     *  comes first. */
    fun backupForVersion(code: Long, name: String) {
        val last = prefs.getLong("layout_version", -1L)
        if (last == code) return
        if (last != -1L) backup("before-$name")
        prefs.edit().putLong("layout_version", code).apply()
    }

    fun readBackup(f: File): HomeLayout = LayoutCodec.decode(f.readText())

    private fun stamp() = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())

    // ------------------------------------------------------------------ settings

    var city: String
        get() = prefs.getString("city", "") ?: ""
        set(v) = prefs.edit().putString("city", v.trim().take(40)).apply()
    var showDate: Boolean
        get() = prefs.getBoolean("show_date", true)
        set(v) = prefs.edit().putBoolean("show_date", v).apply()
    var addNewApps: Boolean
        get() = prefs.getBoolean("add_new_apps", false)
        set(v) = prefs.edit().putBoolean("add_new_apps", v).apply()
    var alwaysDefaultBrowser: Boolean
        get() = prefs.getBoolean("always_default_browser", false)
        set(v) = prefs.edit().putBoolean("always_default_browser", v).apply()
    var defaultNudgeDismissed: Boolean
        get() = prefs.getBoolean("default_nudge_dismissed", false)
        set(v) = prefs.edit().putBoolean("default_nudge_dismissed", v).apply()

    /** Icon style: "normal", "themed" or "pack:<package>". */
    var iconStyle: String
        get() = prefs.getString("icon_style", "normal") ?: "normal"
        set(v) = prefs.edit().putString("icon_style", v).apply()

    /** Minutes after the screen turns off before an open card locks (0: never). */
    var lockMinutes: Int
        get() = prefs.getInt("lock_minutes", 2)
        set(v) = prefs.edit().putInt("lock_minutes", v).apply()

    /** Whether theme [theme]'s drifting scene shows over the wallpaper on the home screen. */
    fun sceneOnHome(theme: Int): Boolean = prefs.getBoolean("scene_$theme", true)
    fun setSceneOnHome(theme: Int, on: Boolean) = prefs.edit().putBoolean("scene_$theme", on).apply()

    // ------------------------------------------------------------------ usage

    fun countLaunch(key: String) {
        val e = Usage.decode(key, usagePrefs.getString(key, null))
        usagePrefs.edit().putString(key, Usage.encode(Usage.bump(e, key, System.currentTimeMillis()))).apply()
    }

    fun usage(): List<UsageEntry> = usagePrefs.all.mapNotNull { (k, v) -> Usage.decode(k, v as? String) }

    fun forgetUsage() { usagePrefs.edit().clear().apply() }
}
