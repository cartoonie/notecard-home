package dev.ethan.notecard.home

import dev.ethan.notecard.R
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Typeface
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.AbsListView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SectionIndexer
import android.widget.TextView
import dev.ethan.notecard.home.model.SearchMatch
import dev.ethan.notecard.home.model.Command
import dev.ethan.notecard.home.model.Commands
import dev.ethan.notecard.HomeLink
import dev.ethan.notecard.NotesHere
import dev.ethan.notecard.home.model.SettingsShortcuts
import dev.ethan.notecard.home.model.Usage
import kotlin.math.abs

/**
 * The app drawer: swipe up anywhere on the home screen. A search box at the top, a row of
 * suggestions from how often you open things, then every app A to Z (with a fast-scroll letter
 * on the right). Typing searches apps, settings shortcuts and, with Enter, the web with Brave.
 * Swipe down from the top of the list, or press back, to close it.
 */
@SuppressLint("ViewConstructor")
class Drawer(private val a: HomeActivity) : FrameLayout(a) {
    private val body = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
    val search: EditText
    private val clear: ImageView
    private val suggest = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
    private val suggestLabel: TextView
    private val grid: GridView
    private val results = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
    private val resultsScroll = ScrollView(a)
    private val adapter = AppsAdapter()

    /** 0 = closed (off the bottom), 1 = open. */
    var progress = 0f
        private set

    init {
        // The theme's own background (Aero's sky, Riced's wallpaper…) or colour, and its scene.
        background = a.look.ground() ?: android.graphics.drawable.ColorDrawable(a.look.surface)
        a.look.scene()?.let { sc ->
            sc.importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
            addView(sc, LayoutParams(-1, -1))
        }
        isClickable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        val pad = a.dp(16)

        // Search box.
        val bar = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = a.look.panel(a.look.surfaceHigh, 28)
            setPadding(a.dp(16), 0, a.dp(6), 0)
        }
        bar.addView(ImageView(a).apply {
            setImageResource(R.drawable.ic_search); setColorFilter(a.look.onSurfaceMuted)
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(a.dp(22), a.dp(22)))
        search = EditText(a).apply {
            hint = "Search apps, settings and the web"
            background = null
            isSingleLine = true
            textSize = 16f
            typeface = a.look.tag
            setTextColor(a.look.onSurface); setHintTextColor(a.look.onSurfaceMuted)
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
            setPadding(a.dp(12), a.dp(14), a.dp(8), a.dp(14))
            setOnEditorActionListener { _, id, ev ->
                val enter = id == EditorInfo.IME_ACTION_SEARCH || (ev != null && ev.keyCode == KeyEvent.KEYCODE_ENTER && ev.action == KeyEvent.ACTION_DOWN)
                if (enter) a.submitSearch(text.toString())
                enter
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { query(s?.toString().orEmpty()) }
            })
        }
        bar.addView(search, LinearLayout.LayoutParams(0, -2, 1f))
        clear = ImageView(a).apply {
            setImageResource(R.drawable.ic_close); setColorFilter(a.look.onSurfaceMuted)
            setPadding(a.dp(12), a.dp(12), a.dp(12), a.dp(12))
            contentDescription = "Clear search"
            visibility = GONE
            setOnClickListener { search.setText("") }
        }
        bar.addView(clear, LinearLayout.LayoutParams(a.dp(48), a.dp(48)))
        body.addView(bar, LinearLayout.LayoutParams(-1, a.dp(56)).apply { setMargins(pad, a.dp(8), pad, a.dp(8)) })

        // Suggestions.
        suggestLabel = sectionLabel("Suggested")
        body.addView(suggestLabel)
        body.addView(suggest, LinearLayout.LayoutParams(-1, a.dp(96)).apply { setMargins(a.dp(8), 0, a.dp(8), 0) })
        body.addView(View(a).apply { setBackgroundColor(Look.withAlpha(a.look.onSurfaceMuted, 0.25f)) },
            LinearLayout.LayoutParams(-1, a.dp(1)).apply { setMargins(pad + a.dp(8), a.dp(6), pad + a.dp(8), a.dp(6)) })

