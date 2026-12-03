package dev.ethan.notecard.home

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.view.View
import dev.ethan.notecard.C
import dev.ethan.notecard.HEAD
import dev.ethan.notecard.HomeLink
import dev.ethan.notecard.TAG_FONT
import dev.ethan.notecard.backdropKey
import dev.ethan.notecard.logoForStyle
import dev.ethan.notecard.logoTint
import dev.ethan.notecard.makeBackdrop
import dev.ethan.notecard.rootDrawable
import dev.ethan.notecard.shape

/**
 * The launcher wears NoteCard's theme: the same colours, fonts, logo, panels and drifting scene,
 * straight from NoteCard's own code. The theme is NoteCard's (see HomeLink), so changing it in
 * either app changes both.
 */
class Look(private val c: Context) {
    val theme: Int = HomeLink.theme(c).also { HomeLink.apply(it) }
    val themeName: String = C.NAME
    val dark = !C.light

    val surface: Int = C.BG
    val surfaceHigh: Int = C.SURFACE
    val onSurface: Int = C.TEXT
    val onSurfaceMuted: Int = C.SUBTEXT
    val accent: Int = C.GEM
    /** The cat's eye colour. */
    val eye: Int = C.AMBER
    val folderFill: Int = withAlpha(C.SURFACE, 0.92f)
    val scrim: Int = withAlpha(C.CRUST, 0.55f)
    val head: Typeface = HEAD
    val tag: Typeface = TAG_FONT

    /** The theme's logo, and its tint (null: draw it in its own colours). */
    val logo: Int = logoForStyle(C.style)
    val logoTint: Int? = C.THEMES.getOrNull(theme)?.let { logoTint(it) }

    /** The key of the theme's drifting scene, or null if it has none. */
    private val sceneKey: String? = try { backdropKey(c) } catch (e: Exception) { null }

    /** Whether the theme's scene drifts over the wallpaper on the home screen (on by default,
     *  switchable per theme in Home settings). */
    val sceneOnHome: Boolean = sceneKey != null && Home.store.sceneOnHome(theme)
    val hasScene: Boolean get() = sceneKey != null

    /** Text straight on the home screen: the theme's text over its scene, otherwise dark or
     *  white, whichever reads best over the wallpaper. */
    val darkTextOnWallpaper: Boolean = if (sceneOnHome) C.light else try {
        val wc: WallpaperColors? = WallpaperManager.getInstance(c).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
        wc != null && (wc.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT) != 0
    } catch (e: Exception) { false }
    val homeText: Int = when {
        sceneOnHome -> C.TEXT
        darkTextOnWallpaper -> Color.parseColor("#1f1f1f")
        else -> Color.WHITE
    }
    val homeShadow: Int = when {
        sceneOnHome -> withAlpha(C.CRUST, 0.7f)
        darkTextOnWallpaper -> Color.TRANSPARENT
        else -> Color.argb(140, 0, 0, 0)
    }

    /** The search bar and the cards on the home screen. */
    val barFill: Int = withAlpha(C.SURFACE, 0.94f)

    /** A panel in the theme's own style (glass in Aero, stone in Old School, and so on). */
    fun panel(color: Int, radiusDp: Int): Drawable = try { c.shape(color, radiusDp) } catch (e: Exception) { round(color, radiusDp * c.resources.displayMetrics.density) }

    /** The theme's drifting scene, or null. */
    fun scene(): View? = sceneKey?.let { k -> try { makeBackdrop(c, k) } catch (e: Exception) { Guard.note("scene", e); null } }

    /** The theme's background picture (Aero's sky, Riced's wallpaper…), or null for a plain colour. */
    fun ground(): Drawable? = try { rootDrawable(c) } catch (e: Exception) { null }

    companion object {
        fun withAlpha(c: Int, a: Float) = Color.argb((a * 255).toInt().coerceIn(0, 255), Color.red(c), Color.green(c), Color.blue(c))

        fun round(color: Int, radiusPx: Float, stroke: Int = 0, strokePx: Int = 0) = GradientDrawable().apply {
            setColor(color); cornerRadius = radiusPx
            if (strokePx > 0) setStroke(strokePx, stroke)
        }
    }
}
