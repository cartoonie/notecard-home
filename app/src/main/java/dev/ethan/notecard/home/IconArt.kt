package dev.ethan.notecard.home

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import dev.ethan.notecard.C
import dev.ethan.notecard.home.model.IconPack
import org.xmlpull.v1.XmlPullParser

/** How app icons are drawn. */
sealed class IconStyle {
    /** Each app's own icon. */
    object Normal : IconStyle()
    /** One-colour icons in the NoteCard theme: the app's monochrome layer (Android 13+) tinted in
     *  the theme's accent on a theme-coloured circle, or a mono version made from its icon. */
    object Themed : IconStyle()
    /** From an installed icon pack, falling back to the app's own icon. */
    class Pack(val source: IconPackSource) : IconStyle()
}

object IconArt {
    /** A themed icon: the theme's panel colour as a circle, the icon's shape in the accent colour. */
    fun themed(src: Drawable, px: Int): Drawable {
        val b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        val cv = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = C.SURFACE2
        cv.drawCircle(px / 2f, px / 2f, px / 2f, p)
        val mono = if (Build.VERSION.SDK_INT >= 33 && src is AdaptiveIconDrawable) src.monochrome else null
        if (mono != null) {
            // Adaptive layers are 108 units with the icon in the middle 72: draw the layer 1.5x the circle.
            val m = mono.mutate()
            val over = (px * 0.25f).toInt()
            m.setBounds(-over, -over, px + over, px + over)
            m.colorFilter = PorterDuffColorFilter(C.GEM, PorterDuff.Mode.SRC_IN)
            m.draw(cv)
        } else {
            // No monochrome layer: draw the icon smaller, as a silhouette of its light parts.
            val inner = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
            val ic = Canvas(inner)
            val inset = (px * 0.2f).toInt()
            src.setBounds(inset, inset, px - inset, px - inset)
            src.draw(ic)
            // Luminance into alpha, so the icon's details survive as a one-colour mark.
            val lum = ColorMatrix(floatArrayOf(
                0f, 0f, 0f, 0f, Color.red(C.GEM).toFloat(),
                0f, 0f, 0f, 0f, Color.green(C.GEM).toFloat(),
                0f, 0f, 0f, 0f, Color.blue(C.GEM).toFloat(),
                0.2126f, 0.7152f, 0.0722f, 0f, -40f
            ))
            val mp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply { colorFilter = ColorMatrixColorFilter(lum) }
            // Keep only the icon's own shape (its alpha) on top of that.
            val shape = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
            Canvas(shape).drawBitmap(inner, 0f, 0f, mp)
            val keep = Paint().apply { xfermode = android.graphics.PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
            Canvas(shape).drawBitmap(inner, 0f, 0f, keep)
            cv.drawBitmap(shape, 0f, 0f, null)
        }
        return BitmapDrawable(null, b)
    }

    /** Icon packs installed on the phone: (package, name). */
    fun installedPacks(c: Context): List<Pair<String, String>> {
        val pm = c.packageManager
        val seen = LinkedHashMap<String, String>()
        for (action in IconPack.PACK_ACTIONS) {
            val found = try { pm.queryIntentActivities(Intent(action), PackageManager.GET_META_DATA) } catch (e: Exception) { emptyList() }
            for (r in found) {
                val pkg = r.activityInfo.packageName
                if (pkg !in seen) seen[pkg] = r.loadLabel(pm).toString()
            }
        }
        return seen.entries.map { it.key to it.value }.sortedBy { it.second.lowercase() }
    }
}

/** One icon pack's map of apps to drawables, read once from its appfilter.xml. */
class IconPackSource(c: Context, val pkg: String) {
    private val res: Resources = c.packageManager.getResourcesForApplication(pkg)
    private val map: Map<String, String> = read()

    private fun read(): Map<String, String> {
        // Compiled res/xml/appfilter.xml first, then the plain-text assets/appfilter.xml.
        val id = res.getIdentifier("appfilter", "xml", pkg)
        if (id != 0) {
            val items = ArrayList<Pair<String, String>>()
            try {
                val x = res.getXml(id)
                while (x.eventType != XmlPullParser.END_DOCUMENT) {
                    if (x.eventType == XmlPullParser.START_TAG && x.name == "item") {
                        val comp = x.getAttributeValue(null, "component")
                        val dr = x.getAttributeValue(null, "drawable")
                        if (comp != null && dr != null) items.add(comp to dr)
                    }
                    x.next()
                }
            } catch (e: Exception) { Guard.note("icon pack $pkg", e) }
            if (items.isNotEmpty()) return IconPack.map(items.asSequence())
        }
        return try {
            res.assets.open("appfilter.xml").bufferedReader().use { IconPack.map(IconPack.parseText(it.readText())) }
        } catch (e: Exception) { emptyMap() }
    }

    val size: Int get() = map.size

    fun drawable(appPkg: String, cls: String, density: Int): Drawable? {
        val name = IconPack.lookup(map, appPkg, cls) ?: return null
        val id = res.getIdentifier(name, "drawable", pkg)
        if (id == 0) return null
        return try { res.getDrawableForDensity(id, density, null) } catch (e: Exception) { null }
    }
}
