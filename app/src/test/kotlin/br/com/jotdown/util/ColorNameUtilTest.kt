package br.com.jotdown.util

import br.com.jotdown.R
import org.junit.Assert.assertEquals
import org.junit.Test

class ColorNameUtilTest {

    @Test
    fun nameRes_namesTheAppPalette() {
        val expected = mapOf(
            0x000000 to R.string.color_black,
            0xFFFFFF to R.string.color_white,
            0x4B5563 to R.string.color_gray,
            0x78350F to R.string.color_brown,
            0xEF4444 to R.string.color_red,
            0xF59E0B to R.string.color_orange,
            0xFEF08A to R.string.color_yellow,
            0x10B981 to R.string.color_green,
            0x0891B2 to R.string.color_cyan,
            0x3B82F6 to R.string.color_blue,
            0x8B5CF6 to R.string.color_purple,
            0xDB2777 to R.string.color_pink,
        )
        expected.forEach { (rgb, name) ->
            assertEquals("%06X".format(rgb), name, ColorNameUtil.nameRes(rgb or 0xFF000000.toInt()))
        }
    }
}
