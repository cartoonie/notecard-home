package dev.ethan.notecard.home

import android.content.Context

/** Density-independent pixels to real pixels. */
fun Context.dp(n: Int): Int = Math.round(n * resources.displayMetrics.density)
fun Context.dpf(n: Float): Float = n * resources.displayMetrics.density
