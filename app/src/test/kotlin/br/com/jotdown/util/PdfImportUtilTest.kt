package br.com.jotdown.util

import br.com.jotdown.data.entity.DocumentEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PdfImportUtilTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun resolveDisplayFileName_handlesFallbacksAndSeparators() {
        assertEquals("artigo.pdf", PdfImportUtil.resolveDisplayFileName("artigo.pdf", "fallback.pdf"))
        assertEquals("artigo.PDF", PdfImportUtil.resolveDisplayFileName("artigo.PDF", null))
        assertEquals("sem_extensao.pdf", PdfImportUtil.resolveDisplayFileName("sem_extensao", null))
        assertEquals("arquivo.pdf", PdfImportUtil.resolveDisplayFileName("   ", "pasta/sub/arquivo"))
        assertEquals("doc.pdf", PdfImportUtil.resolveDisplayFileName(null, "C:\\temp\\doc.pdf"))
        assertEquals("aula.md", PdfImportUtil.resolveDisplayFileName("aula.md", null))
        assertEquals("aula.TXT", PdfImportUtil.resolveDisplayFileName("aula.TXT", null))
        assertEquals("documento.pdf", PdfImportUtil.resolveDisplayFileName(null, "   "))
    }

    @Test
    fun parseFilenameMetadata_extractsAuthorYearAndTitle() {
        val full = PdfImportUtil.parseFilenameMetadata("Silva - 2024 - Estudo de Caso.pdf")
        assertEquals("Silva", full.authorLastName)
        assertEquals("2024", full.year)
        assertEquals("Estudo de Caso", full.cleanTitle)

        val underscore = PdfImportUtil.parseFilenameMetadata("Foucault_Vigiar e Punir.pdf")
        assertEquals("Foucault", underscore.authorLastName)
        assertEquals("", underscore.year)
        assertEquals("Vigiar e Punir", underscore.cleanTitle)

        val numericPrefix = PdfImportUtil.parseFilenameMetadata("2024 - Relatorio.pdf")
        assertEquals("", numericPrefix.authorLastName)
        assertEquals("", numericPrefix.year)
        assertEquals("2024 - Relatorio", numericPrefix.cleanTitle)

        val underscoreYear = PdfImportUtil.parseFilenameMetadata("Silva_2024_Memoria.pdf")
        assertEquals("Silva", underscoreYear.authorLastName)
        assertEquals("2024", underscoreYear.year)
        assertEquals("Memoria", underscoreYear.cleanTitle)
    }

    @Test
    fun parseFilenameMetadata_doesNotInventAuthorFromUnderscoresUsedAsSpaces() {
        mapOf(
            "artigo_cidade_memoria.pdf" to "artigo cidade memoria",
            "capitulo_escaneado.PDF" to "capitulo escaneado",
            "notas_aula.md" to "notas aula"
        ).forEach { (file, title) ->
            val meta = PdfImportUtil.parseFilenameMetadata(file)
            assertEquals("", meta.authorLastName)
            assertEquals(title, meta.cleanTitle)
        }
    }

    @Test
    fun findMatchingExistingDocument_matchesIdenticalUnlockedNonTrashedContentOnly() {
        val incoming = tempFolder.newFile("incoming.pdf").apply {
            writeBytes("%PDF-1.4\nhello world".toByteArray())
        }
        val matchingFile = tempFolder.newFile("stored.pdf").apply {
            writeBytes("%PDF-1.4\nhello world".toByteArray())
        }
        val sameSizeDifferentContent = tempFolder.newFile("diff.pdf").apply {
            writeBytes("%PDF-1.4\nHELLO WORLD".toByteArray())
        }

        val trashedDoc = DocumentEntity(
            id = "trashed-id",
            fileName = "incoming.pdf",
            title = "Trashed",
            dateAdded = 1L,
            pdfFilePath = matchingFile.absolutePath,
            isTrashed = true
        )
        val lockedDoc = DocumentEntity(
            id = "locked-id",
            fileName = "incoming.pdf",
            title = "Locked",
            dateAdded = 2L,
            pdfFilePath = matchingFile.absolutePath,
            isLocked = true
        )
        val differentDoc = DocumentEntity(
            id = "diff-id",
            fileName = "incoming.pdf",
            title = "Diff",
            dateAdded = 3L,
            pdfFilePath = sameSizeDifferentContent.absolutePath
        )
        val expectedDoc = DocumentEntity(
            id = "match-id",
            fileName = "incoming.pdf",
            title = "Match",
            dateAdded = 4L,
            pdfFilePath = matchingFile.absolutePath
        )

        assertNull(PdfImportUtil.findMatchingExistingDocument(incoming, listOf(trashedDoc, lockedDoc, differentDoc)))
        assertEquals(
            expectedDoc,
            PdfImportUtil.findMatchingExistingDocument(incoming, listOf(trashedDoc, lockedDoc, differentDoc, expectedDoc))
        )
    }
}
