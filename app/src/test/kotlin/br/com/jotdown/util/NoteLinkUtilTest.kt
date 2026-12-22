package br.com.jotdown.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NoteLinkUtilTest {

    // ── normalizeDoiUrl ──────────────────────────────────────────────────────

    @Test
    fun normalizeDoiUrl_bareDoi_returnsHttpsDoiOrgUrl() {
        assertEquals("https://doi.org/10.1000/xyz", NoteLinkUtil.normalizeDoiUrl("10.1000/xyz"))
        assertEquals("https://doi.org/10.1038/nature12373", NoteLinkUtil.normalizeDoiUrl("10.1038/nature12373"))
    }

    @Test
    fun normalizeDoiUrl_doiPrefix_stripsPrefixAndReturnsUrl() {
        assertEquals("https://doi.org/10.1000/xyz", NoteLinkUtil.normalizeDoiUrl("doi:10.1000/xyz"))
        assertEquals("https://doi.org/10.1000/xyz", NoteLinkUtil.normalizeDoiUrl("DOI: 10.1000/xyz"))
    }

    @Test
    fun normalizeDoiUrl_fullUrl_returnsTrimmedUrl() {
        assertEquals(
            "https://doi.org/10.1038/nature12373",
            NoteLinkUtil.normalizeDoiUrl("  https://doi.org/10.1038/nature12373  ")
        )
        assertEquals(
            "http://dx.doi.org/10.1000/xyz",
            NoteLinkUtil.normalizeDoiUrl("http://dx.doi.org/10.1000/xyz")
        )
    }

    @Test
    fun normalizeDoiUrl_whitespace_trimsBareDoi() {
        assertEquals("https://doi.org/10.1000/xyz", NoteLinkUtil.normalizeDoiUrl("  10.1000/xyz \t\n "))
    }

    @Test
    fun normalizeDoiUrl_blankOrInvalid_returnsNull() {
        assertNull(NoteLinkUtil.normalizeDoiUrl(""))
        assertNull(NoteLinkUtil.normalizeDoiUrl("   "))
        assertNull(NoteLinkUtil.normalizeDoiUrl("not-a-doi"))
        assertNull(NoteLinkUtil.normalizeDoiUrl("10.1234/"))
        assertNull(NoteLinkUtil.normalizeDoiUrl("12345/abc"))
        assertNull(NoteLinkUtil.normalizeDoiUrl("doi: garbage"))
    }

    // ── formatPageReference ──────────────────────────────────────────────────

    @Test
    fun formatPageReference_withoutDoi_formatsBracketedPage() {
        assertEquals("[p. 12]", NoteLinkUtil.formatPageReference(12))
        assertEquals("[p. 12]", NoteLinkUtil.formatPageReference(12, null))
        assertEquals("[p. 12]", NoteLinkUtil.formatPageReference(12, "   "))
    }

    @Test
    fun formatPageReference_withDoi_includesDoiTag() {
        assertEquals(
            "[p. 12 · doi:10.1000/xyz]",
            NoteLinkUtil.formatPageReference(12, "10.1000/xyz")
        )
        assertEquals(
            "[p. 7 · doi:10.1038/nature12373]",
            NoteLinkUtil.formatPageReference(7, "  doi:10.1038/nature12373  ")
        )
    }

    // ── extractPageReferences ────────────────────────────────────────────────

    @Test
    fun extractPageReferences_mixedForms_returnsDistinctInOrder() {
        val text = "Veja p. 12, também [p. 4], p.8, pp. 15, página 20, Page 3 e novamente p. 12."
        assertEquals(listOf(12, 4, 8, 15, 20, 3), NoteLinkUtil.extractPageReferences(text))
    }

    @Test
    fun extractPageReferences_ignoresZeroAndNegative() {
        val text = "Ignorar p. 0, página 0, p. -5, page -12, manter p. 1 e [p. 9]."
        assertEquals(listOf(1, 9), NoteLinkUtil.extractPageReferences(text))
    }

    @Test
    fun extractPageReferences_noMatches_returnsEmptyList() {
        assertEquals(emptyList<Int>(), NoteLinkUtil.extractPageReferences("Texto sem referências."))
        assertEquals(emptyList<Int>(), NoteLinkUtil.extractPageReferences(""))
    }
}
