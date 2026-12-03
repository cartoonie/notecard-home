package dev.ethan.notecard.home

import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import dev.ethan.notecard.home.model.AppRef
import java.text.Collator
import java.util.concurrent.Executors

/** One app you can open: a launcher activity for one profile (you, or a work profile). */
class AppInfo(val ref: AppRef, val label: String, val user: UserHandle, val info: LauncherActivityInfo) {
    val component: ComponentName get() = info.componentName
    val isWork: Boolean get() = ref.user != 0L
}

/**
 * Every app on the phone that has an icon, from LauncherApps (so work-profile apps come too), kept
 * up to date as apps are installed, updated and removed. Loading happens off the main thread.
 */
class Catalog(private val c: Context) {
    interface Listener {
        fun onAppsChanged()
        fun onPackageAdded(pkg: String, user: Long)
        fun onPackageRemoved(pkg: String, user: Long)
        fun onShortcutsChanged(pkg: String, user: Long, shortcuts: List<ShortcutInfo>)
        fun onPackageChanged(pkg: String) {}
    }

    val launcher: LauncherApps = c.getSystemService(LauncherApps::class.java)
    private val users: UserManager = c.getSystemService(UserManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val bg = Executors.newSingleThreadExecutor { r -> Thread(r, "home-catalog") }
    private val myUser = Process.myUserHandle()

    @Volatile var apps: List<AppInfo> = emptyList()
        private set
    @Volatile private var byKey: Map<String, AppInfo> = emptyMap()
    var loaded = false
        private set
    var listener: Listener? = null

    fun find(ref: AppRef): AppInfo? = byKey[ref.key]
    fun find(key: String): AppInfo? = byKey[key]

    /** The serial number the layout uses for a profile (0 for your own). */
    fun serialOf(user: UserHandle): Long = if (user == myUser) 0L else users.getSerialNumberForUser(user)

    fun userFor(serial: Long): UserHandle? = if (serial == 0L) myUser else users.getUserForSerialNumber(serial)

    /** Reloads the list in the background, then tells the listener on the main thread. */
    fun refresh(done: (() -> Unit)? = null) {
        bg.execute {
            val list = try { scan() } catch (e: Exception) { Guard.note("apps", e); null }
            main.post {
                if (list != null) {
                    apps = list
                    byKey = list.associateBy { it.ref.key }
                    loaded = true
                }
                done?.invoke()
                listener?.onAppsChanged()
            }
        }
    }

    private fun scan(): List<AppInfo> {
        val out = ArrayList<AppInfo>()
        val profiles = try { launcher.profiles } catch (e: Exception) { listOf(myUser) }
        for (u in profiles) {
            val serial = serialOf(u)
            val list = try { launcher.getActivityList(null, u) } catch (e: Exception) { Guard.note("apps", e); continue }
            for (a in list) {
                if (a.componentName.packageName == c.packageName) continue
                val label = try { a.label?.toString()?.trim() } catch (e: Exception) { null }
                    .takeUnless { it.isNullOrEmpty() } ?: a.componentName.packageName
                out.add(AppInfo(AppRef(a.componentName.packageName, a.componentName.className, serial), label, u, a))
            }
        }
        val coll = Collator.getInstance().apply { strength = Collator.PRIMARY }
        out.sortWith { x, y -> coll.compare(x.label, y.label).takeIf { it != 0 } ?: x.ref.user.compareTo(y.ref.user) }
        return out
    }

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String, user: UserHandle) {
            val s = serialOf(user)
            refresh { listener?.onPackageRemoved(packageName, s) }
        }
        override fun onPackageAdded(packageName: String, user: UserHandle) {
            val s = serialOf(user)
            refresh { listener?.onPackageAdded(packageName, s) }
        }
        override fun onPackageChanged(packageName: String, user: UserHandle) { refresh { listener?.onPackageChanged(packageName) } }
        override fun onPackagesAvailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) {
            refresh { packageNames.forEach { listener?.onPackageChanged(it) } }
        }
        override fun onPackagesUnavailable(packageNames: Array<out String>, user: UserHandle, replacing: Boolean) { refresh() }
        override fun onPackagesSuspended(packageNames: Array<out String>?, user: UserHandle?) { refresh() }
        override fun onPackagesUnsuspended(packageNames: Array<out String>?, user: UserHandle?) { refresh() }
        override fun onShortcutsChanged(packageName: String, shortcuts: MutableList<ShortcutInfo>, user: UserHandle) {
            val s = serialOf(user)
            main.post { listener?.onShortcutsChanged(packageName, s, shortcuts) }
        }
    }

    private var watching = false

    fun startWatching() {
        if (watching) return
        try { launcher.registerCallback(callback, main); watching = true } catch (e: Exception) { Guard.note("apps", e) }
    }

    fun stopWatching() {
        if (!watching) return
        try { launcher.unregisterCallback(callback) } catch (_: Exception) { }
        watching = false
    }

    // ------------------------------------------------------------------ shortcuts (long-press)

    /** True when the launcher may show and start other apps' shortcuts (only the default home app may). */
    fun canUseShortcuts(): Boolean = try { launcher.hasShortcutHostPermission() } catch (e: Exception) { false }

    /** The shortcuts an app offers on long-press, at most [max]. Call off the main thread. */
    fun shortcutsFor(app: AppInfo, max: Int = 4): List<ShortcutInfo> {
        if (!canUseShortcuts()) return emptyList()
        return try {
            val q = LauncherApps.ShortcutQuery()
                .setPackage(app.ref.pkg)
                .setActivity(app.component)
                .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST)
            (launcher.getShortcuts(q, app.user) ?: emptyList())
                .filter { it.isEnabled }
                .sortedWith(compareBy<ShortcutInfo> { if (it.isDeclaredInManifest) 0 else 1 }.thenBy { it.rank })
                .take(max)
        } catch (e: Exception) { Guard.note("shortcuts", e); emptyList() }
    }

    /** A pinned shortcut by id, or null if it's gone. Call off the main thread. */
    fun pinnedShortcut(pkg: String, id: String, user: UserHandle): ShortcutInfo? = try {
        val q = LauncherApps.ShortcutQuery().setPackage(pkg).setShortcutIds(listOf(id))
            .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
        launcher.getShortcuts(q, user)?.firstOrNull()
    } catch (e: Exception) { null }
}
