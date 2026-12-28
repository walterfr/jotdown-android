package br.com.jotdown.util

import br.com.jotdown.data.entity.AnnotationEntity
import br.com.jotdown.data.entity.DocumentEntity
import br.com.jotdown.data.entity.HighlightEntity
import br.com.jotdown.data.entity.authors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb

/**
 * Exporta as anotações e fichamentos de um documento para Markdown,
 * pronto para importar no Obsidian, Notion, Logseq, etc.
 */
object ExportUtil {

    fun toMarkdown(
        doc: DocumentEntity,
        annotations: List<AnnotationEntity>,
        highlights: List<HighlightEntity>,
        pageOffset: Int = 0,
    ): String = buildString {
        val date = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("pt", "BR")).format(Date())

        // ── Cabeçalho ───────────────────────────────────────────────────────
        appendLine("# ${doc.title.ifBlank { doc.fileName }}")
        appendLine()

        // ── Metadados ────────────────────────────────────────────────────────
        appendLine("## Metadados")
        appendLine()
        val authors = doc.authors
        if (authors.isNotEmpty())
            appendLine("- **${if (authors.size > 1) "Autores" else "Autor"}:** " +
                authors.joinToString("; ") { if (it.first.isNotBlank()) "${it.last}, ${it.first}" else it.last })
        if (doc.year.isNotBlank())
            appendLine("- **Ano:** ${doc.year}")
        if (doc.publisher.isNotBlank())
            appendLine("- **Editora:** ${doc.publisher}")
        if (doc.city.isNotBlank())
            appendLine("- **Cidade:** ${doc.city}")
        if (doc.labels.isNotBlank())
            appendLine("- **Rótulos:** ${doc.labels}")
        appendLine("- **Exportado:** $date via Jotdown")
        appendLine()

        // ── Citação ABNT ─────────────────────────────────────────────────────
        val abnt = AbntUtil.format(doc)
        if (abnt.isNotBlank()) {
            appendLine("## Referência ABNT")
            appendLine()
            appendLine("> $abnt")
            appendLine()
        }

        // ── Citação APA (7ª ed.) ─────────────────────────────────────────────
        val apa = CitationUtil.formatApa(doc)
        if (apa.isNotBlank()) {
            appendLine("## Referência APA (7ª ed.)")
            appendLine()
            appendLine("> $apa")
            appendLine()
        }

        // ── Fichamentos (highlights) ─────────────────────────────────────────
        val validHighlights = highlights.filter { it.text.isNotBlank() }.sortedBy { it.page }
        if (validHighlights.isNotEmpty()) {
            appendLine("## 📌 Fichamentos")
            appendLine()
            var lastPage = -1
            validHighlights.forEach { h ->
                if (h.page != lastPage) {
                    appendLine("### Página ${h.page + pageOffset}")
                    appendLine()
                    lastPage = h.page
                }
                appendLine("> ${h.text.trim()}")
                appendLine()
                // Fichamento da citação, logo abaixo do trecho que o motivou.
                if (h.note.isNotBlank()) {
                    appendLine(h.note.trim())
                    appendLine()
                }
            }
        }