        // Every app.
        grid = GridView(a).apply {
            numColumns = 4
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            this.adapter = this@Drawer.adapter
            isFastScrollEnabled = true
            isVerticalScrollBarEnabled = false
            selector = Look.round(Look.withAlpha(a.look.onSurface, 0.08f), a.dp(16).toFloat())
            setPadding(a.dp(8), 0, a.dp(8), a.dp(24))
            clipToPadding = false
            setOnScrollListener(object : AbsListView.OnScrollListener {
                override fun onScrollStateChanged(v: AbsListView?, state: Int) {
                    if (state == AbsListView.OnScrollListener.SCROLL_STATE_TOUCH_SCROLL) a.hideKeyboard(search)
                }
                override fun onScroll(v: AbsListView?, first: Int, visible: Int, total: Int) {}
            })
        }
        val stack = FrameLayout(a)
        stack.addView(grid, LayoutParams(-1, -1))
        resultsScroll.addView(results, LayoutParams(-1, -2))
        resultsScroll.visibility = GONE
        stack.addView(resultsScroll, LayoutParams(-1, -1))
        body.addView(stack, LinearLayout.LayoutParams(-1, 0, 1f))
        addView(body, LayoutParams(-1, -1))
    }

    private fun sectionLabel(t: String) = TextView(a).apply {
        text = t; textSize = 13f; typeface = a.look.head
        setTextColor(a.look.onSurfaceMuted)
        setPadding(a.dp(24), a.dp(4), a.dp(24), a.dp(4))
        isAllCaps = false
    }

    /** Fits the drawer between the status bar and the keyboard or navigation bar. */
    fun applyInsets(top: Int, bottom: Int) {
        body.setPadding(0, top, 0, 0)
        grid.setPadding(a.dp(8), 0, a.dp(8), bottom + a.dp(24))
        resultsScroll.setPadding(0, 0, 0, bottom + a.dp(24))
        resultsScroll.clipToPadding = false
    }

    // ------------------------------------------------------------------ content

    /** The catalog changed (apps installed or removed). */
    fun reload() {
        adapter.notifyDataSetChanged()
        fillSuggestions()
        if (search.text.isNotEmpty()) query(search.text.toString())
    }

    private fun fillSuggestions() {
        suggest.removeAllViews()
        val keys = Usage.top(a.store.usage(), System.currentTimeMillis(), 4) { a.catalog.find(it) != null }
        val show = keys.isNotEmpty()
        suggestLabel.visibility = if (show) VISIBLE else GONE
        suggest.visibility = if (show) VISIBLE else GONE
        for (k in keys) {
            val app = a.catalog.find(k) ?: continue
            suggest.addView(Guard.view(a, "suggestion") { a.drawerIcon(app) }, LinearLayout.LayoutParams(0, -1, 1f))
        }
        for (i in keys.size until 4) suggest.addView(View(a), LinearLayout.LayoutParams(0, -1, 1f))
    }

    private fun query(q: String) {
        clear.visibility = if (q.isEmpty()) GONE else VISIBLE
        if (q.isBlank()) {
            resultsScroll.visibility = GONE
            grid.visibility = VISIBLE
            return
        }
        grid.visibility = INVISIBLE
        resultsScroll.visibility = VISIBLE
        results.removeAllViews()
        Guard.guard("search", Unit) { fillResults(q.trim()) }
    }

    private fun fillResults(q: String) {
        // A command (calc, convert, timer, wifi, theme…) goes first: Enter runs it.
        Commands.parse(q, HomeLink.themeNames())?.let { cmd ->
            results.addView(resultRow(commandIcon(cmd), cmd.title, cmd.sub ?: "Enter to run") { a.runCommand(cmd) })
        }
        val apps = SearchMatch.rank(q, a.catalog.apps, { it.label }).take(8)
        if (apps.isNotEmpty()) {
            results.addView(sectionLabel("Apps"))
            var row: LinearLayout? = null
            apps.forEachIndexed { i, app ->
                if (i % 4 == 0) {
                    row = LinearLayout(a)
                    results.addView(row, LinearLayout.LayoutParams(-1, a.dp(96)).apply { setMargins(a.dp(8), 0, a.dp(8), 0) })
                }
                row?.addView(Guard.view(a, "result") { a.drawerIcon(app) }, LinearLayout.LayoutParams(0, -1, 1f))
            }
            val rest = apps.size % 4
            if (rest != 0) repeat(4 - rest) { row?.addView(View(a), LinearLayout.LayoutParams(0, -1, 1f)) }
        }
        // Note titles from the card that's open on the NoteCard page (only while it's unlocked).
        val notes = SearchMatch.rank(q, NotesHere.titles(), { it }).take(5)
        if (notes.isNotEmpty()) {
            results.addView(sectionLabel("On your card"))
            for (t in notes) results.addView(resultRow(R.drawable.ic_notes, t, null) { a.openNote(t) })
        }
        results.addView(resultRow(R.drawable.ic_search, "Search Brave for “$q”", if (a.braveInstalled()) "Opens in Brave" else "Brave isn't installed") { a.webSearch(q) })
        val settings = SettingsShortcuts.find(q)
        if (settings.isNotEmpty()) {
            results.addView(sectionLabel("Settings"))
            for (s in settings) results.addView(resultRow(R.drawable.ic_sliders, s.label, null) { a.openSetting(s.action) })
        }
        // Milestone 2 adds note titles from an unlocked card here.
    }

    private fun commandIcon(c: Command): Int = when (c) {
        is Command.Calc, is Command.Convert -> R.drawable.ic_sliders
        is Command.Timer -> R.drawable.ic_refresh
        is Command.Theme -> R.drawable.ic_swatch
        is Command.NoteCard -> R.drawable.ic_notes
        is Command.Launcher -> R.drawable.ic_sliders
        is Command.Control -> R.drawable.ic_sliders
    }

    private fun resultRow(icon: Int, title: String, sub: String?, go: () -> Unit): View {
        val row = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = a.dp(56)
            setPadding(a.dp(24), a.dp(6), a.dp(16), a.dp(6))
            isClickable = true; isFocusable = true
            background = a.ripple()
            contentDescription = if (sub != null) "$title. $sub" else title
            setOnClickListener { go() }
        }
        row.addView(ImageView(a).apply { setImageResource(icon); setColorFilter(a.look.accent) }, LinearLayout.LayoutParams(a.dp(22), a.dp(22)))
        val col = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL; setPadding(a.dp(18), 0, 0, 0) }
        col.addView(TextView(a).apply { text = title; textSize = 16f; typeface = a.look.tag; setTextColor(a.look.onSurface) })
        if (sub != null) col.addView(TextView(a).apply { text = sub; textSize = 13f; setTextColor(a.look.onSurfaceMuted) })
        row.addView(col, LinearLayout.LayoutParams(0, -2, 1f))
        return row
    }

    // ------------------------------------------------------------------ opening and closing

    fun setProgress(p: Float) {
        progress = p.coerceIn(0f, 1f)
        translationY = (1f - progress) * height.coerceAtLeast(1)
        visibility = if (progress > 0f) VISIBLE else INVISIBLE
        importantForAccessibility = if (progress >= 1f) IMPORTANT_FOR_ACCESSIBILITY_AUTO else IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    /** Called just before it starts opening. */
    fun prepare() {
        if (adapter.count == 0 || adapter.stale) { adapter.notifyDataSetChanged() }
        fillSuggestions()
    }

    /** Called when it has closed: back to the top, search cleared. */
    fun reset() {
        if (search.text.isNotEmpty()) search.setText("")
        grid.setSelection(0)
        a.hideKeyboard(search)
    }

    fun focusSearch() {
        search.requestFocus()
        search.post {
            val c = search.windowInsetsController
            if (c != null) c.show(android.view.WindowInsets.Type.ime())
            else (a.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(search, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    // Swipe down from the top of the list closes it.
    private var downY = 0f
    private var downX = 0f
    private var closing = false
    private val slop = ViewConfiguration.get(a).scaledTouchSlop

    private fun atTop(): Boolean = if (resultsScroll.visibility == VISIBLE) !resultsScroll.canScrollVertically(-1) else !grid.canScrollVertically(-1)

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downY = e.rawY; downX = e.rawX; closing = false }
            MotionEvent.ACTION_MOVE -> {
                val dy = e.rawY - downY
                if (!closing && dy > slop && dy > abs(e.rawX - downX) * 1.2f && atTop()) { closing = true; a.hideKeyboard(search) }
            }
        }
        return closing
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!closing) return super.onTouchEvent(e)
        a.drawerDrag(e, fromHome = false)
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) closing = false
        return true
    }

    // ------------------------------------------------------------------ the A to Z list

    private inner class AppsAdapter : BaseAdapter(), SectionIndexer {
        var stale = true
        private var sections: Array<String> = emptyArray()
        private var sectionStart = IntArray(0)
        private var sectionOf = IntArray(0)

        override fun notifyDataSetChanged() {
            index()
            stale = false
            super.notifyDataSetChanged()
        }

        private fun letter(label: String): String {
            val c = SearchMatch.norm(label).firstOrNull() ?: return "#"
            return if (c.isLetter()) c.uppercaseChar().toString() else "#"
        }

        private fun index() {
            val apps = a.catalog.apps
            val secs = ArrayList<String>(); val starts = ArrayList<Int>()
            val of = IntArray(apps.size)
            apps.forEachIndexed { i, app ->
                val l = letter(app.label)
                if (secs.isEmpty() || secs.last() != l) { secs.add(l); starts.add(i) }
                of[i] = secs.size - 1
            }
            sections = secs.toTypedArray(); sectionStart = starts.toIntArray(); sectionOf = of
        }

        override fun getCount() = a.catalog.apps.size
        override fun getItem(i: Int) = a.catalog.apps[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getSections(): Array<Any> = arrayOf(*sections)
        override fun getPositionForSection(s: Int) = sectionStart.getOrElse(s.coerceIn(0, maxOf(0, sectionStart.size - 1))) { 0 }
        override fun getSectionForPosition(p: Int) = sectionOf.getOrElse(p) { 0 }

        override fun getView(i: Int, convert: View?, parent: ViewGroup?): View {
            val app = a.catalog.apps.getOrNull(i) ?: return View(a)
            val v = convert as? IconView ?: a.newDrawerIcon()
            return Guard.guard("drawer icon", v) {
                v.layoutParams = AbsListView.LayoutParams(-1, a.dp(100))
                a.bindDrawerIcon(v, app)
                v
            }
        }
    }
}
