package br.com.jotdown.data.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MetadataServiceTest {

    @Test
    fun parseCrossRef_unwrapsArraysAndReadsIssue() {
        val json = """
            {"status":"ok","message":{
              "title":["Uma história do livro"],
              "container-title":["Revista Brasileira de História"],
              "author":[{"given":"Ana","family":"Souza"},{"given":"João","family":"Lima"},{"name":"Grupo de Pesquisa X"}],
              "publisher":"ANPUH","volume":"40","issue":"85","page":"11-34",
              "issued":{"date-parts":[[2020,5]]}
            }}
        """.trimIndent()

        val m = MetadataService().parseCrossRef(json)!!

        assertEquals("Uma história do livro", m.title)
        assertEquals("Revista Brasileira de História", m.journal)
        assertEquals("Ana", m.authorFirstName)
        assertEquals("Souza", m.authorLastName)
        assertEquals("Lima, João; Grupo de Pesquisa X", m.coAuthors)
        assertEquals("40", m.volume)
        assertEquals("85", m.issue)
        assertEquals("11-34", m.pages)
        assertEquals("2020", m.year)
    }

    @Test
    fun parseCrossRef_missingFieldsStayBlank() {
        val m = MetadataService().parseCrossRef("""{"message":{}}""")!!
        assertEquals("", m.title)
        assertEquals("", m.journal)
        assertEquals("", m.year)
        assertEquals("", m.issue)
    }

    @Test
    fun parseCrossRef_noMessageReturnsNull() {
        assertNull(MetadataService().parseCrossRef("""{"status":"error"}"""))
    }
}
