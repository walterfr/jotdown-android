package br.com.jotdown.util

import android.content.Context
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager

/**
 * Ink strokes and post-its are stored in pixels of the page as laid out in
 * portrait on this device. The display's short side is that portrait width,
 * whatever the current orientation or window size, so the reader and the
 * exporters scale against it instead of the current width.
 *
 * ponytail: still device-dependent — ink restored on a different screen size
 * lands scaled. Upgrade: store coordinates normalized to the page width.
 */
object DrawingSpace {
    fun portraitWidthPx(context: Context): Float {
        val wm = context.getSystemService(WindowManager::class.java)
        val (w, h) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            wm.maximumWindowMetrics.bounds.let { it.width() to it.height() }
        } else {
            DisplayMetrics().also {
                @Suppress("DEPRECATION")
                wm.defaultDisplay.getRealMetrics(it)
            }.let { it.widthPixels to it.heightPixels }
        }
        return minOf(w, h).toFloat().coerceAtLeast(1f)
    }
}
