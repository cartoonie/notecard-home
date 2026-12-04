package dev.ethan.notecard.home

import dev.ethan.notecard.R
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityOptions
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateFormat
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import dev.ethan.notecard.CatEyes
import dev.ethan.notecard.HomeLink
import dev.ethan.notecard.home.model.AppItem
import dev.ethan.notecard.home.model.BraveSearch
import dev.ethan.notecard.home.model.FolderItem
import dev.ethan.notecard.home.model.HomeLayout
import dev.ethan.notecard.home.model.Item
import dev.ethan.notecard.home.model.ShortcutItem
import dev.ethan.notecard.home.model.Command
import dev.ethan.notecard.home.model.Commands
import dev.ethan.notecard.home.model.WidgetItem
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * NoteCard Home's home screen. Built in code like the rest of the repo:
 *
 *   root (wallpaper shows through)
 *    ├─ home: set-as-default card, the date glance, the pages, page dots, the dock, the search bar
 *    ├─ drawer: swipe up for every app (Drawer.kt)
 *    ├─ drop bar: Remove / App info / Uninstall while you drag
 *    └─ popups: long-press menus, folders (Menus.kt)
 *
 * Every piece is built inside Guard, and if the whole thing can't be built the plain list in
 * FallbackHome takes over, so there's always a way to open your apps.
 */
class HomeActivity : Activity(), Catalog.Listener {
    lateinit var look: Look
        private set
    val store: Store get() = Home.store
    val catalog: Catalog get() = Home.catalog
    val icons: Icons get() = Home.icons
    val layout: HomeLayout get() = Home.layout

    lateinit var root: FrameLayout
        private set
    lateinit var popups: FrameLayout
        private set
    private var home: LinearLayout? = null
    private var workspace: Workspace? = null
    private var dots: PageDots? = null
    private var dock: CellLayout? = null
    private var glanceText: TextView? = null
    private var nudge: View? = null
    private var drawer: Drawer? = null
    private var dropBar: LinearLayout? = null
    private var fallback: FallbackHome? = null
    private var scene: View? = null
    var widgets: WidgetHost? = null
        private set
    private var noteCardPage: NoteCardPage? = null
    private var firstRender = true
    private var readerOn = false
    private val reader = android.nfc.NfcAdapter.ReaderCallback { tag -> cardTapped(tag) }
    private var pendingWidget = -1
    private var pendingInfo: AppWidgetProviderInfo? = null

    var insetTop = 0
        private set
    var insetBottom = 0
        private set
    private var imeBottom = 0
    var openFolderId: Long? = null
    private var renderedVersion = -1
    private var resumed = false
    private val bg = Executors.newSingleThreadExecutor { r -> Thread(r, "home-bg") }

    // ------------------------------------------------------------------ lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Home.init(this)
        look = Look(this)
        window.setDecorFitsSystemWindows(false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        window.isNavigationBarContrastEnforced = false
        window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING or WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN)
        lightBars(look.darkTextOnWallpaper)

        root = HomeRoot()
        root.setOnApplyWindowInsetsListener { _, ins ->
            val sys = ins.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            val ime = ins.getInsets(WindowInsets.Type.ime())
            insetTop = sys.top; insetBottom = sys.bottom; imeBottom = ime.bottom
            home?.setPadding(sys.left, sys.top, sys.right, sys.bottom)
            drawer?.applyInsets(sys.top, maxOf(sys.bottom, ime.bottom))
            dropBar?.let { (it.layoutParams as FrameLayout.LayoutParams).topMargin = sys.top + dp(8); it.requestLayout() }
            ins
        }
        root.setOnDragListener { _, e ->
            when (e.action) {
                android.view.DragEvent.ACTION_DRAG_STARTED -> e.localState is DragPayload
                android.view.DragEvent.ACTION_DRAG_ENDED -> { finishDrag(); true }
                android.view.DragEvent.ACTION_DROP -> false // dropped somewhere that isn't a spot: it goes back
                else -> true
            }
        }
        setContentView(root)

