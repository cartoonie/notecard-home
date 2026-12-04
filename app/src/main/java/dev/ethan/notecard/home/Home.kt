package dev.ethan.notecard.home

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.MediaStore
import android.net.Uri
import dev.ethan.notecard.home.model.AppItem
import dev.ethan.notecard.home.model.AppRef
import dev.ethan.notecard.home.model.HomeLayout
import dev.ethan.notecard.home.model.LayoutCodec

/**
 * The launcher's state for the whole app: the layout, where it's saved, the list of apps and the
 * icon cache. The home screen, Home settings and the "add to home" screen all share it, and
 * whoever changes the layout calls [changed] so it's saved and the home screen redraws.
 */
object Home {
    private var ctx: Context? = null
    val app: Context get() = ctx ?: throw IllegalStateException("Home.init first")

    val store: Store by lazy { Store(app) }
    val catalog: Catalog by lazy { Catalog(app) }
    val icons: Icons by lazy { Icons(app) }

    /** True until the first layout has been made (first run, before the app list loads). */
    var fresh = false
        private set

    lateinit var layout: HomeLayout
        private set

    /** Goes up by one on every change, so a screen can tell it's out of date. */
    var version = 0
        private set

    /** Called after every change (on the main thread). */
    var onChange: (() -> Unit)? = null

    fun init(c: Context) {
        if (ctx != null) return
        ctx = c.applicationContext
        Guard.init(app)
        // NoteCard's own screens on the NoteCard page: shared data, hand-overs and auto-lock.
        dev.ethan.notecard.NotesHere.init(app)
        dev.ethan.notecard.NotesHere.lockMinutes = { store.lockMinutes }
        dev.ethan.notecard.NotesHere.onCrash = { Guard.crashed(it) }
        val (code, name) = versionOf(app)
        store.backupForVersion(code, name)
        val loaded = Guard.guard("load layout", null) { store.load() }
        fresh = loaded == null
        layout = loaded ?: HomeLayout()
    }

    private var iconKey = "normal|0"

    /** Makes sure the icon cache draws in the chosen style for [theme] (themed icons use its
     *  colours). Reads an icon pack, so call it off the main thread. True if anything changed. */
    @Synchronized
    fun ensureIconStyle(theme: Int): Boolean {
        val key = "${store.iconStyle}|$theme"
        if (key == iconKey) return false
        iconKey = key
        applyIconStyle()
        return true
    }

    private fun applyIconStyle() {
        val st = store.iconStyle
        icons.style = when {
            st == "themed" -> IconStyle.Themed
            st.startsWith("pack:") -> try { IconStyle.Pack(IconPackSource(app, st.removePrefix("pack:"))) } catch (e: Exception) { Guard.note("icon pack", e); IconStyle.Normal }
            else -> IconStyle.Normal
        }
        icons.forgetAll()
    }

    fun changed() {
        version++
        store.save(layout)
        onChange?.invoke()
    }

    /** Swaps in a whole new layout (import, restore, start over). The old one is backed up first. */
    fun replace(l: HomeLayout, why: String) {
        store.saveNow(layout)
        store.backup(why)
        layout = l
        fresh = false
        changed()
    }

    /** Back to a first-run home screen (the current one is backed up). */
    fun startOver() {
        replace(HomeLayout(), "before-start-over")
        fresh = true
        if (catalog.loaded) makeFirstLayout() else catalog.refresh { makeFirstLayout() }
    }

    /** First run: the dock gets your phone, messages, browser and camera apps, and the first page
     *  gets NoteCard and a couple of basics, like a new Pixel. Needs the app list to be loaded. */
    fun makeFirstLayout() {
        if (!fresh || !catalog.loaded) return
        val l = HomeLayout()
        val pm = app.packageManager
        fun pkgFor(i: Intent): String? = try {
            pm.resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName?.takeIf { it != "android" }
        } catch (e: Exception) { null }
        fun appIn(pkg: String?): AppRef? = pkg?.let { p -> catalog.apps.firstOrNull { it.ref.pkg == p && it.ref.user == 0L }?.ref }
        val browser = if (catalog.apps.any { it.ref.pkg == dev.ethan.notecard.home.model.BraveSearch.PACKAGE }) dev.ethan.notecard.home.model.BraveSearch.PACKAGE
            else pkgFor(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")))
        val dock = listOf(
            appIn(pkgFor(Intent(Intent.ACTION_DIAL))),
            appIn(pkgFor(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")))),
            appIn(browser),
            appIn(pkgFor(Intent(MediaStore.ACTION_IMAGE_CAPTURE))),
        ).distinct()
        dock.forEachIndexed { i, ref -> if (ref != null) l.placeInDock(AppItem(l.newId(), ref), i) }
        val firstRow = listOf("dev.ethan.notecard", "com.android.vending", "com.google.android.apps.photos", "com.android.settings")
            .mapNotNull { appIn(it) }.filter { r -> dock.none { it == r } }
        firstRow.forEachIndexed { i, ref -> l.place(AppItem(l.newId(), ref), 0, i, l.rows - 1) }
        layout = l
        fresh = false
        changed()
    }

    fun encode(): String = LayoutCodec.encode(layout)

    fun versionOf(c: Context): Pair<Long, String> = try {
        val p = c.packageManager.getPackageInfo(c.packageName, 0)
        p.longVersionCode to (p.versionName ?: "?")
    } catch (e: Exception) { 0L to "?" }
}
