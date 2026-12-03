package dev.ethan.notecard.home

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetHostView
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import dev.ethan.notecard.HomeLink
import dev.ethan.notecard.home.model.WidgetItem
import kotlin.math.abs
import kotlin.math.ceil

/*
 * Widgets on the home screen: NoteCard's own widget (the cat, your streak, the last card's
 * backup nudge, a friend's note waiting) and any other app's. Hosted the standard Android way
 * (AppWidgetHost), so they're the real, live widgets.
 */

/** NoteCard's widget, which the home screen offers first. */
val NOTECARD_WIDGET = ComponentName(HomeLink.PKG, "${HomeLink.PKG}.CatWidget")

class WidgetHost(private val a: HomeActivity) {
    val manager: AppWidgetManager = AppWidgetManager.getInstance(a)
    private val host = AppWidgetHost(a.applicationContext, HOST_ID)
    private val views = HashMap<Int, AppWidgetHostView>()

    fun start() = Guard.guard("widgets start", Unit) { host.startListening() }
    fun stop() = Guard.guard("widgets stop", Unit) { host.stopListening() }

    fun allocate(): Int = host.allocateAppWidgetId()

    /** Opens the widget's own setup screen. True if it opened. */
    fun configure(act: android.app.Activity, widgetId: Int, request: Int): Boolean {
        host.startAppWidgetConfigureActivityForResult(act, widgetId, 0, request, null)
        return true
    }

    fun delete(widgetId: Int) {
        views.remove(widgetId)
        Guard.guard("widget delete", Unit) { host.deleteAppWidgetId(widgetId) }
    }

    fun info(widgetId: Int): AppWidgetProviderInfo? = try { manager.getAppWidgetInfo(widgetId) } catch (e: Exception) { null }

    /** The live widget view (kept between redraws so widgets don't flicker or reload). */
    fun view(widgetId: Int): View? {
        views[widgetId]?.let { v -> (v.parent as? ViewGroup)?.removeView(v); return v }
        val info = info(widgetId) ?: return null
        val v = Guard.guard("widget view", null) { host.createView(a.applicationContext, widgetId, info) } ?: return null
        views[widgetId] = v
        return v
    }

    /** Tells the widget how big it is now, in dp, so it can draw for that size. */
    fun sized(v: View, wPx: Int, hPx: Int) {
        val hv = v as? AppWidgetHostView ?: return
        val d = a.resources.displayMetrics.density
        val w = (wPx / d).toInt(); val h = (hPx / d).toInt()
        Guard.guard("widget size", Unit) {
            hv.updateAppWidgetOptions(Bundle().apply {
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, w)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, w)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, h)
                putInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, h)
            })
        }
    }

    /** Every widget the phone offers, NoteCard's first, then by app and name. */
    fun providers(): List<AppWidgetProviderInfo> = try {
        val pm = a.packageManager
        manager.getInstalledProvidersForProfile(null)
            .filter { (it.widgetCategory and AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN) != 0 }
            .sortedWith(compareBy<AppWidgetProviderInfo>({ it.provider != NOTECARD_WIDGET }, { appName(it) }, { it.loadLabel(pm) }))
    } catch (e: Exception) { Guard.note("widget list", e); emptyList() }

    fun appName(i: AppWidgetProviderInfo): String = try {
        a.packageManager.getApplicationLabel(a.packageManager.getApplicationInfo(i.provider.packageName, 0)).toString()
    } catch (e: Exception) { i.provider.packageName }

    /** How many cells a new widget should take. */
    fun spans(i: AppWidgetProviderInfo, cellW: Int, cellH: Int, cols: Int, rows: Int): Pair<Int, Int> {
        if (i.provider == NOTECARD_WIDGET) return cols to 1 // full width, like a banner
        val w = if (i.targetCellWidth > 0) i.targetCellWidth else ceil(i.minWidth / cellW.coerceAtLeast(1).toFloat()).toInt()
        val h = if (i.targetCellHeight > 0) i.targetCellHeight else ceil(i.minHeight / cellH.coerceAtLeast(1).toFloat()).toInt()
        return w.coerceIn(1, cols) to h.coerceIn(1, rows)
    }

    companion object { const val HOST_ID = 1024 }
}

