package dev.ethan.notecard.home

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Typeface
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import dev.ethan.notecard.home.model.SearchMatch

/**
 * Keeping the home screen up no matter what. Every icon, panel and menu is built inside guard(),
 * so one bad app icon or a broken panel shows a gap instead of taking the home screen down.
 * If the launcher still crashes twice within a minute of starting, the next start shows the
 * plain fallback list instead, so you can always open your apps.
 */
object Guard {
    private const val TAG = "NoteCardHome"
    private var prefs: SharedPreferences? = null
    private val recent = ArrayDeque<String>()

    fun init(c: Context) {
        if (prefs != null) return
        prefs = c.getSharedPreferences("problems", Context.MODE_PRIVATE)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try { crashed(e) } catch (_: Throwable) { }
            previous?.uncaughtException(t, e)
        }
    }

    /** Remembers a problem (shown in Home settings → Recent problems). */
    fun note(what: String, e: Throwable) {
        Log.w(TAG, what, e)
        val line = "$what: ${e.javaClass.simpleName}: ${e.message ?: ""}".take(300)
        synchronized(recent) {
            recent.addFirst(line)
            while (recent.size > 20) recent.removeLast()
        }
    }

    fun problems(): List<String> = synchronized(recent) { recent.toList() } +
        (prefs?.getString("last_crash", null)?.let { listOf("Crash: $it") } ?: emptyList())

    /** Runs [f]; if it throws, notes it and returns [fallback] instead. */
    inline fun <T> guard(what: String, fallback: T, f: () -> T): T = try { f() } catch (e: Throwable) {
        if (e is VirtualMachineError) throw e
        note(what, e)
        fallback
    }

    /** A view built by [f], or a small empty placeholder if building it fails. */
    inline fun view(c: Context, what: String, f: () -> View): View = guard(what, null) { f() } ?: View(c)

    private fun crashed(e: Throwable) {
        val p = prefs ?: return
        val now = System.currentTimeMillis()
        val started = p.getLong("started", 0L)
        val recentCrashes = if (now - started < 60_000) p.getInt("early_crashes", 0) + 1 else 0
        p.edit()
            .putString("last_crash", "${e.javaClass.simpleName}: ${e.message ?: ""}".take(300))
            .putInt("early_crashes", recentCrashes)
            .commit()
    }

    /** Call when the home screen starts. True if it should start in the fallback list. */
    fun starting(): Boolean {
        val p = prefs ?: return false
        val safe = p.getInt("early_crashes", 0) >= 2
        p.edit().putLong("started", System.currentTimeMillis()).apply()
        return safe
    }

    /** The full home screen worked for a while (or you asked to try again): forget the crashes. */
    fun settled() { prefs?.edit()?.putInt("early_crashes", 0)?.apply() }
}

/**
 * The plain home screen: a search box and every app in a list. No layout, no folders, no
 * animation, nothing that can go wrong. Shown when the full home screen can't be built.
 */
class FallbackHome(private val a: HomeActivity, reason: String?) : LinearLayout(a) {
    private var all = a.catalog.apps
    private var shown = all
    private val adapter = object : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(i: Int) = shown[i]
        override fun getItemId(i: Int) = i.toLong()
        override fun getView(i: Int, convert: View?, parent: ViewGroup?): View {
            val row = convert as? LinearLayout ?: LinearLayout(a).apply {
                orientation = HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
                minimumHeight = a.dp(56); setPadding(a.dp(16), 0, a.dp(16), 0)
                addView(ImageView(a), LayoutParams(a.dp(36), a.dp(36)))
                addView(TextView(a).apply { textSize = 16f; setPadding(a.dp(16), 0, 0, 0); setTextColor(a.look.onSurface) }, LayoutParams(0, -2, 1f))
            }
            val app = shown[i]
            val img = row.getChildAt(0) as ImageView
            img.setImageBitmap(null)
            img.tag = app.ref.key
            a.icons.app(app, a.dp(36)) { b -> if (img.tag == app.ref.key) img.setImageBitmap(b) }
            (row.getChildAt(1) as TextView).text = app.label
            row.contentDescription = app.label
            return row
        }
    }

    init {
        orientation = VERTICAL
        setBackgroundColor(a.look.surface)
        val pad = a.dp(16)
        setPadding(0, a.insetTop + pad, 0, a.insetBottom)
        setOnApplyWindowInsetsListener { _, ins ->
            val s = ins.getInsets(android.view.WindowInsets.Type.systemBars())
            val ime = ins.getInsets(android.view.WindowInsets.Type.ime())
            setPadding(0, s.top + pad, 0, maxOf(s.bottom, ime.bottom))
            ins
        }
        addView(TextView(a).apply {
            text = "Simple home screen"
            textSize = 22f; typeface = Typeface.DEFAULT_BOLD; setTextColor(a.look.onSurface)
            setPadding(pad, 0, pad, a.dp(4))
        })
        addView(TextView(a).apply {
            text = (reason ?: "Something went wrong with the full home screen.") + " Your apps are all here."
            textSize = 14f; setTextColor(a.look.onSurfaceMuted); setPadding(pad, 0, pad, a.dp(8))
        })
        val actions = LinearLayout(a).apply { setPadding(pad, 0, pad, a.dp(8)) }
        actions.addView(a.textButton("Try the full home screen") { Guard.settled(); a.recreate() })
        actions.addView(a.textButton("Home settings") { a.openSettings() })
        addView(actions)
        val search = EditText(a).apply {
            hint = "Search apps"; isSingleLine = true; textSize = 16f
            setTextColor(a.look.onSurface); setHintTextColor(a.look.onSurfaceMuted)
            background = a.pill(a.look.surfaceHigh)
            setPadding(pad, a.dp(12), pad, a.dp(12))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, af: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    val q = s?.toString().orEmpty()
                    shown = if (q.isBlank()) all else SearchMatch.rank(q, all, { it.label })
                    adapter.notifyDataSetChanged()
                }
            })
        }
        addView(search, LayoutParams(-1, -2).apply { setMargins(pad, 0, pad, a.dp(8)) })
        addView(ListView(a).apply {
            this.adapter = this@FallbackHome.adapter
            divider = null
            setOnItemClickListener { _, v, i, _ -> a.launch(shown[i], v) }
        }, LayoutParams(-1, 0, 1f))
        if (all.isEmpty()) a.catalog.refresh { shownReload() }
    }

    private fun shownReload() {
        all = a.catalog.apps
        shown = all
        adapter.notifyDataSetChanged()
    }
}
