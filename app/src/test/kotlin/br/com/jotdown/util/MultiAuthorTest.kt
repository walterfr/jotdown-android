package br.com.jotdown.util

import br.com.jotdown.data.entity.Author
import br.com.jotdown.data.entity.DocumentEntity
import br.com.jotdown.data.entity.authors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiAuthorTest {

    private val doc = DocumentEntity(
        id = "d", fileName = "f.pdf", title = "Título", dateAdded = 0L, pdfFilePath = "/f.pdf",
        docType = "Livro / Monografia", authorLastName = "Souza", authorFirstName = "Ana Maria",
        coAuthors = " Lima, João ;; Costa ", publisher = "Editora", city = "Fortaleza", year = "2020"
    )

    @Test
    fun authors_parsesFirstPlusCoAuthors() {
        assertEquals(
            listOf(Author("Souza", "Ana Maria"), Author("Lima", "João"), Author("Costa", "")),
            doc.authors
        )
        assertEquals(emptyList<Author>(), doc.copy(authorLastName = "", coAuthors = "").authors)
    }

    @Test
    fun abnt_listsAllAuthorsWithSemicolons() {
        assertTrue(AbntUtil.format(doc).startsWith("SOUZA, Ana Maria; LIMA, João; COSTA. **Título**."))
    }

    @Test
    fun apa_usesCommasAndAmpersand() {
        assertTrue(CitationUtil.formatApa(doc).startsWith("Souza, A. M., Lima, J., & Costa (2020)."))
        assertTrue(CitationUtil.formatApa(doc.copy(coAuthors = "Lima, João")).startsWith("Souza, A. M., & Lima, J. (2020)."))
        assertTrue(CitationUtil.formatApa(doc.copy(coAuthors = "")).startsWith("Souza, A. M. (2020)."))
    }

    @Test
    fun bibtex_joinsWithAnd() {
        assertTrue(CitationUtil.toBibtex(doc).contains("author = {Souza, Ana Maria and Lima, João and Costa}"))
    }
}