/** Holds a widget on the grid. A long press opens its menu (the widget's own taps still work). */
@SuppressLint("ViewConstructor")
class WidgetFrame(private val a: HomeActivity, val item: WidgetItem) : FrameLayout(a) {
    var onLongPress: ((WidgetFrame) -> Unit)? = null
    var onSized: ((View, Int, Int) -> Unit)? = null
    private var pressed = false
    private var downX = 0f
    private var downY = 0f
    private val slop = ViewConfiguration.get(a).scaledTouchSlop
    private val longPress = Runnable {
        pressed = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        onLongPress?.invoke(this)
    }

    init {
        setPadding(a.dp(6), a.dp(6), a.dp(6), a.dp(6))
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_AUTO
    }

    fun hold(v: View) {
        removeAllViews()
        addView(v, LayoutParams(-1, -1))
    }

    /** Shown when the widget's app is gone or the widget can't be made. */
    fun missing() {
        hold(TextView(a).apply {
            text = "Widget isn't available.\nHold to remove it."
            gravity = Gravity.CENTER
            setTextColor(a.look.onSurfaceMuted)
            background = a.look.panel(a.look.barFill, 16)
        })
    }

    override fun onSizeChanged(w: Int, h: Int, ow: Int, oh: Int) {
        super.onSizeChanged(w, h, ow, oh)
        getChildAt(0)?.let { onSized?.invoke(it, w - paddingLeft - paddingRight, h - paddingTop - paddingBottom) }
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pressed = false; downX = e.x; downY = e.y
                postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
            }
            MotionEvent.ACTION_MOVE -> if (abs(e.x - downX) > slop || abs(e.y - downY) > slop) removeCallbacks(longPress)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(longPress)
        }
        return pressed
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) { removeCallbacks(longPress); pressed = false }
        return true
    }

    override fun performLongClick(): Boolean { onLongPress?.invoke(this); return true }
}

// ---------------------------------------------------------------------- adding, sizing, removing

/** Picks a widget to add. */
fun HomeActivity.widgetPicker() {
    val host = widgets ?: return
    val list = host.providers()
    if (list.isEmpty()) { toast("No widgets found"); return }
    val names = list.map { i ->
        val label = i.loadLabel(packageManager) ?: ""
        if (i.provider == NOTECARD_WIDGET) "NoteCard: $label" else "${host.appName(i)}: $label"
    }.toTypedArray()
    AlertDialog.Builder(this, dialogTheme())
        .setTitle("Add a widget")
        .setItems(names) { _, n -> addWidget(list[n]) }
        .setNegativeButton("Cancel", null)
        .show()
}

/** The long-press menu for a widget: its size, and removing it. */
fun HomeActivity.widgetMenu(f: WidgetFrame) {
    val p = layout.placed(f.item.id) ?: return
    val sizes = ArrayList<Pair<Int, Int>>()
    for (h in 1..layout.rows) for (w in 1..layout.cols) {
        if (layout.fits(p.page, p.x, p.y, w, h, ignore = f.item.id)) sizes.add(w to h)
    }
    val labels = sizes.map { (w, h) -> "Size: $w × $h" + if (w == p.w && h == p.h) "  (now)" else "" } + "Remove widget"
    AlertDialog.Builder(this, dialogTheme())
        .setTitle(widgets?.info(f.item.widgetId)?.loadLabel(packageManager) ?: "Widget")
        .setItems(labels.toTypedArray()) { _, n ->
            if (n == sizes.size) removeWidget(f.item.id)
            else if (layout.resize(f.item.id, sizes[n].first, sizes[n].second)) Home.changed()
        }
        .setNegativeButton("Cancel", null)
        .show()
}

fun HomeActivity.removeWidget(id: Long) {
    val w = layout.item(id) as? WidgetItem ?: return
    if (layout.remove(id)) {
        widgets?.delete(w.widgetId)
        layout.compact()
        Home.changed()
    }
}
