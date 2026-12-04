package dev.ethan.notecard.home

import android.app.Activity
import android.app.role.RoleManager
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.Toast
import dev.ethan.notecard.Btn
import dev.ethan.notecard.C
import dev.ethan.notecard.Field
import dev.ethan.notecard.HomeLink
import dev.ethan.notecard.R
import dev.ethan.notecard.Sheet
import dev.ethan.notecard.Snack
import dev.ethan.notecard.T
import dev.ethan.notecard.buzz
import dev.ethan.notecard.caption
import dev.ethan.notecard.col
import dev.ethan.notecard.hairline
import dev.ethan.notecard.icon
import dev.ethan.notecard.iconBtn
import dev.ethan.notecard.label
import dev.ethan.notecard.lin
import dev.ethan.notecard.lpm
import dev.ethan.notecard.onTap
import dev.ethan.notecard.oval
import dev.ethan.notecard.ripple
import dev.ethan.notecard.row
import dev.ethan.notecard.screenTitle
import dev.ethan.notecard.shape
import dev.ethan.notecard.themedSwitch
import dev.ethan.notecard.tv
import dev.ethan.notecard.asButton
import dev.ethan.notecard.home.model.AppItem
import dev.ethan.notecard.home.model.HomeLayout
import dev.ethan.notecard.home.model.LayoutCodec
import java.text.DateFormat
import java.util.Date

/** Asking to be the home app, the Android way (RoleManager), with the Settings page as a fallback. */
object DefaultHome {
    const val REQUEST = 41

    fun isDefault(a: Activity): Boolean = try {
        a.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_HOME)
    } catch (e: Exception) { false }

    fun request(a: Activity) {
        try {
            val rm = a.getSystemService(RoleManager::class.java)
            if (rm.isRoleAvailable(RoleManager.ROLE_HOME) && !rm.isRoleHeld(RoleManager.ROLE_HOME)) {
                a.startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_HOME), REQUEST)
                return
            }
        } catch (e: Exception) { Guard.note("role", e) }
        openHomeSettings(a)
    }

    /** If the request was turned down (or Android stopped asking), open the home app setting instead. */
    fun afterRequest(a: Activity) {
        if (!isDefault(a)) openHomeSettings(a)
    }

    private fun openHomeSettings(a: Activity) {
        try { a.startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) } catch (e: Exception) {
            try { a.startActivity(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)) } catch (_: Exception) {
                Toast.makeText(a, "Open Settings → Apps → Default apps → Home app", Toast.LENGTH_LONG).show()
            }
        }
    }
}

/**
 * Home settings, in NoteCard's own style: the same header, grouped panels, rows with an icon,
 * switches and bottom sheets as NoteCard's Settings tab, in the current theme.
 * Also what opens if you tap "NoteCard Home" in another launcher.
 */
class HomeSettingsActivity : Activity() {
    private lateinit var look: Look
    private lateinit var host: FrameLayout
    private lateinit var content: LinearLayout
    private lateinit var snack: Snack
    private val store get() = Home.store
    private var linked = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Home.init(this)
        look = Look(this)
        window.setDecorFitsSystemWindows(false)
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        window.insetsController?.setSystemBarsAppearance(
            if (C.light) android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS else 0,
            android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)