        widgets = Guard.guard("widget host", null) { WidgetHost(this) }
        catalog.listener = this
        catalog.startWatching()
        val safeMode = Guard.starting()
        if (safeMode) showFallback("The home screen stopped twice in a row, so here's the simple version.")
        else buildHome()
        catalog.refresh()
        Home.onChange = { if (resumed) render() }
        Dots.onChange = { refreshDots(root) }
        // Icons in the chosen style (an icon pack is read off the main thread).
        bg.execute { if (Home.ensureIconStyle(look.theme)) runOnUiThread { if (!isDestroyed) { render(); drawer?.reload() } } }
        Home.store.loadNote?.let { toast(it) }
        registerReceiver(dateTicker, IntentFilter().apply {
            addAction(Intent.ACTION_DATE_CHANGED); addAction(Intent.ACTION_TIME_CHANGED); addAction(Intent.ACTION_TIMEZONE_CHANGED)
        })
        root.postDelayed({ Guard.settled() }, 60_000)
        handleExtras(intent)
    }

    override fun onStart() {
        super.onStart()
        widgets?.start()
    }

    /** Home settings can ask the home screen to add NoteCard's widget. */
    private fun handleExtras(i: Intent?) {
        if (i?.getBooleanExtra(EXTRA_ADD_NOTECARD_WIDGET, false) != true) return
        i.removeExtra(EXTRA_ADD_NOTECARD_WIDGET)
        root.post { addNoteCardWidget() }
    }

    override fun onDestroy() {
        super.onDestroy()
        try { unregisterReceiver(dateTicker) } catch (_: Exception) { }
        catalog.stopWatching()
        if (catalog.listener === this) catalog.listener = null
        Home.onChange = null
        Dots.onChange = null
        if (torchWatching) try { getSystemService(android.hardware.camera2.CameraManager::class.java).unregisterTorchCallback(torchWatch) } catch (_: Exception) { }
    }

    private fun refreshDots(v: View) {
        if (v is IconView) v.refreshDot()
        else if (v is android.view.ViewGroup) for (i in 0 until v.childCount) refreshDots(v.getChildAt(i))
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        // Changed the theme here or in NoteCard (or the scene setting)? Put the new one on.
        if (look.theme != HomeLink.theme(this) || look.sceneOnHome != (look.hasScene && store.sceneOnHome(look.theme))) { recreate(); return }
        updateReader()
        if (workspace?.page == -1) noteCardPage?.refresh()
        bg.execute { if (Home.ensureIconStyle(look.theme)) runOnUiThread { if (!isDestroyed) { render(); drawer?.reload() } } }
        bg.execute { if (HomeLink.sync(this)) runOnUiThread { if (!isFinishing) recreate() } }
        if (renderedVersion != Home.version) render()
        updateGlance()
        updateNudge()
    }

    override fun onPause() {
        super.onPause()
        resumed = false
        updateReader()
    }

    override fun onStop() {
        super.onStop()
        widgets?.stop()
        // Coming back to home always shows the home screen, not a menu or the drawer.
        closePopups()
        if ((drawer?.progress ?: 0f) > 0f) closeDrawer(animate = false)
    }

    /** Pressing home while already on the home screen: close things, then go to the first page. */
    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        if (intent?.getBooleanExtra(EXTRA_ADD_NOTECARD_WIDGET, false) == true) { handleExtras(intent); return }
        if (!resumed) return
        when {
            popupsOpen() -> closePopups()
            (drawer?.progress ?: 0f) > 0f -> closeDrawer()
            else -> workspace?.snapTo(0)
        }
    }

    @Deprecated("Back on the home screen closes whatever is open, and otherwise does nothing.")
    override fun onBackPressed() {
        when {
            popupsOpen() -> closePopups()
            (drawer?.progress ?: 0f) > 0f -> closeDrawer()
        }
    }

    private val dateTicker = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) = updateGlance()
    }

    // ------------------------------------------------------------------ catalog changes

    override fun onAppsChanged() {
        if (Home.fresh) {
            Home.makeFirstLayout()
        }
        fallback?.let { return }
        render()
        drawer?.reload()
    }

    override fun onPackageAdded(pkg: String, user: Long) {
        icons.forget(pkg)
        if (!store.addNewApps) return
        val added = catalog.apps.filter { it.ref.pkg == pkg && it.ref.user == user && !layout.contains(it.ref) }
        if (added.isEmpty()) return
        for (a in added) layout.addApp(a.ref, fromPage = 0)
        Home.changed()
    }

    override fun onPackageChanged(pkg: String) {
        icons.forget(pkg) // an update may have changed its icon or name
    }

    override fun onPackageRemoved(pkg: String, user: Long) {
        icons.forget(pkg)
        if (user == 0L) layout.widgets().filter { it.pkg == pkg }.forEach { widgets?.delete(it.widgetId) }
        if (layout.removePackage(pkg, user) > 0) { layout.compact(); Home.changed() }
    }

    override fun onShortcutsChanged(pkg: String, user: Long, shortcuts: List<ShortcutInfo>) {
        val pinned = shortcuts.filter { it.isPinned }.map { it.id }.toSet()
        val gone = layout.everything().filterIsInstance<ShortcutItem>().filter { it.pkg == pkg && it.user == user && it.shortcutId !in pinned }
        if (gone.isEmpty()) return
        for (s in gone) layout.remove(s.id)
        layout.compact()
        Home.changed()
    }

    // ------------------------------------------------------------------ building the screen

    private fun buildHome() {
        val built = Guard.guard("home screen", false) {
            val h = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; clipChildren = false }
            h.addView(Guard.view(this, "glance") { buildGlance() }, LinearLayout.LayoutParams(-1, dp(72)))
            val ws = Workspace(this)
            ws.onPageChanged = { p ->
                dots?.current = ws.index
                if (p == -1) { noteCardPage?.announceForAccessibility("NoteCard"); noteCardPage?.refresh() }
                else ws.pageView(p)?.announceForAccessibility("Page ${p + 1} of ${ws.pageCount}")
                updateReader()
            }
            noteCardPage = Guard.guard("notecard page", null) { NoteCardPage(this) }
            workspace = ws
            h.addView(ws, LinearLayout.LayoutParams(-1, 0, 1f))
            dots = PageDots(this)
            h.addView(dots, LinearLayout.LayoutParams(-1, dp(18)))
            val d = CellLayout(this, layout.dockSize, 1, DOCK_PAGE)
            d.setOnDragListener(dragListener(d))
            d.contentDescription = "Dock"
            dock = d
            h.addView(d, LinearLayout.LayoutParams(-1, dp(100)).apply { setMargins(dp(8), 0, dp(8), 0) })
            h.addView(Guard.view(this, "search bar") { buildSearchBar() }, LinearLayout.LayoutParams(-1, dp(52)).apply { setMargins(dp(20), dp(4), dp(20), dp(12)) })
            home = h
            // The theme's drifting scene, over the wallpaper and under everything else.
            if (look.sceneOnHome) look.scene()?.let { sc ->
                sc.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                root.addView(sc, FrameLayout.LayoutParams(-1, -1))
                scene = sc
            }
            root.addView(h, FrameLayout.LayoutParams(-1, -1))

            drawer = Guard.guard("drawer", null) { Drawer(this).also { dr -> root.addView(dr, FrameLayout.LayoutParams(-1, -1)); dr.setProgress(0f) } }

            dropBar = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                visibility = View.GONE
            }
            root.addView(dropBar, FrameLayout.LayoutParams(-1, dp(56), Gravity.TOP).apply { topMargin = insetTop + dp(8) })
            true
        }
        popups = FrameLayout(this).apply {
            visibility = View.GONE
            isClickable = true
            setOnClickListener { closePopups() }
        }
        root.addView(popups, FrameLayout.LayoutParams(-1, -1))
        if (!built) showFallback(null) else render()
        root.requestApplyInsets()
    }

    private fun showFallback(reason: String?) {
        root.removeAllViews()
        home = null; workspace = null; dock = null; drawer = null; dropBar = null
        val show = {
            fallback = Guard.guard("fallback", null) { FallbackHome(this, reason) }
            fallback?.let { root.addView(it, FrameLayout.LayoutParams(-1, -1)) }
            if (!::popups.isInitialized || popups.parent == null) {
                popups = FrameLayout(this).apply { visibility = View.GONE; isClickable = true; setOnClickListener { closePopups() } }
                root.addView(popups, FrameLayout.LayoutParams(-1, -1))
            }
        }
        if (catalog.loaded) show() else catalog.refresh { show() }
        root.requestApplyInsets()
    }

    /** Redraws the pages and the dock from the layout. Cheap: icons come from the cache. */
    fun render() {
        renderedVersion = Home.version
        val ws = workspace ?: return
        Guard.guard("render", Unit) {
            val current = if (firstRender) 0 else ws.page
            firstRender = false
            ws.removeAllViews()
            // The NoteCard page comes first: swipe right from the first home page to reach it.
            noteCardPage?.let { (it.parent as? android.view.ViewGroup)?.removeView(it); ws.addView(it) }
            ws.lead = if (noteCardPage != null) 1 else 0
            val pages = layout.pages + (if (dragging != null) 1 else 0)
            for (p in 0 until pages) ws.addView(Guard.guard("page $p", CellLayout(this, layout.cols, layout.rows, p)) { buildPage(p) })
            ws.snapTo(current.coerceAtMost(pages - 1), animate = false)
            dots?.lead = ws.lead
            dots?.count = ws.childCount
            dots?.current = ws.index
            dock?.let { d ->
                d.removeAllViews()
                layout.dock.forEachIndexed { i, it -> if (it != null) d.add(Guard.view(this, "dock icon") { itemView(it) }, i, 0) }
            }
        }
        openFolderId?.let { id -> if (layout.item(id) !is FolderItem) closePopups() }
    }

    private fun buildPage(p: Int): CellLayout {
        val cl = CellLayout(this, layout.cols, layout.rows, p)
        cl.setPadding(dp(6), 0, dp(6), 0)
        cl.contentDescription = "Home page ${p + 1}"
        cl.onEmptyLongPress = { v, x, y ->
            val r = Rect().also { v.getGlobalVisibleRect(it) }
            homeMenu(r.left + (x + 0.5f).times(v.cellW).toInt(), r.top + (y * v.cellH))
        }
        cl.setOnDragListener(dragListener(cl))
        for (pl in layout.pageItems(p)) {
            val v = if (pl.item is WidgetItem) Guard.view(this, "widget") { widgetView(pl.item) } else Guard.view(this, "icon") { itemView(pl.item) }
            cl.add(v, pl.x, pl.y, pl.w, pl.h)
        }
        return cl
    }

    private fun widgetView(item: WidgetItem): View {
        val f = WidgetFrame(this, item)
        val v = widgets?.view(item.widgetId)
        if (v != null) f.hold(v) else f.missing()
        f.onSized = { child, w, h -> widgets?.sized(child, w, h) }
        f.onLongPress = { widgetMenu(it) }
        return f
    }

    /** The view for one item on the home screen or in the dock. */
    fun itemView(item: Item): View {
        val v = IconView(this, onWallpaper = true)
        when (item) {
            is AppItem -> {
                val info = catalog.find(item.app)
                if (info != null) v.bindApp(info, item.label ?: info.label, item.id)
                else v.bindMissing(item.id, item.label ?: if (catalog.loaded) item.app.pkg.substringAfterLast('.') else "")
                v.setOnClickListener {
                    val now = catalog.find(item.app)
                    if (now != null) launch(now, v) else toast("${v.label} isn't available")
                }
            }
            is ShortcutItem -> {
                v.bindShortcut(item.id, item.label, null)
                loadShortcutIcon(item, v)
                v.setOnClickListener { startPinned(item, v) }
            }
            is FolderItem -> {
                val apps = item.items.mapNotNull { (it as? AppItem)?.let { a -> catalog.find(a.app) } }
                v.bindFolder(item.id, item.name, apps, item.items.size)
                v.setOnClickListener { openFolder(item.id, v) }
            }
            is WidgetItem -> return widgetView(item)
        }
        v.setOnLongClickListener { v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); itemMenu(v, onHome = true); true }
        v.onDragOut = { iv -> startDrag(iv, DragPayload(iv.itemId, iv.app)) }
        return v
    }

    /** An icon inside an open folder. */
    fun folderIcon(item: Item): View {
        val v = IconView(this, onWallpaper = false)
        when (item) {
            is AppItem -> {
                val info = catalog.find(item.app)
                if (info != null) v.bindApp(info, item.label ?: info.label, item.id) else v.bindMissing(item.id, item.label ?: item.app.pkg)
                v.setOnClickListener { catalog.find(item.app)?.let { launch(it, v); closePopups() } ?: toast("${v.label} isn't available") }
            }
            is ShortcutItem -> {
                v.bindShortcut(item.id, item.label, null)
                loadShortcutIcon(item, v)
                v.setOnClickListener { startPinned(item, v); closePopups() }
            }
            is FolderItem, is WidgetItem -> return View(this)
        }
        v.setOnLongClickListener { itemMenu(v, onHome = true); true }
        v.onDragOut = { iv -> closePopups(); startDrag(iv, DragPayload(iv.itemId, iv.app)) }
        return v
    }

    private fun loadShortcutIcon(item: ShortcutItem, v: IconView) {
        val user = catalog.userFor(item.user) ?: return
        bg.execute {
            val s = catalog.pinnedShortcut(item.pkg, item.shortcutId, user) ?: return@execute
            runOnUiThread { icons.shortcut(catalog.launcher, s, dp(56)) { b -> if (v.itemId == item.id) v.setShortcutIcon(b) } }
        }
    }

    fun newDrawerIcon(): IconView = IconView(this, onWallpaper = false)

    fun bindDrawerIcon(v: IconView, app: AppInfo) {
        v.bindApp(app, app.label, 0)
        v.setOnClickListener { launch(app, v) }
        v.setOnLongClickListener { v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); itemMenu(v, onHome = false); true }
        v.onDragOut = { iv -> startDrag(iv, DragPayload(0L, app)) }
    }

    fun drawerIcon(app: AppInfo): IconView = newDrawerIcon().also { bindDrawerIcon(it, app) }

    // ------------------------------------------------------------------ the glance, nudge and search bar

    private fun buildGlance(): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(12), dp(16), 0)
        }
        // NoteCard's logo in the current theme: tap to open NoteCard.
        row.addView(ImageView(this).apply {
            setImageResource(look.logo)
            look.logoTint?.let { setColorFilter(it) }
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = ripple()
            contentDescription = "Open NoteCard"
            setOnClickListener { v -> openNoteCard(v) }
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
        val t = TextView(this).apply {
            textSize = 22f
            typeface = look.head
            setTextColor(look.homeText)
            if (look.homeShadow != 0) setShadowLayer(dp(3).toFloat(), 0f, dp(1).toFloat(), look.homeShadow)
            setOnClickListener { openCalendar() }
            background = ripple()
            setPadding(dp(4), dp(6), dp(4), dp(6))
        }
        glanceText = t
        row.addView(t, LinearLayout.LayoutParams(0, -2, 1f))
        // The cat, watching from the corner. Tap: NoteCard. Hold: pet it.
        row.addView(CatEyes(this, look.eye).apply {
            mood = CatEyes.WATCH
            contentDescription = "The cat. Opens NoteCard"
            isClickable = true
            setOnClickListener { v -> openNoteCard(v) }
        }, LinearLayout.LayoutParams(dp(76), dp(40)))
        updateGlance()
        return row
    }

    private fun updateGlance() {
        val t = glanceText ?: return
        val date = DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEMMMd"), Date()).toString()
        val city = store.city
        t.visibility = if (store.showDate || city.isNotEmpty()) View.VISIBLE else View.INVISIBLE
        t.text = when {
            store.showDate && city.isNotEmpty() -> "$date  ·  $city"
            store.showDate -> date
            else -> city
        }
        t.contentDescription = DateFormat.format(DateFormat.getBestDateTimePattern(Locale.getDefault(), "EEEEMMMMd"), Date()).toString() +
            (if (city.isNotEmpty()) ", $city" else "") + ". Opens your calendar."
    }

    private fun buildNudge(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = look.panel(look.barFill, 20)
            setPadding(dp(16), dp(10), dp(6), dp(10))
            elevation = dp(2).toFloat()
        }
        card.addView(TextView(this).apply {
            text = "Make NoteCard Home your home app"
            textSize = 15f; setTextColor(look.onSurface)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        card.addView(TextView(this).apply {
            text = "Set"; textSize = 15f; setTextColor(look.accent)
            typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
            gravity = Gravity.CENTER; minWidth = dp(64); minHeight = dp(48)
            background = ripple()
            setOnClickListener { DefaultHome.request(this@HomeActivity) }
        })
        card.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_close); setColorFilter(look.onSurfaceMuted)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            contentDescription = "Not now"
            background = ripple()
            setOnClickListener { store.defaultNudgeDismissed = true; updateNudge() }
        }, LinearLayout.LayoutParams(dp(48), dp(48)))
        return FrameLayout(this).apply {
            setPadding(dp(16), dp(8), dp(16), 0)
            addView(card)
        }
    }

    private fun updateNudge() {
        nudge?.visibility = if (!store.defaultNudgeDismissed && !DefaultHome.isDefault(this)) View.VISIBLE else View.GONE
    }

    private fun buildSearchBar(): View {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = look.panel(look.barFill, 26)
            setPadding(dp(18), 0, dp(18), 0)
            elevation = dp(1).toFloat()
            isClickable = true; isFocusable = true
            contentDescription = "Search apps, settings and the web"
            foreground = RippleDrawable(ColorStateList.valueOf(Look.withAlpha(look.onSurface, 0.12f)), null, Look.round(Color.WHITE, dp(26).toFloat()))
            setOnClickListener { openDrawer(focusSearch = true) }
        }
        bar.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_search); setColorFilter(look.onSurfaceMuted)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(dp(22), dp(22)))
        bar.addView(TextView(this).apply {
            text = "Search"; textSize = 16f; typeface = look.tag; setTextColor(look.onSurfaceMuted); setPadding(dp(14), 0, 0, 0)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(0, -2, 1f))
        return bar
    }

    // ------------------------------------------------------------------ the drawer

    private var drawerAnim: ValueAnimator? = null
    private var trackY = 0f
    private var trackP = 0f
    private var tracking = false
    private var vt: VelocityTracker? = null

    fun openDrawer(focusSearch: Boolean = false) {
        val d = drawer ?: return
        closePopups()
        d.prepare()
        animateDrawer(1f)
        if (focusSearch) d.focusSearch()
    }

    fun closeDrawer(animate: Boolean = true) {
        val d = drawer ?: return
        hideKeyboard(d.search)
        if (animate) animateDrawer(0f) else { drawerAnim?.cancel(); setDrawer(0f); d.reset() }
    }

    private fun setDrawer(p: Float) {
        val d = drawer ?: return
        val was = d.progress
        d.setProgress(p)
        if ((was == 0f) != (p == 0f)) updateReader()
        home?.alpha = 1f - p
        home?.translationY = -p * dp(48)
        home?.importantForAccessibility = if (p >= 1f) View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS else View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        lightBars(if (p > 0.5f) !look.dark else look.darkTextOnWallpaper)
        scene?.alpha = 1f - p
    }

    private fun animateDrawer(to: Float, velocity: Float = 0f) {
        val d = drawer ?: return
        drawerAnim?.cancel()
        val from = d.progress
        if (from == to) { setDrawer(to); if (to == 0f) d.reset(); return }
        val dist = abs(to - from)
        val ms = (if (abs(velocity) > 0) (dist * root.height / abs(velocity) * 1000).toLong() else (300 * dist).toLong()).coerceIn(140, 320)
        drawerAnim = ValueAnimator.ofFloat(from, to).apply {
            duration = ms
            interpolator = DecelerateInterpolator(1.6f)
            addUpdateListener { setDrawer(it.animatedValue as Float) }
            addListener(object : android.animation.AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    if (to == 0f) d.reset() else d.announceForAccessibility("Apps list")
                }
            })
            start()
        }
    }

    /** Follows a finger dragging the drawer up (from the home screen) or down (from its top). */
    fun drawerDrag(e: MotionEvent, fromHome: Boolean) {
        val d = drawer ?: return
        if (vt == null) vt = VelocityTracker.obtain()
        val ev = MotionEvent.obtain(e).apply { setLocation(e.rawX, e.rawY) }
        vt?.addMovement(ev); ev.recycle()
        if (!tracking) {
            tracking = true; trackY = e.rawY; trackP = d.progress
            drawerAnim?.cancel()
            if (fromHome) d.prepare()
        }
        val h = root.height.coerceAtLeast(1).toFloat()
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> setDrawer((trackP + (trackY - e.rawY) / (h * 0.7f)).coerceIn(0f, 1f))
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                vt?.computeCurrentVelocity(1000)
                val vy = vt?.yVelocity ?: 0f
                vt?.recycle(); vt = null
                tracking = false
                val fling = ViewConfiguration.get(this).scaledMinimumFlingVelocity * 4
                val open = when {
                    vy < -fling -> true
                    vy > fling -> false
                    else -> d.progress > 0.4f
                }
                animateDrawer(if (open) 1f else 0f, vy)
            }
        }
    }

    /** The root view: catches a swipe up anywhere on the home screen to pull up the drawer. */
    @SuppressLint("ViewConstructor")
    private inner class HomeRoot : FrameLayout(this@HomeActivity) {
        private var downX = 0f
        private var downY = 0f
        private var swiping = false
        private var shaded = false
        private val slop = ViewConfiguration.get(this@HomeActivity).scaledTouchSlop

        override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
            if (drawer == null || popupsOpen() || dragging != null) return false
            if (workspace?.page == -1) return false // the NoteCard page keeps its own touches
            if ((drawer?.progress ?: 0f) > 0f && !tracking) return false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; swiping = false; shaded = false }
                MotionEvent.ACTION_MOVE -> {
                    val dy = downY - e.rawY
                    // Swipe down anywhere: the notification shade, like the Pixel.
                    if (!shaded && -dy > slop * 2 && -dy > abs(e.rawX - downX) * 1.5f) { shaded = true; expandNotifications(); return true }
                    if (!swiping && dy > slop && dy > abs(e.rawX - downX) * 1.2f) {
                        swiping = true
                        val start = MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_DOWN }
                        drawerDrag(start, fromHome = true)
                        start.recycle()
                    }
                }
            }
            return swiping
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (shaded) return true
            if (!swiping) return super.onTouchEvent(e)
            drawerDrag(e, fromHome = true)
            if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) swiping = false
            return true
        }
    }

    // ------------------------------------------------------------------ popups

    fun showPopup(card: View, lp: FrameLayout.LayoutParams, dim: Boolean = false) {
        if (card.parent === popups) popups.updateViewLayout(card, lp)
        else { (card.parent as? android.view.ViewGroup)?.removeView(card); popups.addView(card, lp) }
        popups.setBackgroundColor(if (dim) look.scrim else Color.TRANSPARENT)
        popups.visibility = View.VISIBLE
    }

    private fun popupsOpen() = ::popups.isInitialized && popups.childCount > 0

    fun closePopups() {
        if (!::popups.isInitialized) return
        val focused = currentFocus
        if (focused != null && focused.parent != null) focused.clearFocus()
        popups.removeAllViews()
        popups.visibility = View.GONE
        openFolderId = null
        hideKeyboard(root)
    }

    // ------------------------------------------------------------------ actions

    fun launch(app: AppInfo, from: View?) {
        try {
            val bounds = from?.let { Rect().also { r -> it.getGlobalVisibleRect(r) } }
            val opts = from?.let { ActivityOptions.makeScaleUpAnimation(it, 0, 0, it.width, it.height).toBundle() }
            catalog.launcher.startMainActivity(app.component, app.user, bounds, opts)
            store.countLaunch(app.ref.key)
        } catch (e: Exception) {
            Guard.note("launch", e)
            toast("Couldn't open ${app.label}")
        }
    }

    fun startShortcut(s: ShortcutInfo) {
        try { catalog.launcher.startShortcut(s, null, null) } catch (e: Exception) { Guard.note("shortcut", e); toast("That shortcut isn't available") }
    }

    private fun startPinned(item: ShortcutItem, from: View?) {
        val user = catalog.userFor(item.user) ?: run { toast("That shortcut isn't available"); return }
        try {
            val bounds = from?.let { Rect().also { r -> it.getGlobalVisibleRect(r) } }
            catalog.launcher.startShortcut(item.pkg, item.shortcutId, bounds, null, user)
        } catch (e: Exception) { Guard.note("shortcut", e); toast("That shortcut isn't available") }
    }

    /** Long-press a shortcut in an app's menu to put it on the home screen. */
    fun pinShortcut(s: ShortcutInfo) {
        val user = catalog.serialOf(s.userHandle)
        val ids = layout.everything().filterIsInstance<ShortcutItem>().filter { it.pkg == s.`package` && it.user == user }.map { it.shortcutId } + s.id
        try {
            catalog.launcher.pinShortcuts(s.`package`, ids.distinct(), s.userHandle)
            layout.addShortcut(s.`package`, s.id, user, (s.shortLabel ?: s.longLabel ?: "").toString(), workspace?.page ?: 0)
            Home.changed()
            toast("Added to home")
        } catch (e: Exception) { Guard.note("pin", e); toast("Couldn't add that shortcut") }
    }

    fun appInfo(app: AppInfo, from: View?) {
        try {
            val bounds = from?.let { Rect().also { r -> it.getGlobalVisibleRect(r) } }
            catalog.launcher.startAppDetailsActivity(app.component, app.user, bounds, null)
        } catch (e: Exception) { Guard.note("app info", e); toast("Couldn't open App info") }
    }

    fun uninstall(app: AppInfo) {
        try {
            startActivity(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", app.ref.pkg, null)))
        } catch (e: Exception) { Guard.note("uninstall", e); appInfo(app, null) }
    }

    fun addToHome(app: AppInfo) {
        layout.addApp(app.ref, fromPage = workspace?.page ?: 0)
        Home.changed()
        toast("Added to home")
    }

    fun addToDock(id: Long) {
        val slot = layout.dock.indexOfFirst { it == null }
        if (slot >= 0 && layout.moveToDock(id, slot)) { layout.compact(); Home.changed() }
    }

    fun removeItem(id: Long) {
        if (layout.remove(id)) { layout.compact(); Home.changed() }
    }

    fun changed() = Home.changed()

    fun openSettings() {
        startActivity(Intent(this, HomeSettingsActivity::class.java))
    }

    fun openWallpaper() {
        try { startActivity(Intent(Intent.ACTION_SET_WALLPAPER)) } catch (e: Exception) {
            try { startActivity(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Wallpaper")) } catch (_: Exception) { toast("No wallpaper app found") }
        }
    }

    fun openSetting(action: String) {
        try { startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: ActivityNotFoundException) {
            try { startActivity(Intent(Settings.ACTION_SETTINGS)) } catch (_: Exception) { }
        }
    }

    // ------------------------------------------------------------------ cards on the NoteCard page

    /** Reads cards only while the NoteCard page is showing (so tap-to-pay works everywhere else). */
    private fun updateReader() {
        val want = resumed && noteCardPage != null && workspace?.page == -1 && (drawer?.progress ?: 0f) == 0f
        if (want == readerOn) return
        val nfc = android.nfc.NfcAdapter.getDefaultAdapter(this)
        if (nfc != null && nfc.isEnabled) Guard.guard("reader mode", Unit) {
            if (want) nfc.enableReaderMode(this, reader,
                android.nfc.NfcAdapter.FLAG_READER_NFC_A or android.nfc.NfcAdapter.FLAG_READER_NFC_B or
                    android.nfc.NfcAdapter.FLAG_READER_NFC_F or android.nfc.NfcAdapter.FLAG_READER_NFC_V, null)
            else nfc.disableReaderMode(this)
        }
        readerOn = want
        noteCardPage?.updateHint(want)
    }

    /** A card was held to the phone on the NoteCard page (called on the NFC thread). */
    private fun cardTapped(tag: android.nfc.Tag) {
        val msg = try { android.nfc.tech.Ndef.get(tag)?.cachedNdefMessage } catch (e: Exception) { null }
        runOnUiThread {
            noteCardPage?.cat?.happy()
            dev.ethan.notecard.NotesHere.open(this, tag, msg)
        }
    }

    /** Pulls down the notification shade (the same call other launchers use). */
    @SuppressLint("WrongConstant")
    fun expandNotifications() {
        try {
            val sb = getSystemService("statusbar")
            Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(sb)
        } catch (e: Exception) { Guard.note("notification shade", e) }
    }

    fun openNoteCard(from: View?) {
        if (!HomeLink.openNoteCard(this, from)) toast("NoteCard isn't installed")
    }

    private fun openCalendar() {
        try {
            startActivity(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) { toast("No calendar app found") }
    }

    // Search: Brave, or your default browser if Brave isn't installed.

    fun braveInstalled(): Boolean = try {
        packageManager.getApplicationInfo(BraveSearch.PACKAGE, 0).enabled
    } catch (e: PackageManager.NameNotFoundException) { false }

    // ------------------------------------------------------------------ commands and notes in search

    /** Enter in search: run the command if it is one, otherwise search the web. */
    fun submitSearch(query: String) {
        val cmd = Commands.parse(query, HomeLink.themeNames())
        if (cmd != null) runCommand(cmd) else webSearch(query)
    }

    /** Opens a note from the card that's open on the NoteCard page. */
    fun openNote(title: String) {
        if (!dev.ethan.notecard.NotesHere.goTo(this, title)) toast("Open your card on the NoteCard page first")
    }

    fun runCommand(c: Command) {
        Guard.guard<Unit>("command", Unit) {
            when (c) {
                is Command.Calc -> copy(Commands.format(c.value))
                is Command.Convert -> copy(Commands.format(c.value, 6))
                is Command.Timer -> try {
                    startActivity(Intent(android.provider.AlarmClock.ACTION_SET_TIMER)
                        .putExtra(android.provider.AlarmClock.EXTRA_LENGTH, c.seconds)
                        .putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, true)
                        .apply { c.label?.let { putExtra(android.provider.AlarmClock.EXTRA_MESSAGE, it) } }
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    toast("Timer set: ${Commands.duration(c.seconds)}")
                } catch (e: ActivityNotFoundException) { toast("No clock app for timers") }
                is Command.Control -> control(c)
                is Command.Theme -> {
                    HomeLink.setTheme(this, c.index)
                    recreate()
                }
                is Command.NoteCard -> when (c.what) {
                    "note" -> {
                        val t = c.text ?: ""
                        if (!dev.ethan.notecard.NotesHere.goTo(this, t)) {
                            copy(t)
                            closeDrawer(); workspace?.snapTo(-1)
                            toast("Copied. Hold your card here, then paste it into a new note.")
                        }
                    }
                    "friends" -> openNoteCard(null)
                    "pet" -> { closeDrawer(); workspace?.snapTo(-1); root.postDelayed({ noteCardPage?.cat?.purr() }, 450) }
                    else -> { closeDrawer(); workspace?.snapTo(-1) }
                }
                is Command.Launcher -> when (c.what) {
                    "reload" -> recreate()
                    "widgets" -> { closeDrawer(); widgetPicker() }
                    else -> openSettings()
                }
            }
        }
    }

    private fun copy(t: String) {
        (getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager)
            .setPrimaryClip(android.content.ClipData.newPlainText("NoteCard Home", t))
        if (android.os.Build.VERSION.SDK_INT < 33) toast("Copied $t")
    }

    private var torchOn = false
    private val torchWatch = object : android.hardware.camera2.CameraManager.TorchCallback() {
        override fun onTorchModeChanged(id: String, enabled: Boolean) { torchOn = enabled }
    }
    private var torchWatching = false

    private fun control(c: Command.Control) {
        if (c.what == "flashlight") {
            val cm = getSystemService(android.hardware.camera2.CameraManager::class.java)
            if (!torchWatching) { cm.registerTorchCallback(torchWatch, null); torchWatching = true }
            val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
            if (id == null) { toast("No flashlight on this phone"); return }
            cm.setTorchMode(id, c.on ?: !torchOn)
            return
        }
        val action = when (c.what) {
            "wifi" -> Settings.Panel.ACTION_WIFI
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "dnd" -> "android.settings.ZEN_MODE_SETTINGS"
            "brightness" -> Settings.ACTION_DISPLAY_SETTINGS
            "nfc" -> Settings.Panel.ACTION_NFC
            "airplane" -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
            "location" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            "volume" -> Settings.Panel.ACTION_VOLUME
            "battery" -> Intent.ACTION_POWER_USAGE_SUMMARY
            "internet" -> Settings.Panel.ACTION_INTERNET_CONNECTIVITY
            "hotspot" -> "android.settings.TETHER_SETTINGS"
            else -> Settings.ACTION_SETTINGS
        }
        openSetting(action)
    }

    fun webSearch(query: String) {
        when (val plan = BraveSearch.plan(query, braveInstalled(), store.alwaysDefaultBrowser)) {
            is BraveSearch.Plan.Brave -> try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(plan.url)).setPackage(BraveSearch.PACKAGE)
                    .addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: ActivityNotFoundException) { offerDefaultBrowser(plan.url) }
            is BraveSearch.Plan.OfferDefault -> offerDefaultBrowser(plan.url)
            is BraveSearch.Plan.Default -> openInDefaultBrowser(plan.url)
            BraveSearch.Plan.Nothing -> {}
        }
    }

    fun openInDefaultBrowser(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) { toast("No browser found") }
    }

    fun defaultBrowserName(): String? = try {
        val r = packageManager.resolveActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")), PackageManager.MATCH_DEFAULT_ONLY)
        r?.activityInfo?.takeIf { it.packageName != "android" }?.loadLabel(packageManager)?.toString()
    } catch (e: Exception) { null }

    // ------------------------------------------------------------------ small helpers

    fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    fun hideKeyboard(v: View) {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0)
    }

    fun ripple(): Drawable = RippleDrawable(ColorStateList.valueOf(Look.withAlpha(look.onSurface, 0.12f)), null, ColorDrawable(Color.WHITE))

    fun pill(color: Int): Drawable = Look.round(color, dp(28).toFloat())

    fun dialogTheme(): Int = if (look.dark) android.R.style.Theme_DeviceDefault_Dialog_Alert else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert

    fun textButton(label: String, go: () -> Unit): View = TextView(this).apply {
        text = label; textSize = 15f; setTextColor(look.accent)
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        minHeight = dp(48); gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), 0, dp(16), 0)
        background = ripple()
        setOnClickListener { go() }
    }

    @Suppress("DEPRECATION")
    private fun lightBars(darkIcons: Boolean) {
        var f = window.decorView.systemUiVisibility
        f = if (darkIcons) f or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            else f and (View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR).inv()
        window.decorView.systemUiVisibility = f
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            DefaultHome.REQUEST -> { DefaultHome.afterRequest(this); updateNudge() }
            REQ_BIND -> if (resultCode == RESULT_OK) configureWidget() else dropPendingWidget()
            REQ_CONFIGURE -> if (resultCode == RESULT_OK) placeWidget() else dropPendingWidget()
        }
    }

    // ------------------------------------------------------------------ adding widgets

    /** Adds NoteCard's widget (the cat, your streak, a friend's note waiting…). */
    fun addNoteCardWidget() {
        val info = widgets?.providers()?.firstOrNull { it.provider == NOTECARD_WIDGET }
        if (info == null) { toast("NoteCard isn't installed"); return }
        if (layout.widgets().any { it.provider == "${NOTECARD_WIDGET.packageName}/${NOTECARD_WIDGET.className}" }) { toast("NoteCard's widget is already on your home screen"); return }
        addWidget(info)
    }

    /** Adds a widget: asks Android for permission the first time, then lets the widget set itself up. */
    fun addWidget(info: AppWidgetProviderInfo) {
        val host = widgets ?: return
        dropPendingWidget()
        val id = Guard.guard("widget id", -1) { host.allocate() }
        if (id < 0) { toast("Couldn't add that widget"); return }
        pendingWidget = id; pendingInfo = info
        val allowed = try { host.manager.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, null) } catch (e: Exception) { false }
        if (allowed) { configureWidget(); return }
        try {
            startActivityForResult(Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile), REQ_BIND)
        } catch (e: Exception) { Guard.note("widget bind", e); dropPendingWidget(); toast("Couldn't add that widget") }
    }

    private fun configureWidget() {
        val info = pendingInfo ?: return
        if (info.configure != null) {
            val ok = Guard.guard("widget configure", false) { widgets?.configure(this, pendingWidget, REQ_CONFIGURE) == true }
            if (ok) return
        }
        placeWidget()
    }

    private fun placeWidget() {
        val host = widgets ?: return
        val info = pendingInfo ?: return
        val id = pendingWidget
        pendingWidget = -1; pendingInfo = null
        val page = workspace?.pageView(0)
        val (w, h) = host.spans(info, page?.cellW ?: dp(90), page?.cellH ?: dp(110), layout.cols, layout.rows)
        val item = layout.addWidget(id, "${info.provider.packageName}/${info.provider.className}", w, h, fromPage = workspace?.page ?: 0)
        Home.changed()
        layout.where(item.id)?.let { (it as? dev.ethan.notecard.home.model.Where.Grid)?.let { g -> root.post { workspace?.snapTo(g.page) } } }
    }

    private fun dropPendingWidget() {
        if (pendingWidget >= 0) widgets?.delete(pendingWidget)
        pendingWidget = -1; pendingInfo = null
    }

    // ------------------------------------------------------------------ drag and drop

    /** What's being dragged: an item already on the home screen ([itemId] != 0), or an app from the drawer. */
    class DragPayload(val itemId: Long, val app: AppInfo?)

    var dragging: DragPayload? = null
        private set
    private var dragSource: View? = null
    private val flip = Runnable { flipTarget?.let { workspace?.snapTo(it) }; flipTarget = null }
    private var flipTarget: Int? = null

    fun startDrag(v: IconView, p: DragPayload) {
        if (workspace == null || dragging != null) return
        closePopups()
        dragging = p
        // An extra empty page at the end while dragging, to drop onto a new page.
        workspace?.addView(CellLayout(this, layout.cols, layout.rows, layout.pages).also {
            it.setPadding(dp(6), 0, dp(6), 0)
            it.setOnDragListener(dragListener(it))
        })
        dots?.count = workspace?.childCount ?: 1
        val ok = Guard.guard("drag", false) {
            v.startDragAndDrop(android.content.ClipData.newPlainText("home", v.label), View.DragShadowBuilder(v), p, View.DRAG_FLAG_OPAQUE)
        }
        if (!ok) { dragging = null; render(); return }
        v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
        if (p.itemId != 0L) { dragSource = v; v.alpha = 0.3f }
        if ((drawer?.progress ?: 0f) > 0f) closeDrawer()
        showDropBar(p)
    }

    private fun finishDrag() {
        if (dragging == null) return
        dragging = null
        root.removeCallbacks(flip); flipTarget = null
        dragSource?.alpha = 1f; dragSource = null
        dropBar?.visibility = View.GONE
        dropBar?.removeAllViews()
        layout.compact()
        Home.changed()
        if (!resumed) render()
    }

    private fun dragListener(cl: CellLayout) = View.OnDragListener { _, e ->
        val p = e.localState as? DragPayload ?: return@OnDragListener false
        val isDock = cl.page == DOCK_PAGE
        when (e.action) {
            android.view.DragEvent.ACTION_DRAG_STARTED -> true
            android.view.DragEvent.ACTION_DRAG_LOCATION -> {
                val (x, y) = cl.cellAt(e.x, e.y)
                val occ = cl.childAt(x, y) as? IconView
                cl.setHover(x, y, occ != null && occ.itemId != p.itemId)
                if (!isDock) edgeFlip(e.x, cl.width)
                true
            }
            android.view.DragEvent.ACTION_DRAG_EXITED -> { cl.clearHover(); root.removeCallbacks(flip); flipTarget = null; true }
            android.view.DragEvent.ACTION_DROP -> {
                cl.clearHover()
                root.removeCallbacks(flip); flipTarget = null
                val (x, y) = cl.cellAt(e.x, e.y)
                Guard.guard("drop", false) { drop(p, cl.page, x, y, isDock) }
            }
            android.view.DragEvent.ACTION_DRAG_ENDED -> { cl.clearHover(); true }
            else -> true
        }
    }

    private fun drop(p: DragPayload, page: Int, x: Int, y: Int, isDock: Boolean): Boolean {
        val occupant = if (isDock) layout.dock.getOrNull(x) else layout.at(page, x, y)?.item
        val new = if (p.itemId == 0L) p.app?.let { AppItem(layout.newId(), it.ref) } else null
        if (p.itemId == 0L && new == null) return false
        val ok = when {
            occupant != null && occupant.id == p.itemId -> true
            occupant != null -> if (new != null) layout.addOnto(new, occupant.id) else layout.dropOnto(p.itemId, occupant.id)
            isDock -> if (new != null) layout.placeInDock(new, x) else layout.moveToDock(p.itemId, x)
            else -> if (new != null) layout.place(new, page, x, y) else layout.moveToGrid(p.itemId, page, x, y)
        }
        if (ok && occupant != null && occupant.id != p.itemId) root.announceForAccessibility(if (occupant is FolderItem) "Added to folder" else "Folder made")
        if (!ok) toast(if (isDock) "That doesn't fit in the dock" else "That spot is taken")
        return ok
    }

    private fun edgeFlip(x: Float, width: Int) {
        val ws = workspace ?: return
        val edge = dp(28)
        val target = when {
            x < edge && ws.page > 0 -> ws.page - 1
            x > width - edge && ws.page < ws.pageCount - 1 -> ws.page + 1
            else -> null
        }
        if (target == flipTarget) return
        root.removeCallbacks(flip)
        flipTarget = target
        if (target != null) root.postDelayed(flip, 550)
    }

    private fun showDropBar(p: DragPayload) {
        val bar = dropBar ?: return
        bar.removeAllViews()
        if (p.itemId != 0L) bar.addView(dropTarget(R.drawable.ic_close, "Remove") { removeItem(p.itemId) })
        val app = p.app
        if (app != null) {
            bar.addView(dropTarget(R.drawable.ic_info, "App info") { appInfo(app, null) })
            if (canUninstall(app) && !app.isWork) bar.addView(dropTarget(R.drawable.ic_trash, "Uninstall") { uninstall(app) })
        }
        bar.visibility = if (bar.childCount > 0) View.VISIBLE else View.GONE
    }

    private fun dropTarget(icon: Int, label: String, go: () -> Unit): View {
        val t = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(16), 0, dp(16), 0)
            background = Look.round(Look.withAlpha(Color.BLACK, 0.35f), dp(24).toFloat())
            contentDescription = label
        }
        t.addView(ImageView(this).apply { setImageResource(icon); setColorFilter(Color.WHITE) }, LinearLayout.LayoutParams(dp(20), dp(20)))
        t.addView(TextView(this).apply { text = label; textSize = 15f; setTextColor(Color.WHITE); setPadding(dp(8), 0, 0, 0) })
        t.setOnDragListener { v, e ->
            when (e.action) {
                android.view.DragEvent.ACTION_DRAG_STARTED -> true
                android.view.DragEvent.ACTION_DRAG_ENTERED -> { v.background = Look.round(Look.withAlpha(look.accent, 0.85f), dp(24).toFloat()); true }
                android.view.DragEvent.ACTION_DRAG_EXITED -> { v.background = Look.round(Look.withAlpha(Color.BLACK, 0.35f), dp(24).toFloat()); true }
                android.view.DragEvent.ACTION_DROP -> { root.post { Guard.guard("drop action", Unit) { go() } }; true }
                else -> true
            }
        }
        return FrameLayout(this).apply {
            setPadding(dp(6), 0, dp(6), 0)
            addView(t, FrameLayout.LayoutParams(-2, dp(48), Gravity.CENTER))
        }
    }

    companion object {
        const val DOCK_PAGE = -1
        const val EXTRA_ADD_NOTECARD_WIDGET = "dev.ethan.notecard.home.ADD_NOTECARD_WIDGET"
        private const val REQ_BIND = 61
        private const val REQ_CONFIGURE = 62
    }
}
