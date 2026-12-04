package dev.ethan.notecard

import android.app.Activity
import android.app.ActivityOptions
import android.app.Application
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.nfc.NdefMessage
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Parcelable
import java.lang.ref.WeakReference
import java.util.concurrent.Executors

/**
 * NoteCard's own screens, running inside NoteCard Home: a card held to the phone on the launcher's
 * NoteCard page opens here, with exactly the screens and behaviour of the NoteCard app (unlock,
 * read, search, edit, pin, save, plugins and games).
 *
 * - **One set of data.** Before NoteCard opens, the shared settings (achievements, card names,
 *   stats, the card cat, theme…) are pulled from the NoteCard app through its home bridge; when
 *   it closes, whatever changed goes back. See PrefSync for what's shared and what never is.
 * - **Friends and backups** hand over to the NoteCard app (NoteCardHost).
 * - **Auto-lock.** A set number of minutes after the screen turns off, the card closes and
 *   everything from it is cleared from memory.
 */
object NotesHere {
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "notes-here") }
    private val snapshots = HashMap<String, Map<String, String>>()
    private var open: WeakReference<Activity>? = null
    private var offAt = 0L
    private lateinit var app: Context
    /** Minutes after the screen turns off before an open card locks (0: never). */
    var lockMinutes: () -> Int = { 2 }
    /** The launcher's own crash bookkeeping, kept in the chain after NoteCard adds its crash screen. */
    var onCrash: ((Throwable) -> Unit)? = null
    private var chained = false

    /** Whether a card's screens are open here right now. */
    val isOpen: Boolean get() = open?.get()?.isFinishing == false

    fun init(c: Context) {
        if (::app.isInitialized) return
        app = c.applicationContext
        NoteCardHost.hooks = object : NoteCardHost.Hooks {
            override fun friends(a: Activity) { handOver(a) }
            override fun backup(a: Activity) { handOver(a) }
        }
        (app as Application).registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityCreated(a: Activity, b: Bundle?) { if (a is MainActivity) open = WeakReference(a) }
            override fun onActivityStopped(a: Activity) { if (a is MainActivity) io.execute { push(app) } }
            override fun onActivityDestroyed(a: Activity) { if (a is MainActivity && open?.get() === a) { open = null; io.execute { push(app) } } }
            override fun onActivityStarted(a: Activity) {}
            override fun onActivityResumed(a: Activity) {
                // NoteCard installed its crash screen in onCreate; put the launcher's bookkeeping in front of it.
                if (a is MainActivity && !chained) {
                    chained = true
                    val noteCards = Thread.getDefaultUncaughtExceptionHandler()
                    Thread.setDefaultUncaughtExceptionHandler { t, e ->
                        try { onCrash?.invoke(e) } catch (_: Throwable) { }
                        noteCards?.uncaughtException(t, e)
                    }
                }
            }
            override fun onActivityPaused(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
        })
        app.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val mins = lockMinutes()
                when (i.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        offAt = System.currentTimeMillis()
                        main.removeCallbacks(lock)
                        if (mins > 0 && isOpen) main.postDelayed(lock, mins * 60_000L)
                    }
                    Intent.ACTION_SCREEN_ON -> {
                        main.removeCallbacks(lock)
                        // The phone may have been asleep too deeply for the timer: check the clock.
                        if (mins > 0 && isOpen && offAt != 0L && System.currentTimeMillis() - offAt >= mins * 60_000L) lock.run()
                    }
                }
            }
        }, IntentFilter().apply { addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON) })
    }

    private val lock = Runnable {
        val a = open?.get() ?: return@Runnable
        io.execute { push(app) }
        a.finishAndRemoveTask()
        open = null
    }

    private fun unlocked(): MainActivity? = (open?.get() as? MainActivity)?.takeIf { !it.isFinishing && it.cardState == 3 }

    /** Titles of the notes on the card that's open and unlocked here (never burn-after-reading
     *  notes). Empty when no card is open. Main thread only. */
    fun titles(): List<String> = unlocked()?.notes?.filter { !it.burn }?.map { it.title }?.filter { it.isNotBlank() }?.distinct() ?: emptyList()

    /** Brings the open card to the front at note [title] (made if it isn't there yet). False if no
     *  card is open and unlocked. */
    fun goTo(from: Activity, title: String): Boolean {
        val a = unlocked() ?: return false
        val opts = ActivityOptions.makeCustomAnimation(from, android.R.anim.fade_in, android.R.anim.fade_out).toBundle()
        try { from.startActivity(Intent(from, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), opts) } catch (e: Exception) { return false }
        a.window.decorView.post { try { a.goTo(title) } catch (e: Exception) { } }
        return true
    }

    /** Opens NoteCard here, with [tag] if a card was just held to the phone. */
    fun open(from: Activity, tag: Tag?, message: NdefMessage?) {
        io.execute {
            val linked = pull(from)
            // Not linked to the NoteCard app (not installed, or too old): wear the launcher's theme.
            if (!linked) from.getSharedPreferences("app", Context.MODE_PRIVATE).edit().putInt("theme", HomeLink.theme(from)).commit()
            main.post {
                val i = Intent(from, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                if (tag != null) {
                    i.action = NfcAdapter.ACTION_NDEF_DISCOVERED
                    i.type = Vault.MIME
                    i.putExtra(NfcAdapter.EXTRA_TAG, tag)
                    if (message != null) i.putExtra(NfcAdapter.EXTRA_NDEF_MESSAGES, arrayOf<Parcelable>(message))
                }
                val opts = ActivityOptions.makeCustomAnimation(from, android.R.anim.fade_in, android.R.anim.fade_out).toBundle()
                try { from.startActivity(i, opts) } catch (e: Exception) { }
            }
        }
    }

    /** Hands over to the NoteCard app (friends, backups). */
    private fun handOver(a: Activity) {
        val i = a.packageManager.getLaunchIntentForPackage(HomeLink.PKG)
        if (i == null) { android.widget.Toast.makeText(a, "That needs the NoteCard app.", android.widget.Toast.LENGTH_SHORT).show(); return }
        io.execute { push(a.applicationContext) }
        a.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    // ------------------------------------------------------------------ sharing with the NoteCard app

    private fun prefsUri(file: String) = android.net.Uri.parse("content://${HomeLink.AUTHORITY}/prefs/$file")

    /** Copies NoteCard's shared settings into this app. False if NoteCard can't be asked. */
    @Synchronized
    fun pull(c: Context): Boolean {
        var any = false
        for (file in PrefSync.FILES) {
            val remote = try {
                c.contentResolver.query(prefsUri(file), null, null, null, null)?.use { k ->
                    val m = HashMap<String, String>()
                    while (k.moveToNext()) m[k.getString(0)] = k.getString(1)
                    m
                }
            } catch (e: Exception) { null } ?: continue
            any = true
            val p = c.getSharedPreferences(file, Context.MODE_PRIVATE)
            val e = p.edit()
            for (k in p.all.keys) if (PrefSync.shared(file, k) && k !in remote) e.remove(k)
            PrefSync.apply(file, e, remote)
            e.commit()
            snapshots[file] = remote
        }
        return any
    }

    /** Sends back whatever changed here since the last pull. */
    @Synchronized
    fun push(c: Context) {
        for (file in PrefSync.FILES) {
            val before = snapshots[file] ?: continue
            val now = PrefSync.snapshot(file, c.getSharedPreferences(file, Context.MODE_PRIVATE))
            val d = PrefSync.diff(before, now)
            if (d.isEmpty()) continue
            val ok = try {
                c.contentResolver.update(prefsUri(file), ContentValues().apply { for ((k, v) in d) put(k, v) }, null, null) > 0
            } catch (e: Exception) { false }
            if (ok) snapshots[file] = now
        }
        // A theme picked inside NoteCard here is the launcher's theme too.
        val t = c.getSharedPreferences("app", Context.MODE_PRIVATE).getInt("theme", -1)
        if (t >= 0) HomeLink.rememberTheme(c, t)
    }
}
