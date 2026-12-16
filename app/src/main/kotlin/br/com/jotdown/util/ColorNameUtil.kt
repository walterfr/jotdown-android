package br.com.jotdown.util

import br.com.jotdown.R

/** Spoken name of a color, for screen readers. */
object ColorNameUtil {
    fun nameRes(argb: Int): Int {
        val r = (argb shr 16 and 0xFF) / 255f
        val g = (argb shr 8 and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val max = maxOf(r, g, b)
        val chroma = max - minOf(r, g, b)
        val lightness = max - chroma / 2f
        if (chroma < 0.12f) return when {
            lightness < 0.12f -> R.string.color_black
            lightness > 0.93f -> R.string.color_white
            else -> R.string.color_gray
        }
        val hue = 60f * when (max) {
            r -> ((g - b) / chroma).mod(6f)
            g -> (b - r) / chroma + 2f
            else -> (r - g) / chroma + 4f
        }
        return when {
            hue < 15f || hue >= 345f -> R.string.color_red
            hue < 45f -> if (lightness < 0.3f) R.string.color_brown else R.string.color_orange
            hue < 70f -> R.string.color_yellow
            hue < 170f -> R.string.color_green
            hue < 195f -> R.string.color_cyan
            hue < 250f -> R.string.color_blue
            hue < 290f -> R.string.color_purple
            else -> R.string.color_pink
        }
    }
}
