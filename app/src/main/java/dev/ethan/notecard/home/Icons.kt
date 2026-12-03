package dev.ethan.notecard.home

import android.content.Context
import android.content.pm.LauncherApps
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import java.util.concurrent.Executors

/**
 * Icons, drawn once into bitmaps off the main thread and cached, so scrolling the drawer and
 * swiping between pages never waits on an app's icon. Views ask with a key and a size and get a
 * callback on the main thread when it's ready.
 */
class Icons(private val c: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val pool = Executors.newFixedThreadPool(2) { r -> Thread(r, "home-icons").apply { priority = Thread.NORM_PRIORITY - 1 } }
    private val cache = object : LruCache<String, Bitmap>(((Runtime.getRuntime().maxMemory() / 1024) / 10).toInt()) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount / 1024
    }
    private val waiting = HashMap<String, MutableList<(Bitmap?) -> Unit>>()
    private val density = c.resources.displayMetrics.densityDpi

    fun cached(key: String, px: Int): Bitmap? = cache.get("$key@$px")

    /** Gets the icon for [key] at [px] pixels: from the cache, or [make] on a background thread. */
    fun load(key: String, px: Int, make: () -> Drawable?, done: (Bitmap?) -> Unit) {
        val k = "$key@$px"
        cache.get(k)?.let { done(it); return }
        synchronized(waiting) {
            val q = waiting[k]
            if (q != null) { q.add(done); return }
            waiting[k] = mutableListOf(done)
        }
        pool.execute {
            val bmp = try { make()?.let { render(it, px) } } catch (e: Throwable) {
                if (e is VirtualMachineError) throw e
                Guard.note("icon $key", e); null
            }
            if (bmp != null) cache.put(k, bmp)
            main.post {
                val q = synchronized(waiting) { waiting.remove(k) } ?: return@post
                for (f in q) try { f(bmp) } catch (e: Exception) { Guard.note("icon view", e) }
            }
        }
    }

    fun app(a: AppInfo, px: Int, done: (Bitmap?) -> Unit) =
        load("app:${a.ref.key}", px, { a.info.getBadgedIcon(density) }, done)

    fun shortcut(launcher: LauncherApps, s: ShortcutInfo, px: Int, done: (Bitmap?) -> Unit) =
        load("sc:${s.`package`}/${s.id}/${s.userHandle.hashCode()}", px, { launcher.getShortcutBadgedIconDrawable(s, density) }, done)

    /** Forgets an app's icons (after it updates, its icon may have changed). */
    fun forget(pkg: String) {
        cache.snapshot().keys.filter { it.startsWith("app:$pkg/") || it.startsWith("sc:$pkg/") }.forEach { cache.remove(it) }
    }

    fun forgetAll() = cache.evictAll()

    private fun render(d: Drawable, px: Int): Bitmap {
        val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val cv = Canvas(b)
        d.setBounds(0, 0, px, px)
        d.draw(cv)
        return b
    }
}
