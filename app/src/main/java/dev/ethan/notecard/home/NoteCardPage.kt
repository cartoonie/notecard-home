package dev.ethan.notecard.home

import android.annotation.SuppressLint
import android.graphics.Typeface
import android.nfc.NfcAdapter
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.ethan.notecard.C
import dev.ethan.notecard.HomeLink
import dev.ethan.notecard.Looks
import java.util.concurrent.Executors

/**
 * The NoteCard page: swipe right from the first home page.
 *
 * The cat lives here, with your stats, the card cat (if you adopted one) and a friend's note
 * waiting. While this page is showing the launcher reads cards (reader mode), so tap-to-pay still
 * works everywhere else. Hold a card to the phone and the cat perks up, then NoteCard's own
 * screens open right over the page (NotesHere), in the same theme.
 */
@SuppressLint("ViewConstructor")
class NoteCardPage(private val a: HomeActivity) : FrameLayout(a) {
    val cat = CatBody(a)
    private val title: TextView
    private val sub: TextView
    private val statsRow = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
    private val petLine: TextView
    private val mailLine: TextView
    private val hint: TextView
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "notecard-page") }

    init {
        val col = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(a.dp(20), a.dp(8), a.dp(20), a.dp(12))
        }
        // Header: the theme's logo and NoteCard.
        val head = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(ImageView(a).apply {
            setImageResource(a.look.logo); a.look.logoTint?.let { setColorFilter(it) }
            importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(a.dp(36), a.dp(36)))
        title = TextView(a).apply {
            text = "NoteCard"; textSize = 26f; typeface = a.look.head; setTextColor(a.look.homeText)
            setPadding(a.dp(12), 0, 0, 0)
            if (a.look.homeShadow != 0) setShadowLayer(a.dp(3).toFloat(), 0f, a.dp(1).toFloat(), a.look.homeShadow)
            isAccessibilityHeading = true
        }
        head.addView(title, LinearLayout.LayoutParams(0, -2, 1f))
        head.addView(a.textButton("Open") { dev.ethan.notecard.NotesHere.open(a, null, null) })
        col.addView(head)
        sub = TextView(a).apply {
            textSize = 14f; typeface = a.look.tag; setTextColor(Look.withAlpha(a.look.homeText, 0.8f))
            setPadding(a.dp(4), a.dp(4), 0, a.dp(12))
            if (a.look.homeShadow != 0) setShadowLayer(a.dp(2).toFloat(), 0f, a.dp(1).toFloat(), a.look.homeShadow)
        }
        col.addView(sub)
        col.addView(statsRow, LinearLayout.LayoutParams(-1, -2))
        petLine = line()
        mailLine = line().apply { setTextColor(a.look.accent) }
        col.addView(petLine)
        col.addView(mailLine)
        // The theme's own button (altar, aquarium, snake…).
        Looks.cur?.pill?.let { pill ->
            col.addView(TextView(a).apply {
                text = pill.label; textSize = 15f; typeface = a.look.tag; setTextColor(a.look.onSurface)
                gravity = Gravity.CENTER; minHeight = a.dp(48)
                setPadding(a.dp(18), 0, a.dp(18), 0)
                background = a.look.panel(a.look.surfaceHigh, 24)
                setCompoundDrawablesRelativeWithIntrinsicBounds(pill.icon, 0, 0, 0)
                compoundDrawablePadding = a.dp(10)
                compoundDrawablesRelative[0]?.setTint(a.look.accent)
                setOnClickListener { dev.ethan.notecard.NotesHere.open(a, null, null) }
            }, LinearLayout.LayoutParams(-2, -2).apply { topMargin = a.dp(10) })
        }
        // The cat's stage fills the rest.
        col.addView(cat, LinearLayout.LayoutParams(-1, 0, 1f))
        hint = TextView(a).apply {
            textSize = 14f; typeface = a.look.tag; gravity = Gravity.CENTER
            setTextColor(Look.withAlpha(a.look.homeText, 0.85f))
            if (a.look.homeShadow != 0) setShadowLayer(a.dp(2).toFloat(), 0f, a.dp(1).toFloat(), a.look.homeShadow)
            setPadding(0, a.dp(8), 0, 0)
        }
        col.addView(hint)
        addView(col, LayoutParams(-1, -1))
        contentDescription = "NoteCard page"
        refresh()
    }

    private fun line() = TextView(a).apply {
        textSize = 14f; typeface = a.look.tag; setTextColor(a.look.homeText)
        if (a.look.homeShadow != 0) setShadowLayer(a.dp(2).toFloat(), 0f, a.dp(1).toFloat(), a.look.homeShadow)
        setPadding(a.dp(4), a.dp(8), a.dp(4), 0)
        visibility = GONE
    }

    private fun stat(value: String, label: String): View {
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            background = a.look.panel(a.look.barFill, 18)
            setPadding(a.dp(8), a.dp(10), a.dp(8), a.dp(10))
            contentDescription = "$value $label"
        }
        box.addView(TextView(a).apply { text = value; textSize = 22f; typeface = a.look.head; setTextColor(a.look.onSurface); gravity = Gravity.CENTER })
        box.addView(TextView(a).apply { text = label; textSize = 12f; typeface = a.look.tag; setTextColor(a.look.onSurfaceMuted); gravity = Gravity.CENTER })
        return box
    }

    /** Fetches NoteCard's stats in the background and fills the page. */
    fun refresh() {
        updateHint(false)
        io.execute {
            val s = HomeLink.summary(a)
            val installed = HomeLink.noteCardInstalled(a)
            post { Guard.guard("notecard page", Unit) { fill(s, installed) } }
        }
    }

    private fun fill(s: HomeLink.Summary?, installed: Boolean) {
        statsRow.removeAllViews()
        if (s == null) {
            sub.text = if (installed) "Your cat's here. Your stats will show here once NoteCard is updated." else "Your cat's here."
            petLine.visibility = GONE; mailLine.visibility = GONE
            return
        }
        sub.text = s.cardName?.let { "Last card: $it" } ?: C.NAME
        val gap = a.dp(8)
        listOf(stat("${s.streak}d", "streak"), stat("${s.saves}", "saves"), stat("${s.achievements}/${s.achievementsTotal}", "achievements")).forEachIndexed { i, v ->
            statsRow.addView(v, LinearLayout.LayoutParams(0, -2, 1f).apply { if (i > 0) marginStart = gap })
        }
        val mood = s.catMood()
        val pet = s.pet
        if (pet != null && mood != null) { petLine.text = "${pet.name}: ${mood.second}"; petLine.visibility = VISIBLE } else petLine.visibility = GONE
        if (s.mailFrom != null) { mailLine.text = "A note from ${s.mailFrom} is waiting on your card"; mailLine.visibility = VISIBLE } else mailLine.visibility = GONE
    }

    /** Called when the page shows or hides; [reading] is true while cards can be read here. */
    fun updateHint(reading: Boolean) {
        val nfc = NfcAdapter.getDefaultAdapter(a)
        hint.text = when {
            nfc == null -> "This phone has no NFC."
            !nfc.isEnabled -> "Turn on NFC to open a card here."
            else -> "Hold a card to the phone."
        }
        cat.watch(reading)
        hint.typeface = if (reading) Typeface.create(a.look.tag, Typeface.BOLD) else a.look.tag
    }
}
