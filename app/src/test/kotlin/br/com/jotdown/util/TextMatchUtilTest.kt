package br.com.jotdown.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextMatchUtilTest {

    @Test
    fun joinLines_putsBrokenWordsBackTogether() {
        assertEquals("o historiador escreve", joinLines(listOf("o histo-", "riador escreve")))
        assertEquals("uma classe social", joinLines(listOf("uma clas-", "se social")))
        assertEquals("a base", joinLines(listOf("a ba-", "se")))
        assertEquals("a escola", joinLines(listOf("a esco-", "la")))
        assertEquals("HISTORIADOR", joinLines(listOf("HISTO-", "RIADOR")))
        assertEquals("memória", joinLines(listOf("memó\u00AD", "ria")))
    }

    @Test
    fun joinLines_keepsHyphensThatBelongToTheWord() {
        assertEquals("ele disse-lhe tudo", joinLines(listOf("ele disse-", "lhe tudo")))
        assertEquals("tornou-se", joinLines(listOf("tornou-", "se")))
        assertEquals("trata-se de", joinLines(listOf("trata-", "se de")))
        assertEquals("fazê-la", joinLines(listOf("fazê-", "la")))
        assertEquals("pós-guerra", joinLines(listOf("pós-", "guerra")))
        assertEquals("pré- e pós-guerra", joinLines(listOf("pré-", "e pós-guerra")))
        assertEquals("1939-1945", joinLines(listOf("1939-", "1945")))
        assertEquals("Rio-São Paulo", joinLines(listOf("Rio-", "São Paulo")))
    }

    @Test
    fun joinLines_separatesOtherLinesWithOneSpace() {
        assertEquals("uma linha outra - linha", joinLines(listOf("uma linha ", "", " outra -", "linha")))
    }

    @Test
    fun containsFolded_ignoresAccentsCaseAndHyphens() {
        assertTrue("História e Memória".containsFolded("memoria"))
        assertTrue("historia".containsFolded("HISTÓRIA"))
        assertTrue("o guarda-\nchuva".containsFolded("guarda-chuva"))
        assertTrue("de\ufb01nição".containsFolded("definicao"))
        assertTrue("memo\u0301ria".containsFolded("memória"))
        assertFalse("História".containsFolded("geografia"))
    }

    @Test
    fun find_returnsPositionsInTheOriginalText() {
        val raw = "A  histó-\r\nria e\na memória"
        val hits = FoldedText(raw).find(foldQuery("historia e a memoria")).map { raw.substring(it) }.toList()
        assertEquals(listOf("histó-\r\nria e\na memória"), hits)
        assertEquals(0, FoldedText(raw).find(foldQuery(" - ")).count())
    }
}
