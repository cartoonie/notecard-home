package dev.ethan.notecard.home

import dev.ethan.notecard.R
import android.app.AlertDialog
import android.content.pm.ApplicationInfo
import android.content.pm.ShortcutInfo
import android.graphics.Rect
import android.graphics.Typeface
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import dev.ethan.notecard.home.model.AppItem
import dev.ethan.notecard.home.model.FolderItem
import dev.ethan.notecard.home.model.ShortcutItem
import java.util.concurrent.Executors

/*
 * The long-press menus, the folder panel and the small dialogs. Every one is a plain card in the
 * popup layer over the home screen, so tapping outside or pressing back closes it.
 */

private val menuIo = Executors.newSingleThreadExecutor { r -> Thread(r, "home-menu") }

/** One action at the bottom of a long-press menu. */
class MenuAction(val icon: Int, val label: String, val go: () -> Unit)

private fun HomeActivity.card(): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    background = look.panel(look.surface, 24)
    elevation = dp(8).toFloat()
    setPadding(0, dp(8), 0, dp(8))
    isClickable = true
}

private fun HomeActivity.menuRow(icon: Int, label: String, tint: Boolean, go: () -> Unit): View {
    val row = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = dp(52)
        setPadding(dp(18), 0, dp(20), 0)
        background = ripple()
        isClickable = true; isFocusable = true
        contentDescription = label
        setOnClickListener { closePopups(); go() }
    }
    row.addView(ImageView(this).apply {
        setImageResource(icon)
        if (tint) setColorFilter(look.onSurfaceMuted)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    }, LinearLayout.LayoutParams(dp(24), dp(24)))
    row.addView(TextView(this).apply {
        text = label; textSize = 15f; typeface = look.tag; setTextColor(look.onSurface); setPadding(dp(16), 0, 0, 0)
        maxLines = 1
    }, LinearLayout.LayoutParams(-2, -2))
    return row
}

/** Shows [card] next to [anchor] (above it if there's room, otherwise below). */
private fun HomeActivity.showNear(card: View, anchor: Rect) {
    val w = dp(260)
    card.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(root.height, View.MeasureSpec.AT_MOST))
    val h = card.measuredHeight
    val margin = dp(8)
    val x = (anchor.centerX() - w / 2).coerceIn(margin, root.width - w - margin)
    val above = anchor.top - h - margin
    val y = if (above > insetTop + margin) above else (anchor.bottom + margin).coerceAtMost(root.height - h - insetBottom - margin)
    showPopup(card, FrameLayout.LayoutParams(w, -2).apply { leftMargin = x; topMargin = y.coerceAtLeast(insetTop) })
}

/** The long-press menu for an icon: the app's shortcuts (when NoteCard Home is your home app),
 *  then what you can do with it. [onHome] is false for icons in the drawer. */
fun HomeActivity.itemMenu(v: IconView, onHome: Boolean) {
    val anchor = Rect().also { v.getGlobalVisibleRect(it) }
    val c = card()
    val actions = ArrayList<MenuAction>()
    val item = if (onHome) layout.item(v.itemId) else null
    val app = v.app
    when {
        item is FolderItem -> {
            actions.add(MenuAction(R.drawable.ic_pencil, "Rename") { renameDialog(item.id, item.name, "Folder name") })
            actions.add(MenuAction(R.drawable.ic_close, "Remove") { confirmRemoveFolder(item.id) })
        }
        item is ShortcutItem -> {
            actions.add(MenuAction(R.drawable.ic_pencil, "Rename") { renameDialog(item.id, item.label, "Name") })
            actions.add(MenuAction(R.drawable.ic_close, "Remove") { removeItem(item.id) })
        }
        app != null -> {
            actions.add(MenuAction(R.drawable.ic_info, "App info") { appInfo(app, v) })
            if (onHome && item != null) {
                actions.add(MenuAction(R.drawable.ic_pencil, "Rename") { renameDialog(item.id, (item as? AppItem)?.label ?: "", "Name (blank for the app's own)", app.label) })
                if (layout.where(item.id) !is dev.ethan.notecard.home.model.Where.Dock && layout.dock.any { it == null })
                    actions.add(MenuAction(R.drawable.ic_pin, "Add to dock") { addToDock(item.id) })
                actions.add(MenuAction(R.drawable.ic_close, "Remove") { removeItem(item.id) })
            } else if (!layout.contains(app.ref)) {
                actions.add(MenuAction(R.drawable.ic_plus, "Add to home") { addToHome(app) })
            }
            if (canUninstall(app) && !app.isWork) actions.add(MenuAction(R.drawable.ic_trash, "Uninstall") { uninstall(app) })
        }
        item != null -> actions.add(MenuAction(R.drawable.ic_close, "Remove") { removeItem(item.id) })
    }
    if (actions.isEmpty()) return

    // Shortcuts load in the background and slot in above the actions.
    val shortcutsBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    c.addView(shortcutsBox)
    for (act in actions) c.addView(menuRow(act.icon, act.label, true, act.go))
    showNear(c, anchor)
    if (app != null && catalog.canUseShortcuts()) {
        menuIo.execute {
            val list = catalog.shortcutsFor(app)
            runOnUiThread {
                if (c.parent == null || list.isEmpty()) return@runOnUiThread
                Guard.guard("shortcuts", Unit) {
                    for (s in list) shortcutsBox.addView(shortcutRow(s))
                    shortcutsBox.addView(View(this).apply { setBackgroundColor(Look.withAlpha(look.onSurfaceMuted, 0.2f)) },
                        LinearLayout.LayoutParams(-1, dp(1)).apply { setMargins(dp(16), dp(4), dp(16), dp(4)) })
                    showNear(c, anchor)
                }
            }
        }
    }
}

