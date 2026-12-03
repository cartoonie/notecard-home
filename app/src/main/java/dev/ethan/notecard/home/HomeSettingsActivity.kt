package dev.ethan.notecard.home

import android.app.Activity
import android.app.AlertDialog
import android.app.role.RoleManager
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import dev.ethan.notecard.HomeLink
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
 * Home settings. Also what opens if you tap "NoteCard Home" in another launcher's app drawer, so
 * the first thing here is making it your home app.
 */
class HomeSettingsActivity : Activity() {
    private lateinit var look: Look
    private lateinit var list: LinearLayout
    private val store get() = Home.store

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Home.init(this)
        look = Look(this)
        title = "Home settings"
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(8), 0, dp(32)) }
        setContentView(ScrollView(this).apply { addView(list); setBackgroundColor(look.surface) })
        if (!Home.catalog.loaded) Home.catalog.refresh()
    }

    override fun onResume() {
        super.onResume()
        build()
    }

    private fun build() {
        list.removeAllViews()
        Guard.guard("settings", Unit) {
            // Home app.
            section("Home app")
            if (DefaultHome.isDefault(this)) note("NoteCard Home is your home app.")
            else {
                note("Make NoteCard Home the app you see when you press home. You can switch back any time in Settings → Apps → Default apps.")
                button("Make it my home app") { DefaultHome.request(this) }
            }
            button("Go to the home screen") {
                startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }

            // NoteCard.
            section("NoteCard")
            val installed = HomeLink.noteCardInstalled(this)
            val linked = installed && HomeLink.linked(this)
            note(when {
                linked -> "Linked to NoteCard. The theme is shared: change it here or in NoteCard and both follow."
                installed -> "NoteCard is installed, but this version can't share its theme yet. Update NoteCard and they'll link up. Until then the launcher keeps its own theme."
                else -> "NoteCard isn't installed. The launcher still wears NoteCard's themes."
            })
            button("Theme: ${look.themeName}") { themePicker() }
            if (look.hasScene) switch("Show ${look.themeName}'s scene on the home screen", store.sceneOnHome(look.theme)) { store.setSceneOnHome(look.theme, it) }
            if (installed) {
                button("Add NoteCard's widget to the home screen") {
                    startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra(HomeActivity.EXTRA_ADD_NOTECARD_WIDGET, true))
                }
                button("Open NoteCard") { HomeLink.openNoteCard(this) }
            }

            // Glance.
            section("At the top")
            switch("Show the date", store.showDate) { store.showDate = it }
            label("City next to the date (leave blank to hide it)")
            list.addView(EditText(this).apply {
                setText(store.city); hint = "For example Jamestown"
                isSingleLine = true; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
                setTextColor(look.onSurface); setHintTextColor(look.onSurfaceMuted)
                addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) {}
                    override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                    override fun afterTextChanged(s: Editable?) { store.city = s?.toString().orEmpty() }
                })
            }, LinearLayout.LayoutParams(-1, -2).apply { setMargins(dp(20), 0, dp(20), dp(8)) })
            note("Weather isn't shown: NoteCard Home never goes online.")

            // Home screen.
            section("Home screen")
            switch("Add new apps to the home screen", store.addNewApps) { store.addNewApps = it }

            // Search.
            section("Search")
            note("Search opens Brave Search in the Brave browser.")
            switch("If Brave isn't installed, use my default browser without asking", store.alwaysDefaultBrowser) { store.alwaysDefaultBrowser = it }
            button("Clear the suggested apps") { store.forgetUsage(); toast("Suggestions cleared") }

            // Layout.
            section("Layout")
            note("Your layout is kept on this phone and backed up automatically whenever NoteCard Home updates.")
            button("Export layout to a file") { export() }
            button("Import layout from a file") { import() }
            button("Restore a backup") { restorePicker() }
            button("Start over") { startOver() }

            // Problems.
            val problems = Guard.problems()
            if (problems.isNotEmpty()) {
                section("Recent problems")
                note("These didn't stop the home screen, but if something looks wrong they help explain why.")
                for (p in problems.take(8)) note(p, mono = true)
            }

            section("About")
            val (code, name) = Home.versionOf(this)
            note("NoteCard Home $name (build $code). Offline: no internet permission, no accounts, no analytics.")
        }
    }

    private fun themePicker() {
        val names = HomeLink.themeNames().mapIndexed { i, n -> if (i == look.theme) "$n  (now)" else n }.toTypedArray()
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Theme")
            .setItems(names) { _, i ->
                val both = HomeLink.setTheme(this, i)
                toast(if (both) "NoteCard changed too" else "Theme changed")
                recreate()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ------------------------------------------------------------------ layout files

    private fun export() {
        val name = "notecard-home-layout-" + java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(Date()) + ".json"
        try {
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json").putExtra(Intent.EXTRA_TITLE, name), EXPORT)
        } catch (e: Exception) { toast("No file picker found") }
    }

    private fun import() {
        try {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("application/json", "text/plain", "application/octet-stream")), IMPORT)
        } catch (e: Exception) { toast("No file picker found") }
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
                toast("Layout exported")
            } catch (e: Exception) { Guard.note("export", e); toast("Couldn't write that file") }
            IMPORT -> try {
                val text = contentResolver.openInputStream(uri)?.use { s ->
                    val bytes = s.readBytes()
                    if (bytes.size > 2_000_000) throw IllegalArgumentException("too big")
                    String(bytes, Charsets.UTF_8)
                } ?: return
                val l = LayoutCodec.decode(text)
                apply(l, "before-import", "Layout imported")
            } catch (e: LayoutCodec.BadLayout) { toast("That isn't a NoteCard Home layout file") }
            catch (e: Exception) { Guard.note("import", e); toast("Couldn't read that file") }
        }
    }

    /** Puts a layout in place (backing up the current one), then mentions apps it has that this phone doesn't. */
    private fun apply(l: HomeLayout, why: String, done: String) {
        Home.replace(l, why)
        val missing = if (Home.catalog.loaded) Home.layout.everything().filterIsInstance<AppItem>().filter { Home.catalog.find(it.app) == null } else emptyList()
        if (missing.isEmpty()) { toast(done); return }
        AlertDialog.Builder(this, dialogTheme())
            .setTitle(done)
            .setMessage("${missing.size} of its apps aren't on this phone. Their icons show as unavailable until you install them.")
            .setPositiveButton("Keep them", null)
            .setNegativeButton("Remove them") { _, _ ->
                for (m in missing) Home.layout.remove(m.id)
                Home.layout.compact()
                Home.changed()
            }
            .show()
    }

    private fun restorePicker() {
        val files = store.backups()
        if (files.isEmpty()) { toast("No backups yet"); return }
        val fmt = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
        val names = files.map { f ->
            val why = f.name.removePrefix("layout-").removeSuffix(".json").split('-').drop(2).joinToString(" ").ifEmpty { "backup" }
            "${fmt.format(Date(f.lastModified()))}  ·  $why"
        }.toTypedArray()
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Restore a backup")
            .setItems(names) { _, i ->
                try { apply(store.readBackup(files[i]), "before-restore", "Backup restored") }
                catch (e: Exception) { Guard.note("restore", e); toast("That backup couldn't be read") }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun startOver() {
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Start over?")
            .setMessage("The home screen goes back to how it was on day one. Your current layout is backed up first, so you can restore it.")
            .setPositiveButton("Start over") { _, _ ->
                Home.startOver()
                startActivity(Intent(this, HomeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ------------------------------------------------------------------ rows

    private fun section(t: String) = list.addView(TextView(this).apply {
        text = t; textSize = 14f; setTextColor(look.accent)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setPadding(dp(20), dp(24), dp(20), dp(6))
        isFocusable = false
        isAccessibilityHeading = true
    })

    private fun label(t: String) = list.addView(TextView(this).apply {
        text = t; textSize = 14f; setTextColor(look.onSurfaceMuted); setPadding(dp(20), dp(8), dp(20), 0)
    })

    private fun note(t: String, mono: Boolean = false) = list.addView(TextView(this).apply {
        text = t; textSize = if (mono) 12f else 14f; setTextColor(look.onSurfaceMuted)
        if (mono) typeface = Typeface.MONOSPACE
        setPadding(dp(20), dp(4), dp(20), dp(4))
    })

    private fun button(t: String, go: () -> Unit) = list.addView(TextView(this).apply {
        text = t; textSize = 16f; setTextColor(look.onSurface)
        gravity = Gravity.CENTER_VERTICAL
        minHeight = dp(52)
        setPadding(dp(20), 0, dp(20), 0)
        background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(Look.withAlpha(look.onSurface, 0.12f)), null, android.graphics.drawable.ColorDrawable(-1))
        isClickable = true; isFocusable = true
        setOnClickListener { go() }
    })

    @Suppress("DEPRECATION")
    private fun switch(t: String, on: Boolean, set: (Boolean) -> Unit) = list.addView(Switch(this).apply {
        text = t; textSize = 16f; setTextColor(look.onSurface)
        isChecked = on
        minHeight = dp(56)
        setPadding(dp(20), 0, dp(20), 0)
        setOnCheckedChangeListener { _, v -> set(v) }
    })

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    private fun dialogTheme(): Int = if (look.dark) android.R.style.Theme_DeviceDefault_Dialog_Alert else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert

    private companion object {
        const val EXPORT = 51
        const val IMPORT = 52
    }
}
