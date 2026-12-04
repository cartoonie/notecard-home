package dev.ethan.notecard

import android.app.ActivityOptions
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.view.View

/**
 * How NoteCard Home stays in step with the NoteCard app.
 *
 * The theme is shared: NoteCard (from the version with its home bridge) answers on
 * content://dev.ethan.notecard.bridge/theme, guarded by a signature permission so only apps
 * signed with NoteCard's key can ask. Change the theme in either app and both follow. If NoteCard
 * isn't installed, or is an older version without the bridge, the launcher keeps its own theme
 * setting instead.
 *
 * Only the theme number ever crosses between the apps. Never anything from a card.
 */
object HomeLink {
    const val PKG = "dev.ethan.notecard"
    const val AUTHORITY = "dev.ethan.notecard.bridge"
    val THEME_URI: Uri = Uri.parse("content://$AUTHORITY/theme")
    val SUMMARY_URI: Uri = Uri.parse("content://$AUTHORITY/summary")
    private const val LOCAL = "home_link"

    fun noteCardInstalled(c: Context): Boolean = try { c.packageManager.getApplicationInfo(PKG, 0).enabled } catch (e: Exception) { false }

    /** NoteCard's theme, or null if NoteCard can't be asked (not installed, or no bridge yet). */
    fun sharedTheme(c: Context): Int? = try {
        c.contentResolver.query(THEME_URI, null, null, null, null)?.use { cur ->
            if (cur.moveToFirst()) cur.getInt(cur.getColumnIndexOrThrow("theme")) else null
        }
    } catch (e: Exception) { null }

    /** True if NoteCard took the new theme. */
    private fun setShared(c: Context, i: Int): Boolean = try {
        c.contentResolver.update(THEME_URI, ContentValues().apply { put("theme", i) }, null, null) > 0
    } catch (e: Exception) { false }

    /** True when the theme comes from (and goes to) the NoteCard app. Asks NoteCard, so it can
     *  take a moment. */
    fun linked(c: Context): Boolean = sharedTheme(c) != null

    /** The theme to wear right now, without asking NoteCard (instant: safe on the main thread). */
    fun theme(c: Context): Int =
        c.getSharedPreferences(LOCAL, Context.MODE_PRIVATE).getInt("theme", 0).coerceIn(0, C.THEMES.lastIndex)

    /** Asks NoteCard for its theme and remembers it. Can take a moment (NoteCard may have to
     *  start), so call it off the main thread. True if the theme changed. */
    fun sync(c: Context): Boolean {
        val shared = sharedTheme(c) ?: return false
        val local = c.getSharedPreferences(LOCAL, Context.MODE_PRIVATE)
        if (local.getInt("theme", 0) == shared) return false
        local.edit().putInt("theme", shared).apply()
        return true
    }

    /** Remembers [i] as the launcher's theme without telling NoteCard (it already knows). */
    fun rememberTheme(c: Context, i: Int) {
        c.getSharedPreferences(LOCAL, Context.MODE_PRIVATE).edit().putInt("theme", i.coerceIn(0, C.THEMES.lastIndex)).apply()
    }

    /** Picks a theme in the launcher: NoteCard follows too, if it can. */
    fun setTheme(c: Context, i: Int): Boolean {
        val t = i.coerceIn(0, C.THEMES.lastIndex)
        c.getSharedPreferences(LOCAL, Context.MODE_PRIVATE).edit().putInt("theme", t).apply()
        return setShared(c, t)
    }

    /** Sets NoteCard's colours, fonts and art for theme [i] in this process. */
    fun apply(i: Int) = C.apply(i)

    fun themeNames(): List<String> = C.THEMES.map { it.name }

    /** Whether theme [i] is a light one. */
    fun isLight(i: Int): Boolean {
        val t = C.THEMES[i.coerceIn(0, C.THEMES.lastIndex)]
        val bg = Color.parseColor(t.bg)
        return (Color.red(bg) * 299 + Color.green(bg) * 587 + Color.blue(bg) * 114) / 1000 > 140
    }

    /** What the NoteCard page shows when no card is open: from NoteCard, never anything from a card. */
    class Summary(
        val streak: Int, val saves: Int, val achievements: Int, val achievementsTotal: Int,
        val pet: Pet?, val cardName: String?, val mailFrom: String?, val lastSave: Long, val friends: Int
    ) {
        /** The card cat's face and words right now, if there is one. */
        fun catMood(): Pair<Int, String>? = pet?.let { dev.ethan.notecard.petMood(it, (System.currentTimeMillis() / 3_600_000L).toInt(), java.time.LocalTime.now().hour) }
    }

    /** Asks NoteCard for its stats. Call off the main thread. Null if NoteCard can't be asked. */
    fun summary(c: Context): Summary? = try {
        c.contentResolver.query(SUMMARY_URI, null, null, null, null)?.use { k ->
            if (!k.moveToFirst()) return@use null
            fun int(n: String) = k.getColumnIndex(n).let { if (it < 0 || k.isNull(it)) 0 else k.getInt(it) }
            fun str(n: String) = k.getColumnIndex(n).let { if (it < 0 || k.isNull(it)) null else k.getString(it) }
            fun long(n: String) = k.getColumnIndex(n).let { if (it < 0 || k.isNull(it)) 0L else k.getLong(it) }
            val pet = str("pet_name")?.let { Pet(it, int("pet_born"), int("pet_fed")) }
            Summary(int("streak"), int("saves"), int("achievements"), int("achievements_total"), pet,
                str("card_name"), str("mail_from"), long("last_save"), k.getColumnIndex("friends").let { if (it < 0) -1 else k.getInt(it) })
        }
    } catch (e: Exception) { null }

    /** Hands a card that was tapped on the launcher's NoteCard page to the NoteCard app. */
    fun openCard(c: Context, tag: android.nfc.Tag, message: android.nfc.NdefMessage?): Boolean {
        val i = Intent(android.nfc.NfcAdapter.ACTION_NDEF_DISCOVERED)
            .setClassName(PKG, "$PKG.MainActivity")
            .setType(Vault.MIME)
            .putExtra(android.nfc.NfcAdapter.EXTRA_TAG, tag)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (message != null) i.putExtra(android.nfc.NfcAdapter.EXTRA_NDEF_MESSAGES, arrayOf<android.os.Parcelable>(message))
        return try { c.startActivity(i); true } catch (e: Exception) { false }
    }

    /** Opens the NoteCard app, growing out of [from]. False if it isn't installed. */
    fun openNoteCard(c: Context, from: View? = null): Boolean {
        val i = c.packageManager.getLaunchIntentForPackage(PKG) ?: return false
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val opts = from?.let { ActivityOptions.makeScaleUpAnimation(it, 0, 0, it.width, it.height).toBundle() }
        return try { c.startActivity(i, opts); true } catch (e: Exception) { false }
    }
}
