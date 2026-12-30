package br.com.jotdown.ui.screens.reader

import org.junit.Assert.assertEquals
import org.junit.Test

class DecodeTextTest {
    private val text = "A memória da cidade é história"

    @Test
    fun decodeText_readsUtf8() = assertEquals(text, decodeText(text.toByteArray()))

    @Test
    fun decodeText_fallsBackToWindows1252() =
        assertEquals("$text – “fim”", decodeText("$text – “fim”".toByteArray(charset("windows-1252"))))
}
