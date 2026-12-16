package br.com.jotdown.util

import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Pure-Kotlin reader theme, reading-mode constants, margin tint resolution,
 * and pixel-budgeted Hi-DPI zoom scale calculation.
 */
data class ReadingThemeSpec(
    val id: String,
    val isDark: Boolean,
    val backdropArgb: Long,
    val colorMatrixValues: FloatArray?
) {
    fun resolveMarginRgb(pagePaddingColor: String): Triple<Int, Int, Int> {
        return when {
            id == THEME_DARK -> Triple(30, 30, 34)
            id == THEME_SEPIA && pagePaddingColor.equals(PagePaddingSpec.COLOR_WHITE, ignoreCase = true) ->
                Triple(244, 236, 216)
            id == THEME_GREEN && pagePaddingColor.equals(PagePaddingSpec.COLOR_WHITE, ignoreCase = true) ->
                Triple(227, 242, 227)
            else -> PagePaddingSpec.parseHexRgb(pagePaddingColor)
        }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ReadingThemeSpec) return false
        if (id != other.id) return false
        if (isDark != other.isDark) return false
        if (backdropArgb != other.backdropArgb) return false
        if (colorMatrixValues == null && other.colorMatrixValues == null) return true
        if (colorMatrixValues == null || other.colorMatrixValues == null) return false
        return colorMatrixValues.contentEquals(other.colorMatrixValues)
    }

    override fun hashCode(): Int {
        var result = id.hashCode()
        result = 31 * result + isDark.hashCode()
        result = 31 * result + backdropArgb.hashCode()
        result = 31 * result + (colorMatrixValues?.contentHashCode() ?: 0)
        return result
    }

    companion object {
        const val THEME_LIGHT = "LIGHT"
        const val THEME_SEPIA = "SEPIA"
        const val THEME_GREEN = "GREEN"
        const val THEME_DARK = "DARK"

        const val MODE_VERTICAL = "VERTICAL"
        const val MODE_HORIZONTAL = "HORIZONTAL"

        val LIGHT = ReadingThemeSpec(
            id = THEME_LIGHT,
            isDark = false,
            backdropArgb = 0xFFE5E5F7L,
            colorMatrixValues = null
        )

        val SEPIA = ReadingThemeSpec(
            id = THEME_SEPIA,
            isDark = false,
            backdropArgb = 0xFFE6DAC3L,
            colorMatrixValues = floatArrayOf(
                0.96f, 0f, 0f, 0f, 0f,
                0f, 0.92f, 0f, 0f, 0f,
                0f, 0f, 0.83f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        )

        val GREEN = ReadingThemeSpec(
            id = THEME_GREEN,
            isDark = false,
            backdropArgb = 0xFFD6E8D6L,
            colorMatrixValues = floatArrayOf(
                0.89f, 0f, 0f, 0f, 0f,
                0f, 0.95f, 0f, 0f, 0f,
                0f, 0f, 0.89f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f
            )
        )

        val DARK = ReadingThemeSpec(
            id = THEME_DARK,
            isDark = true,
            backdropArgb = 0xFF121216L,
            colorMatrixValues = floatArrayOf(
                -1f, 0f, 0f, 0f, 255f,
                0f, -1f, 0f, 0f, 255f,
                0f, 0f, -1f, 0f, 255f,
                0f, 0f, 0f, 1f, 0f
            )
        )

        fun fromId(id: String): ReadingThemeSpec = when (id.uppercase()) {
            THEME_SEPIA -> SEPIA
            THEME_GREEN -> GREEN
            THEME_DARK -> DARK
            else -> LIGHT
        }

        private const val MIN_INK_CONTRAST = 4.5

        /** WCAG contrast of an opaque ink against the dark theme margin, the lightest surface it is drawn on. */
        internal fun contrastOnDarkPage(argb: Int): Double {
            fun luminance(r: Int, g: Int, b: Int): Double {
                fun channel(v: Int): Double {
                    val c = v / 255.0
                    return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
                }
                return 0.2126 * channel(r) + 0.7152 * channel(g) + 0.0722 * channel(b)
            }
            val (pr, pg, pb) = DARK.resolveMarginRgb(PagePaddingSpec.COLOR_WHITE)
            val ink = luminance(argb shr 16 and 0xFF, argb shr 8 and 0xFF, argb and 0xFF)
            return (ink + 0.05) / (luminance(pr, pg, pb) + 0.05)
        }

        /**
         * Ink color to show on a dark page. Colors that would disappear get their lightness mirrored (black turns
         * white, hue kept) and are then lightened until legible. Display only: the saved stroke keeps its real color.
         */
        fun inkOnDarkPage(argb: Int): Int {
            if (contrastOnDarkPage(argb) >= MIN_INK_CONTRAST) return argb
            var rgb = listOf(argb shr 16 and 0xFF, argb shr 8 and 0xFF, argb and 0xFF)
            fun packed() = (argb and 0xFF000000.toInt()) or (rgb[0] shl 16) or (rgb[1] shl 8) or rgb[2]
            val mirror = 255 - rgb.max() - rgb.min()
            if (mirror > 0) rgb = rgb.map { it + mirror }
            while (contrastOnDarkPage(packed()) < MIN_INK_CONTRAST) rgb = rgb.map { it + (255 - it + 9) / 10 }
            return packed()
        }

        fun computeTargetRenderScale(
            settledZoom: Float,
            isNearCurrentPage: Boolean,
            baseW: Int,
            baseH: Int,
            maxPixels: Int = 6_000_000
        ): Float {
            if (!isNearCurrentPage || settledZoom <= 1.35f || baseW <= 0 || baseH <= 0 || maxPixels <= 0) {
                return 1f
            }
            val desired = settledZoom.coerceIn(1f, 2.5f)
            val budgetScale = sqrt(maxPixels.toDouble() / (baseW.toDouble() * baseH.toDouble())).toFloat()
            return minOf(desired, budgetScale).coerceAtLeast(1f)
        }
    }
}