private fun HomeActivity.shortcutRow(s: ShortcutInfo): View {
    val label = (s.shortLabel ?: s.longLabel ?: "").toString()
    val row = menuRow(0, label, false) { startShortcut(s) } as LinearLayout
    val img = row.getChildAt(0) as ImageView
    icons.shortcut(catalog.launcher, s, dp(24)) { b -> img.setImageBitmap(b) }
    row.setOnLongClickListener { closePopups(); pinShortcut(s); true }
    row.contentDescription = "$label. Long-press to add to home"
    return row
}

/** Long-press on an empty spot of the home screen. */
fun HomeActivity.homeMenu(anchorX: Int, anchorY: Int) {
    val c = card()
    c.addView(menuRow(R.drawable.ic_swatch, "Wallpaper and style", true) { openWallpaper() })
    c.addView(menuRow(R.drawable.ic_plus, "Widgets", true) { widgetPicker() })
    c.addView(menuRow(R.drawable.ic_sliders, "Home settings", true) { openSettings() })
    showNear(c, Rect(anchorX, anchorY, anchorX, anchorY))
}

/** A folder, opened: its name (tap to rename) and its apps. Long-press an app to drag it out. */
fun HomeActivity.openFolder(id: Long, from: View?) {
    val f = layout.item(id) as? FolderItem ?: return
    val c = card().apply { setPadding(dp(12), dp(16), dp(12), dp(16)) }
    val name = EditText(this).apply {
        setText(f.name)
        hint = "Unnamed folder"
        textSize = 20f; typeface = look.head
        gravity = Gravity.CENTER
        background = null
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        imeOptions = EditorInfo.IME_ACTION_DONE
        setTextColor(look.onSurface); setHintTextColor(look.onSurfaceMuted)
        contentDescription = "Folder name"
        setOnEditorActionListener { _, _, _ -> commitFolderName(id, text.toString()); hideKeyboard(this); clearFocus(); true }
        setOnFocusChangeListener { _, has -> if (!has) commitFolderName(id, text.toString()) }
    }
    c.addView(name, LinearLayout.LayoutParams(-1, -2))
    val gridBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    var row: LinearLayout? = null
    f.items.forEachIndexed { i, it ->
        if (i % 4 == 0) { row = LinearLayout(this); gridBox.addView(row, LinearLayout.LayoutParams(-1, dp(100))) }
        row?.addView(Guard.view(this, "folder icon") { folderIcon(it) }, LinearLayout.LayoutParams(0, -1, 1f))
    }
    val rest = f.items.size % 4
    if (rest != 0) repeat(4 - rest) { row?.addView(View(this), LinearLayout.LayoutParams(0, -1, 1f)) }
    val scroll = ScrollView(this).apply { addView(gridBox) }
    c.addView(scroll, LinearLayout.LayoutParams(-1, -2))
    val w = (root.width - dp(32)).coerceAtMost(dp(420))
    val maxH = (root.height * 0.6f).toInt()
    c.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(maxH, View.MeasureSpec.AT_MOST))
    val h = c.measuredHeight.coerceAtMost(maxH)
    showPopup(c, FrameLayout.LayoutParams(w, h).apply { gravity = Gravity.CENTER_HORIZONTAL; topMargin = ((root.height - h) / 2).coerceAtLeast(insetTop) }, dim = true)
    c.scaleX = 0.9f; c.scaleY = 0.9f; c.alpha = 0f
    c.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(160).start()
    c.announceForAccessibility((if (f.name.isBlank()) "Folder" else f.name) + " opened")
    openFolderId = id
}

private fun HomeActivity.commitFolderName(id: Long, text: String) {
    val f = layout.item(id) as? FolderItem ?: return
    if (f.name == text.trim()) return
    layout.rename(id, text)
    changed()
}

/** A text box in a small dialog, for renaming apps, shortcuts and folders. */
fun HomeActivity.renameDialog(id: Long, current: String, hint: String, placeholder: String? = null) {
    val box = EditText(this).apply {
        setText(current); setSelection(text.length)
        this.hint = placeholder ?: hint
        isSingleLine = true
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
    }
    val wrap = FrameLayout(this).apply { setPadding(dp(24), dp(8), dp(24), 0); addView(box) }
    AlertDialog.Builder(this, dialogTheme())
        .setTitle("Rename")
        .setMessage(hint)
        .setView(wrap)
        .setPositiveButton("Save") { _, _ -> if (layout.rename(id, box.text.toString())) changed() }
        .setNegativeButton("Cancel", null)
        .show()
    box.requestFocus()
}

fun HomeActivity.confirmRemoveFolder(id: Long) {
    val f = layout.item(id) as? FolderItem ?: return
    AlertDialog.Builder(this, dialogTheme())
        .setTitle("Remove folder?")
        .setMessage("The folder and its ${f.items.size} icons come off the home screen. The apps stay installed.")
        .setPositiveButton("Remove") { _, _ -> removeItem(id) }
        .setNegativeButton("Cancel", null)
        .show()
}

/** Brave isn't installed: offer the default browser instead. */
fun HomeActivity.offerDefaultBrowser(url: String) {
    val name = defaultBrowserName()
    AlertDialog.Builder(this, dialogTheme())
        .setTitle("Brave isn't installed")
        .setMessage("Search with ${name ?: "your default browser"} instead?")
        .setPositiveButton("Search") { _, _ -> openInDefaultBrowser(url) }
        .setNeutralButton("Always") { _, _ -> store.alwaysDefaultBrowser = true; openInDefaultBrowser(url) }
        .setNegativeButton("Cancel", null)
        .show()
}

/** Apps that came with the phone can't be uninstalled (only disabled, from App info). */
fun canUninstall(app: AppInfo): Boolean = (app.info.applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM) == 0