        // ── Anotações (post-its) categorizadas por cor (I8) ────────────────
        val validAnnotations = annotations.filter { it.text.isNotBlank() }
        if (validAnnotations.isNotEmpty()) {
            appendLine("## \uD83D\uDCDD Anotações (Categorizadas)")
            appendLine()
            
            // Define categorias com base nas cores usadas no ReaderScreen
            val categories = mapOf(
                Color.Red.toArgb().toLong() to "Crítico / Revisar",
                Color(0xFFEAB308).toArgb().toLong() to "Dúvidas / Detalhes",
                Color.Blue.toArgb().toLong() to "Referências / Autores",
                Color(0xFF22C55E).toArgb().toLong() to "Citações Importantes"
            )
            
            // Agrupa por cor
            val grouped = validAnnotations.groupBy { it.color.toLongOrNull() ?: androidx.compose.ui.graphics.Color.Black.toArgb().toLong() }
            
            grouped.forEach { (colorArgb, list) ->
                val categoryName = categories[colorArgb] ?: "Geral / Outros"
                appendLine("### $categoryName")
                list.sortedBy { it.page }.forEach { a ->
                    appendLine("- **p. ${a.page + pageOffset}** — ${a.text.trim()}")
                }
                appendLine()
            }
        }
    }

    /** Exporta Markdown estruturado com YAML frontmatter (Obsidian, Zotero, RAG). */
    fun toStructuredMarkdown(
        doc: DocumentEntity,
        annotations: List<AnnotationEntity>,
        highlights: List<HighlightEntity>,
        pageOffset: Int = 0,
    ): String {
        val exportedIso = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val frontmatter = buildYamlFrontmatter(doc, exportedIso)
        val rawBody = toMarkdown(doc, annotations, highlights, pageOffset)
        val doi = doc.doi.trim()
        val body = if (doi.isNotBlank() && !rawBody.contains(doi)) {
            val doiUrl = if (doi.startsWith("http://") || doi.startsWith("https://")) doi else "https://doi.org/$doi"
            val doiLine = "- **DOI:** [$doi]($doiUrl)"
            val idx = rawBody.indexOf(" via Jotdown")
            if (idx >= 0) {
                val lineEnd = rawBody.indexOf('\n', idx)
                if (lineEnd >= 0) {
                    rawBody.substring(0, lineEnd + 1) + "$doiLine\n" + rawBody.substring(lineEnd + 1)
                } else {
                    "$rawBody\n$doiLine\n"
                }
            } else {
                "$rawBody\n$doiLine\n"
            }
        } else {
            rawBody
        }
        return "$frontmatter\n$body"
    }

    internal fun buildYamlFrontmatter(doc: DocumentEntity, exportedIso: String): String = buildString {
        appendLine("---")
        appendLine("title: ${yamlString(doc.title.ifBlank { doc.fileName })}")

        val authors = doc.authors
        if (authors.isNotEmpty()) {
            appendLine("authors:")
            authors.forEach { author ->
                val formatted = if (author.first.isNotBlank()) "${author.last}, ${author.first}" else author.last
                appendLine("  - ${yamlString(formatted)}")
            }
        }

        if (doc.year.isNotBlank()) appendLine("year: ${yamlString(doc.year.trim())}")
        if (doc.publisher.isNotBlank()) appendLine("publisher: ${yamlString(doc.publisher.trim())}")
        if (doc.city.isNotBlank()) appendLine("city: ${yamlString(doc.city.trim())}")
        if (doc.doi.isNotBlank()) appendLine("doi: ${yamlString(doc.doi.trim())}")
        if (doc.isbn.isNotBlank()) appendLine("isbn: ${yamlString(doc.isbn.trim())}")

        val tags = doc.labels.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        if (tags.isNotEmpty()) {
            appendLine("tags:")
            tags.forEach { tag -> appendLine("  - ${yamlString(tag)}") }
        }

        if (doc.readingStatus.isNotBlank()) appendLine("status: ${yamlString(doc.readingStatus.trim())}")
        if (exportedIso.isNotBlank()) appendLine("exported: ${yamlString(exportedIso.trim())}")
        appendLine("source: Jotdown")
        appendLine("---")
    }

    private fun yamlString(value: String): String {
        val escaped = value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\t", "\\t")
        return "\"$escaped\""
    }

    /** O fichamento sem as marcas de Markdown, para PDF e TXT. */
    fun fichamentoToPlainText(markdown: String): String = markdown
        // Os títulos em itálico da APA; fora dessa linha, "*" pode ser do próprio texto.
        .replace(Regex("(?m)^\\*\\*Referência \\(APA.*$")) { it.value.replace("*", "") }
        .replace("**", "")
        .replace(Regex("(?m)^#{1,2}\\s+"), "")
        .replace(Regex("(?m)^(\\[\\d+]) > "), "$1 ")

    /** Formata citação em APA 7ª edição */
    fun toApa(doc: DocumentEntity): String = CitationUtil.formatApa(doc)

    /** Exporta entrada em BibTeX (.bib) */
    fun toBibtex(doc: DocumentEntity): String = CitationUtil.toBibtex(doc)

    /** Nome de arquivo sugerido para o export BibTeX */
    fun suggestedBibFileName(doc: DocumentEntity): String {
        val author = doc.authorLastName.take(20).replace(" ", "_").ifBlank { "Jotdown" }
        val title  = doc.title.take(30).replace(Regex("[^A-Za-z0-9À-ÿ ]"), "").replace(" ", "_")
        val year   = doc.year.ifBlank { "" }
        return "${author}_${title}${if (year.isNotBlank()) "_$year" else ""}.bib"
    }

    /** Nome de arquivo sugerido para o export */
    fun suggestedFileName(doc: DocumentEntity): String {
        val author = doc.authorLastName.take(20).replace(" ", "_").ifBlank { "Jotdown" }
        val title  = doc.title.take(30).replace(Regex("[^A-Za-z0-9À-ÿ ]"), "").replace(" ", "_")
        val year   = doc.year.ifBlank { "" }
        return "${author}_${title}${if (year.isNotBlank()) "_$year" else ""}.md"
    }
}