        host = FrameLayout(this)
        host.background = look.ground() ?: android.graphics.drawable.ColorDrawable(C.BG)
        look.scene()?.let { sc -> sc.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO; host.addView(sc, FrameLayout.LayoutParams(-1, -1)) }
        content = col().apply { setPadding(dp(T.SIDE), 0, dp(T.SIDE), dp(32)) }
        val scroll = ScrollView(this).apply { addView(content); isVerticalScrollBarEnabled = false; clipToPadding = false }
        host.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        host.setOnApplyWindowInsetsListener { _, ins ->
            val s = ins.getInsets(WindowInsets.Type.systemBars())
            scroll.setPadding(0, s.top, 0, s.bottom)
            ins
        }
        setContentView(host)
        snack = Snack(host)
        if (!Home.catalog.loaded) Home.catalog.refresh()
    }

    override fun onResume() {
        super.onResume()
        packs = IconArt.installedPacks(this)
        // Recreate if the theme changed meanwhile (here or in NoteCard).
        if (look.theme != HomeLink.theme(this)) { recreate(); return }
        build()
        Thread {
            val l = HomeLink.noteCardInstalled(this) && HomeLink.linked(this)
            if (HomeLink.sync(this)) runOnUiThread { recreate() }
            else if (l != linked) runOnUiThread { linked = l; build() }
        }.start()
    }

    // ------------------------------------------------------------------ the screen

    private fun build() {
        content.removeAllViews()
        Guard.guard("settings", Unit) {
            val head = row()
            head.addView(iconBtn(R.drawable.ic_back, "Back", C.TEXT) { finish() })
            head.addView(screenTitle("home settings").apply { textSize = 24f }, lin(0, -2, 1f))
            content.addView(head, lpm(8, 16))

            val installed = HomeLink.noteCardInstalled(this)
            group("NoteCard") {
                item(R.drawable.ic_cat, when {
                    linked -> "Linked with NoteCard"
                    installed -> "Update NoteCard to link up"
                    else -> "NoteCard isn't installed"
                }, if (linked) C.TEXT else C.TEXT_MUTED, onClick = null)
                val dots = row()
                dots.addView(caption(look.themeName), lin(-2, -2).apply { setMargins(0, 0, dp(8), 0) })
                dots.addView(View(this@HomeSettingsActivity).apply { background = oval(C.GEM) }, lin(dp(12), dp(12)).apply { setMargins(0, 0, dp(4), 0) })
                dots.addView(View(this@HomeSettingsActivity).apply { background = oval(C.AMBER) }, lin(dp(12), dp(12)))
                chevron(R.drawable.ic_paw, "Theme", dots) { themeSheet() }
                if (look.hasScene) switch(R.drawable.ic_sparkle, "${look.themeName} scene on the home screen", store.sceneOnHome(look.theme)) { on ->
                    store.setSceneOnHome(look.theme, on)
                    snack.show(if (on) "The scene's back on the home screen." else "Just your wallpaper now.")
                }
                chevron(R.drawable.ic_lock, "Lock the card", caption(lockLabel(store.lockMinutes))) { lockSheet() }
                if (installed) {
                    chevron(R.drawable.ic_plus, "Add NoteCard's widget") {
                        startActivity(Intent(this@HomeSettingsActivity, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            .putExtra(HomeActivity.EXTRA_ADD_NOTECARD_WIDGET, true))
                    }
                    chevron(R.drawable.ic_notes, "Open the NoteCard app") { HomeLink.openNoteCard(this@HomeSettingsActivity) }
                }
            }

            group("Home app") {
                if (DefaultHome.isDefault(this@HomeSettingsActivity)) item(R.drawable.ic_check, "NoteCard Home is your home app", onClick = null)
                else chevron(R.drawable.ic_apps, "Make NoteCard Home your home app") { DefaultHome.request(this@HomeSettingsActivity) }
                chevron(R.drawable.ic_enter, "Go to the home screen") {
                    startActivity(Intent(this@HomeSettingsActivity, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }

            group("Home screen") {
                chevron(R.drawable.ic_apps, "App icons", caption(iconStyleLabel())) { iconSheet() }
                chevron(R.drawable.ic_info, "Notification dots", caption(if (Dots.allowed(this@HomeSettingsActivity)) "On" else "Off")) {
                    Dots.openAccess(this@HomeSettingsActivity)
                }
                switch(R.drawable.ic_eye, "Show the date at the top", store.showDate) { store.showDate = it }
                chevron(R.drawable.ic_pencil, "City next to the date", caption(store.city.ifEmpty { "None" })) { citySheet() }
                switch(R.drawable.ic_plus, "Put new apps on the home screen", store.addNewApps) { store.addNewApps = it }
            }

            group("Search") {
                switch(R.drawable.ic_search, "Use my browser when Brave isn't installed", store.alwaysDefaultBrowser) { store.alwaysDefaultBrowser = it }
                chevron(R.drawable.ic_refresh, "Clear the suggested apps") { store.forgetUsage(); snack.show("Suggestions cleared.") }
            }

            group("Layout") {
                chevron(R.drawable.ic_copy, "Export to a file") { export() }
                chevron(R.drawable.ic_enter, "Import from a file") { import() }
                chevron(R.drawable.ic_repeat, "Restore a backup", caption("${store.backups().size}")) { restoreSheet() }
                chevron(R.drawable.ic_trash, "Start over", C.RED) { startOverSheet() }
            }

            val problems = Guard.problems()
            if (problems.isNotEmpty()) group("Recent problems") {
                for (p in problems.take(6)) item(R.drawable.ic_warn, p, C.TEXT_MUTED, onClick = null)
            }

            val (code, name) = Home.versionOf(this)
            content.addView(caption("NoteCard Home $name · build $code · offline").apply {
                gravity = Gravity.CENTER; typeface = android.graphics.Typeface.MONOSPACE
            }, lpm(4, 8))
        }
    }

    // ------------------------------------------------------------------ rows, NoteCard's way

    private inner class Group { val rows = ArrayList<View>() }

    private fun group(t: String, build: Group.() -> Unit) {
        val g = Group()
        g.build()
        content.addView(label(t), lpm(6, 8))
        val c = col()
        c.background = shape(C.SURFACE, T.R_CARD, C.HAIRLINE, 1)
        c.clipToOutline = true
        g.rows.forEachIndexed { i, v ->
            if (i > 0) c.addView(hairline(56))
            c.addView(v, lin(-1, -2))
        }
        content.addView(c, lpm(0, 16))
    }

    private fun Group.item(ic: Int, t: String, color: Int = C.TEXT, trailing: View? = null, onClick: (() -> Unit)?): LinearLayout {
        val r = row()
        r.minimumHeight = dp(56)
        r.setPadding(dp(16), dp(8), dp(12), dp(8))
        r.background = ripple(null, 0)
        r.addView(icon(ic, 24, if (color == C.TEXT) C.GEM else color), lin(dp(24), dp(24)).apply { setMargins(0, 0, dp(16), 0) })
        r.addView(tv(t, T.BODY_SP, color), lin(0, -2, 1f))
        if (trailing != null) r.addView(trailing)
        if (onClick != null) { r.asButton(); r.onTap { onClick() } }
        rows.add(r)
        return r
    }

    private fun Group.chevron(ic: Int, t: String, value: View? = null, onClick: () -> Unit) = chevron(ic, t, C.TEXT, value, onClick)

    private fun Group.chevron(ic: Int, t: String, color: Int, value: View? = null, onClick: () -> Unit) {
        val tr = row()
        if (value != null) tr.addView(value)
        tr.addView(icon(R.drawable.ic_chevron, 18, C.MUTED), lin(dp(18), dp(18)).apply { setMargins(dp(6), 0, 0, 0) })
        item(ic, t, color, tr, onClick)
    }

    private fun Group.switch(ic: Int, t: String, on: Boolean, f: (Boolean) -> Unit) {
        val sw: Switch = themedSwitch(on)
        sw.contentDescription = t
        sw.setOnCheckedChangeListener { v, c -> v.buzz(); f(c) }
        val r = item(ic, t, trailing = sw, onClick = null)
        r.setOnClickListener { sw.toggle() }
    }

    private fun dp(n: Int) = Math.round(n * resources.displayMetrics.density)

    // ------------------------------------------------------------------ sheets

    /** A bottom sheet with a title and a list of choices, like NoteCard's. */
    private fun choices(title: String, items: List<String>, current: Int, pick: (Int) -> Unit) {
        val s = Sheet(this, false)
        s.add(tv(title, T.CARD_TITLE_SP, C.TEXT, bold = true), 0, 8)
        val list = col()
        items.forEachIndexed { i, t ->
            val r = row()
            r.minimumHeight = dp(52)
            r.setPadding(dp(8), 0, dp(8), 0)
            r.background = ripple(null, T.R_SMALL)
            r.addView(tv(t, T.BODY_SP, if (i == current) C.GEM else C.TEXT, medium = i == current), lin(0, -2, 1f))
            if (i == current) r.addView(icon(R.drawable.ic_check, 20, C.GEM), lin(dp(20), dp(20)))
            r.asButton(t)
            r.onTap { s.dismiss(); pick(i) }
            list.addView(r, lin(-1, -2))
        }
        s.add(list)
        s.show()
    }

    private fun themeSheet() {
        choices("Theme", HomeLink.themeNames(), look.theme) { i ->
            if (i == look.theme) return@choices
            val both = HomeLink.setTheme(this, i)
            Toast.makeText(this, if (both) "NoteCard changed too." else "Theme changed.", Toast.LENGTH_SHORT).show()
            recreate()
        }
    }

    private var packs: List<Pair<String, String>> = emptyList()

    private fun iconStyleLabel(): String {
        val st = store.iconStyle
        return when {
            st == "themed" -> "Themed"
            st.startsWith("pack:") -> packs.firstOrNull { it.first == st.removePrefix("pack:") }?.second ?: "Icon pack"
            else -> "Normal"
        }
    }

    private fun iconSheet() {
        packs = IconArt.installedPacks(this)
        val keys = listOf("normal", "themed") + packs.map { "pack:${it.first}" }
        val names = listOf("Normal (each app's own)", "Themed (${look.themeName} colours)") + packs.map { "Icon pack: ${it.second}" }
        choices("App icons", names, keys.indexOf(store.iconStyle).coerceAtLeast(0)) { i ->
            store.iconStyle = keys[i]
            build()
            snack.show(if (packs.isEmpty() && i < 2) "Install an icon pack (ADW or Nova format) to use it here." else "Icons updated.")
        }
    }

    private val lockChoices = listOf(1, 2, 5, 10, 30, 0)
    private fun lockLabel(m: Int) = when (m) { 0 -> "Never"; 1 -> "1 min"; else -> "$m min" }

    private fun lockSheet() {
        choices("Lock the card after the screen's been off for", lockChoices.map { lockLabel(it) }, lockChoices.indexOf(store.lockMinutes)) { i ->
            store.lockMinutes = lockChoices[i]
            build()
        }
    }

    private fun citySheet() {
        val s = Sheet(this, false)
        s.add(tv("City next to the date", T.CARD_TITLE_SP, C.TEXT, bold = true), 0, 4)
        s.add(caption("Leave it empty to hide it. There's no weather: NoteCard Home never goes online."), 0, 12)
        val f = Field(this, "For example Jamestown")
        f.edit.setText(store.city)
        s.add(f, 0, 12)
        s.add(Btn(this, "Save").tap { store.city = f.value; s.dismiss(); build() })
        s.show()
        s.focus(f.edit)
    }

    private fun restoreSheet() {
        val files = store.backups()
        if (files.isEmpty()) { snack.show("No backups yet. One is made every time NoteCard Home updates."); return }
        val fmt = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
        val names = files.map { f ->
            val why = f.name.removePrefix("layout-").removeSuffix(".json").split('-').drop(2).joinToString(" ").ifEmpty { "backup" }
            "${fmt.format(Date(f.lastModified()))} · $why"
        }
        choices("Restore a backup", names, -1) { i ->
            try { apply(store.readBackup(files[i]), "before-restore", "Backup restored.") }
            catch (e: Exception) { Guard.note("restore", e); snack.show("That backup couldn't be read.", error = true) }
        }
    }

    private fun startOverSheet() {
        val s = Sheet(this, false)
        s.add(tv("Start over?", T.CARD_TITLE_SP, C.TEXT, bold = true), 0, 4)
        s.add(caption("The home screen goes back to day one. Your layout is backed up first, so you can restore it."), 0, 16)
        s.add(Btn(this, "Start over", Btn.DANGER).tap {
            s.dismiss()
            Home.startOver()
            startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }, 0, 8)
        s.add(Btn(this, "Keep it", Btn.QUIET).tap { s.dismiss() })
        s.show()
    }

    // ------------------------------------------------------------------ layout files

    private fun export() {
        val name = "notecard-home-layout-" + java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(Date()) + ".json"
        try {
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json").putExtra(Intent.EXTRA_TITLE, name), EXPORT)
        } catch (e: Exception) { snack.show("No file picker found.", error = true) }
    }

    private fun import() {
        try {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/json", "text/plain", "application/octet-stream")), IMPORT)
        } catch (e: Exception) { snack.show("No file picker found.", error = true) }
    }

    @Deprecated("Activity results, the framework way (no AndroidX).")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == DefaultHome.REQUEST) { DefaultHome.afterRequest(this); return }
        val uri = data?.data ?: return
        if (resultCode != RESULT_OK) return
        when (requestCode) {
            EXPORT -> try {
                contentResolver.openOutputStream(uri, "wt")?.use { it.write(Home.encode().toByteArray(Charsets.UTF_8)) }
                snack.show("Layout exported.")
            } catch (e: Exception) { Guard.note("export", e); snack.show("Couldn't write that file.", error = true) }
            IMPORT -> try {
                val text = contentResolver.openInputStream(uri)?.use { s ->
                    val bytes = s.readBytes()
                    if (bytes.size > 2_000_000) throw IllegalArgumentException("too big")
                    String(bytes, Charsets.UTF_8)
                } ?: return
                apply(LayoutCodec.decode(text), "before-import", "Layout imported.")
            } catch (e: LayoutCodec.BadLayout) { snack.show("That isn't a NoteCard Home layout file.", error = true) }
            catch (e: Exception) { Guard.note("import", e); snack.show("Couldn't read that file.", error = true) }
        }
    }

    /** Puts a layout in place (backing up the current one), and offers to drop apps this phone doesn't have. */
    private fun apply(l: HomeLayout, why: String, done: String) {
        Home.replace(l, why)
        val missing = if (Home.catalog.loaded) Home.layout.everything().filterIsInstance<AppItem>().filter { Home.catalog.find(it.app) == null } else emptyList()
        if (missing.isEmpty()) { snack.show(done); return }
        snack.show("$done ${missing.size} of its apps aren't on this phone.", action = "Remove them") {
            for (m in missing) Home.layout.remove(m.id)
            Home.layout.compact()
            Home.changed()
        }
    }

    private companion object {
        const val EXPORT = 51
        const val IMPORT = 52
    }
}
