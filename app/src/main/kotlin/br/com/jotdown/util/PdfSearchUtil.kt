package br.com.jotdown.util

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class PdfSearchResult(
    val page: Int, // 1-based index for UI
    val snippet: String
)

object PdfSearchUtil {

    /** Null when no page has any text (a scanned PDF), so the reader can say why nothing was found. */
    suspend fun search(
        pdfFile: File,
        query: String,
        maxResults: Int = 60
    ): List<PdfSearchResult>? = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        val folded = foldQuery(trimmed)
        if (trimmed.length < 3 || folded.isEmpty() || !pdfFile.exists()) return@withContext emptyList()

        val results = mutableListOf<PdfSearchResult>()
        var hasText = false
        var pdDoc: PDDocument? = null
        try {
            pdDoc = PDDocument.load(pdfFile)
            val stripper = PDFTextStripper()
            val numPages = pdDoc.numberOfPages

            for (p in 1..numPages) {
                if (results.size >= maxResults) break
                stripper.startPage = p
                stripper.endPage = p
                val pageText = try {
                    stripper.getText(pdDoc)
                } catch (e: Exception) {
                    ""
                }
                if (pageText.isNotBlank()) {
                    hasText = true
                    for (hit in FoldedText(pageText).find(folded)) {
                        if (results.size >= maxResults) break

                        val snippetStart = (hit.first - 35).coerceAtLeast(0)
                        val snippetEnd = (hit.last + 1 + 35).coerceAtMost(pageText.length)
                        val rawSnippet = joinLines(pageText.substring(snippetStart, snippetEnd).lines()).replace('\t', ' ')
                        val snippet = "${if (snippetStart > 0) "…" else ""}$rawSnippet${if (snippetEnd < pageText.length) "…" else ""}"

                        results.add(PdfSearchResult(page = p, snippet = snippet))
                    }
                }
            }
            if (!hasText) return@withContext null
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            try {
                pdDoc?.close()
            } catch (e: Exception) {
                // Ignore
            }
        }
        return@withContext results
    }
}
