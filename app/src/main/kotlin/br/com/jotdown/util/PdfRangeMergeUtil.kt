package br.com.jotdown.util

import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.File

/**
 * Pure JVM-testable PDF page-range parsing, extraction, and merging utilities.
 */
object PdfRangeMergeUtil {

    /**
     * Parses a 1-based page range specification (e.g. `"1-3, 5, 8-10"`) against [totalPages].
     *
     * Supports:
     * - Single pages: `"5"`
     * - Inclusive ranges: `"1-3"`
     * - Reversed ranges: `"5-3"` -> `[5, 4, 3]`
     * - Open edges: `"-3"` -> `[1, 2, 3]`, `"8-"` -> `[8..totalPages]`
     *
     * Preserves user order and deduplicates keeping the first occurrence.
     * Rejects blank input, empty tokens, malformed ranges, non-numeric tokens,
     * and out-of-bounds pages (`< 1` or `> totalPages`).
     */
    fun parsePageRanges(spec: String, totalPages: Int): Result<List<Int>> = runCatching {
        require(totalPages >= 1) { "Total de páginas inválido: $totalPages" }
        val trimmed = spec.trim()
        require(trimmed.isNotEmpty()) { "Especificação de páginas vazia" }

        val pages = LinkedHashSet<Int>()
        for (rawToken in trimmed.split(',')) {
            val token = rawToken.trim()
            require(token.isNotEmpty()) { "Token vazio na especificação: '$spec'" }

            if (token.contains('-')) {
                val parts = token.split('-')
                require(parts.size == 2) { "Intervalo inválido: '$token'" }

                val startRaw = parts[0].trim()
                val endRaw = parts[1].trim()
                require(startRaw.isNotEmpty() || endRaw.isNotEmpty()) { "Intervalo inválido: '$token'" }

                val start = if (startRaw.isEmpty()) 1 else parsePageNumber(startRaw, totalPages, token)
                val end = if (endRaw.isEmpty()) totalPages else parsePageNumber(endRaw, totalPages, token)

                if (start <= end) {
                    for (p in start..end) pages.add(p)
                } else {
                    for (p in start downTo end) pages.add(p)
                }
            } else {
                pages.add(parsePageNumber(token, totalPages, token))
            }
        }

        require(pages.isNotEmpty()) { "Nenhuma página selecionada" }
        pages.toList()
    }

    /**
     * Extracts the given 1-based [pagesOneBased] from [inputFile] into [outputFile].
     *
     * Uses [MemoryUsageSetting.setupTempFileOnly] for both source and output documents.
     * Returns the number of pages written to [outputFile].
     */
    fun extractPageRange(
        inputFile: File,
        outputFile: File,
        pagesOneBased: List<Int>
    ): Result<Int> = runCatching {
        require(inputFile.exists() && inputFile.isFile) { "Arquivo de entrada não encontrado: ${inputFile.path}" }
        require(pagesOneBased.isNotEmpty()) { "Lista de páginas vazia" }

        outputFile.parentFile?.mkdirs()

        PDDocument.load(inputFile, MemoryUsageSetting.setupTempFileOnly()).use { src ->
            val total = src.numberOfPages
            require(total >= 1) { "PDF de entrada não possui páginas" }
            for (pageNum in pagesOneBased) {
                require(pageNum in 1..total) { "Página fora do intervalo (1..$total): $pageNum" }
            }

            PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { out ->
                for (pageNum in pagesOneBased) {
                    out.importPage(src.getPage(pageNum - 1))
                }
                out.save(outputFile)
                out.numberOfPages
            }
        }
    }

    /**
     * Merges [inputFiles] in order into [outputFile].
     *
     * Validates that [inputFiles] is non-empty and all files exist.
     * Uses [PDDocument.importPage] with [MemoryUsageSetting.setupTempFileOnly]
     * to avoid unnecessary AcroForm fixup overhead and stay JVM-testable.
     * Returns the total page count of the merged PDF.
     */
    fun mergePdfs(
        inputFiles: List<File>,
        outputFile: File
    ): Result<Int> = runCatching {
        require(inputFiles.isNotEmpty()) { "Lista de arquivos para mesclar vazia" }
        for (file in inputFiles) {
            require(file.exists() && file.isFile) { "Arquivo não encontrado: ${file.path}" }
        }

        outputFile.parentFile?.mkdirs()

        val sources = mutableListOf<PDDocument>()
        try {
            PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { out ->
                for (file in inputFiles) {
                    val src = PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly())
                    sources.add(src)
                    for (i in 0 until src.numberOfPages) {
                        out.importPage(src.getPage(i))
                    }
                }
                out.save(outputFile)
                out.numberOfPages
            }
        } finally {
            sources.forEach { runCatching { it.close() } }
        }
    }

    private fun parsePageNumber(raw: String, totalPages: Int, token: String): Int {
        val value = raw.toIntOrNull()
            ?: throw IllegalArgumentException("Número de página inválido em '$token': '$raw'")
        require(value in 1..totalPages) { "Página fora do intervalo (1..$totalPages): $value" }
        return value
    }
}
