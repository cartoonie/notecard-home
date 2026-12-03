package dev.ethan.notecard.home

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build

/**
 * The launcher's colours. For now (milestone 1) this follows the phone, like the Pixel Launcher:
 * light or dark with the system, Material You colours from your wallpaper on Android 12+, and
 * dark or light text on the home screen depending on what reads best over the wallpaper.
 * Milestone 3 swaps in NoteCard's themes here.
 */
class Look(private val c: Context) {
    val dark = (c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
    private val dyn = Build.VERSION.SDK_INT >= 31

    private fun sys(id: Int, fallback: String): Int =
        if (dyn) try { c.getColor(id) } catch (e: Exception) { Color.parseColor(fallback) } else Color.parseColor(fallback)

    val surface: Int = if (dark) sys(android.R.color.system_neutral1_900, "#1b1b1f") else sys(android.R.color.system_neutral1_50, "#fbf8fd")
    val surfaceHigh: Int = if (dark) sys(android.R.color.system_neutral2_800, "#2f2f36") else sys(android.R.color.system_neutral2_100, "#e8e6ef")
    val onSurface: Int = if (dark) sys(android.R.color.system_neutral1_50, "#f1eff4") else sys(android.R.color.system_neutral1_900, "#1b1b1f")
    val onSurfaceMuted: Int = if (dark) sys(android.R.color.system_neutral2_300, "#c7c5d0") else sys(android.R.color.system_neutral2_600, "#5d5c66")
    val accent: Int = if (dark) sys(android.R.color.system_accent1_200, "#b8c3ff") else sys(android.R.color.system_accent1_600, "#4355b9")
    val folderFill: Int = if (dark) withAlpha(sys(android.R.color.system_neutral2_700, "#46464f"), 0.92f) else withAlpha(sys(android.R.color.system_neutral2_50, "#f4f2fa"), 0.92f)
    val scrim: Int = Color.argb(if (dark) 120 else 70, 0, 0, 0)

    /** Text straight on the wallpaper: dark if the wallpaper is light enough, else white with a shadow. */
    val darkTextOnWallpaper: Boolean = try {
        val wc: WallpaperColors? = WallpaperManager.getInstance(c).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)
        wc != null && (wc.colorHints and WallpaperColors.HINT_SUPPORTS_DARK_TEXT) != 0
    } catch (e: Exception) { false }
    val homeText: Int = if (darkTextOnWallpaper) Color.parseColor("#1f1f1f") else Color.WHITE
    val homeShadow: Int = if (darkTextOnWallpaper) Color.TRANSPARENT else Color.argb(140, 0, 0, 0)

    /** The search bar and dock pill on the wallpaper. */
    val barFill: Int = if (dark) withAlpha(surfaceHigh, 0.94f) else withAlpha(Color.WHITE, 0.94f)

    companion object {
        fun withAlpha(c: Int, a: Float) = Color.argb((a * 255).toInt().coerceIn(0, 255), Color.red(c), Color.green(c), Color.blue(c))

        fun round(color: Int, radiusPx: Float, stroke: Int = 0, strokePx: Int = 0) = GradientDrawable().apply {
            setColor(color); cornerRadius = radiusPx
            if (strokePx > 0) setStroke(strokePx, stroke)
        }
    }
}
