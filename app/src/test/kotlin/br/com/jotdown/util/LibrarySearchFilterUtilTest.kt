package br.com.jotdown.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibrarySearchFilterUtilTest {

    @Test
    fun parse_plainFreeText_hasNoFacets() {
        val q = LibrarySearchFilterUtil.parse("crítica da razão pura")
        assertEquals("crítica da razão pura", q.freeText)
        assertNull(q.status)
        assertNull(q.tag)
        assertNull(q.author)
        assertNull(q.year)
        assertNull(q.docType)
        assertFalse(LibrarySearchFilterUtil.hasFacets(q))
    }

    @Test
    fun parse_statusAliasesEnAndPt() {
        assertEquals("TO_READ", LibrarySearchFilterUtil.parse("status:to_read").status)
        assertEquals("TO_READ", LibrarySearchFilterUtil.parse("status:paraler").status)
        assertEquals("TO_READ", LibrarySearchFilterUtil.parse("status:para_ler").status)
        assertEquals("TO_READ", LibrarySearchFilterUtil.parse("status:PARA_LER").status)
        assertEquals("TO_READ", LibrarySearchFilterUtil.parse("status:\"para ler\"").status)

        assertEquals("READING", LibrarySearchFilterUtil.parse("status:reading").status)
        assertEquals("READING", LibrarySearchFilterUtil.parse("status:lendo").status)
        assertEquals("READING", LibrarySearchFilterUtil.parse("status:LENDO").status)

        assertEquals("READ", LibrarySearchFilterUtil.parse("status:read").status)
        assertEquals("READ", LibrarySearchFilterUtil.parse("status:lido").status)
        assertEquals("READ", LibrarySearchFilterUtil.parse("status:Lido").status)
    }

    @Test
    fun parse_facetKeyAliasesEnAndPt() {
        assertEquals("etica", LibrarySearchFilterUtil.parse("tag:etica").tag)
        assertEquals("etica", LibrarySearchFilterUtil.parse("label:etica").tag)
        assertEquals("etica", LibrarySearchFilterUtil.parse("rotulo:etica").tag)
        assertEquals("etica", LibrarySearchFilterUtil.parse("rótulo:etica").tag)

        assertEquals("kant", LibrarySearchFilterUtil.parse("author:kant").author)
        assertEquals("kant", LibrarySearchFilterUtil.parse("autor:kant").author)

        assertEquals("1781", LibrarySearchFilterUtil.parse("year:1781").year)
        assertEquals("1781", LibrarySearchFilterUtil.parse("ano:1781").year)

        assertEquals("artigo", LibrarySearchFilterUtil.parse("type:artigo").docType)
        assertEquals("livro", LibrarySearchFilterUtil.parse("tipo:livro").docType)
    }

    @Test
    fun parse_quotedValuesAndFreeTextCombined() {
        val q = LibrarySearchFilterUtil.parse(
            """status:lendo author:"silva neto" tag:"filosofia antiga" ano:2020 tipo:livro critica"""
        )
        assertEquals("READING", q.status)
        assertEquals("silva neto", q.author)
        assertEquals("filosofia antiga", q.tag)
        assertEquals("2020", q.year)
        assertEquals("livro", q.docType)
        assertEquals("critica", q.freeText)
        assertTrue(LibrarySearchFilterUtil.hasFacets(q))
    }

    @Test
    fun parse_emptyFacetValue_ignoredGracefully() {
        val q = LibrarySearchFilterUtil.parse("""status: author:"" kant""")
        assertNull(q.status)
        assertNull(q.author)
        assertEquals("kant", q.freeText)
        assertFalse(LibrarySearchFilterUtil.hasFacets(q))
    }

    @Test
    fun parse_unclosedQuote_capturesRemainder() {
        val q = LibrarySearchFilterUtil.parse("""tag:"filosofia antiga""")
        assertEquals("filosofia antiga", q.tag)
        assertEquals("", q.freeText)
    }

    @Test
    fun parse_unknownColonToken_keptAsFreeText() {
        val q = LibrarySearchFilterUtil.parse("foo:bar 12:30")
        assertFalse(LibrarySearchFilterUtil.hasFacets(q))
        assertEquals("foo:bar 12:30", q.freeText)
    }

    @Test
    fun matches_combinedFacetsAndAccentFolding() {
        val q = LibrarySearchFilterUtil.parse("status:lendo author:kant tag:filosofia ano:1781 tipo:livro critica")
        assertTrue(
            LibrarySearchFilterUtil.matches(
                query = q,
                title = "Crítica da Razão Pura",
                fileName = "critica.pdf",
                authorText = "Immanuel Kant",
                year = "1781",
                labels = "Filosofia, Epistemologia",
                readingStatus = "READING",
                docType = "livro"
            )
        )
    }

    @Test
    fun matches_negativeCasesForEachFacet() {
        val baseTitle = "Crítica da Razão Pura"
        val baseFile = "critica.pdf"
        val baseAuthor = "Immanuel Kant"
        val baseYear = "1781"
        val baseLabels = "Filosofia, Epistemologia"
        val baseStatus = "READING"
        val baseType = "livro"

        assertFalse(
            LibrarySearchFilterUtil.matches(
                LibrarySearchFilterUtil.parse("status:lido"),
                baseTitle, baseFile, baseAuthor, baseYear, baseLabels, baseStatus, baseType
            )
        )
        assertFalse(
            LibrarySearchFilterUtil.matches(
                LibrarySearchFilterUtil.parse("author:hegel"),
                baseTitle, baseFile, baseAuthor, baseYear, baseLabels, baseStatus, baseType
            )
        )
        assertFalse(
            LibrarySearchFilterUtil.matches(
                LibrarySearchFilterUtil.parse("tag:historia"),
                baseTitle, baseFile, baseAuthor, baseYear, baseLabels, baseStatus, baseType
            )
        )
        assertFalse(
            LibrarySearchFilterUtil.matches(
                LibrarySearchFilterUtil.parse("ano:1999"),
                baseTitle, baseFile, baseAuthor, baseYear, baseLabels, baseStatus, baseType
            )
        )
        assertFalse(
            LibrarySearchFilterUtil.matches(
                LibrarySearchFilterUtil.parse("tipo:artigo"),
                baseTitle, baseFile, baseAuthor, baseYear, baseLabels, baseStatus, baseType
            )
        )
        assertFalse(
            LibrarySearchFilterUtil.matches(
                LibrarySearchFilterUtil.parse("metafisica"),
                baseTitle, baseFile, baseAuthor, baseYear, baseLabels, baseStatus, baseType
            )
        )
    }

    @Test
    fun matches_freeTextHitsFileNameAuthorLabelsAndYear() {
        assertTrue(
            LibrarySearchFilterUtil.matches(
                LibrarySearchFilterUtil.parse("kant"),
                "Sem Título", "doc.pdf", "Immanuel Kant", "", "", "TO_READ", "livro"
            )
        )
        assertTrue(
            LibrarySearchFilterUtil.matches(
                LibrarySearchFilterUtil.parse("rascunho"),
                "Sem Título", "rascunho_final.pdf", "", "", "", "TO_READ", "livro"
            )
        )
        assertTrue(
            LibrarySearchFilterUtil.matches(
                LibrarySearchFilterUtil.parse("etica"),
                "Sem Título", "doc.pdf", "", "", "Ética, Moral", "TO_READ", "livro"
            )
        )
        assertTrue(
            LibrarySearchFilterUtil.matches(
                LibrarySearchFilterUtil.parse("2024"),
                "Sem Título", "doc.pdf", "", "2024", "", "TO_READ", "livro"
            )
        )
    }
}
