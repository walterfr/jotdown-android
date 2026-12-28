package br.com.jotdown.util

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import br.com.jotdown.data.entity.DocumentEntity
import br.com.jotdown.data.repository.DocumentRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import java.util.UUID

data class FilenameMetadata(
    val cleanTitle: String,
    val authorLastName: String,
    val year: String
)

object PdfImportUtil {

    fun resolveDisplayFileName(displayName: String?, fallbackSegment: String?): String {
        val raw = listOfNotNull(displayName, fallbackSegment)
            .map { it.substringAfterLast('/').substringAfterLast('\\').trim() }
            .firstOrNull { it.isNotBlank() }
            ?: return "documento.pdf"
        return if (isTextFile(raw) || raw.endsWith(".pdf", ignoreCase = true)) raw else "$raw.pdf"
    }

    private fun isTextFile(name: String) =
        name.endsWith(".txt", ignoreCase = true) || name.endsWith(".md", ignoreCase = true)

    /**
     * "Autor - Título" e "Autor - Ano - Título" viram metadados. O "_" só separa quando não está no lugar
     * do espaço ("Foucault_Vigiar e Punir", "Silva_2024_Tema"): "artigo_cidade_memoria" é só um título.
     */
    fun parseFilenameMetadata(fileName: String): FilenameMetadata {
        val name = fileName.replace(Regex("\\.(pdf|txt|md)$", RegexOption.IGNORE_CASE), "")
        val underscoreSeparates = ' ' in name || Regex("^[^_]+_\\d{4}_.+").matches(name)
        var cleanTitle = if (underscoreSeparates) name else name.replace('_', ' ').trim()
        var extractedAuthor = ""
        var extractedYear = ""
        val parts = cleanTitle.split(Regex(if (underscoreSeparates) " - |_" else " - ")).map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.size >= 2 && !parts[0].any { it.isDigit() }) {
            extractedAuthor = parts[0]
            if (parts[1].matches(Regex("\\d{4}"))) {
                extractedYear = parts[1]
                if (parts.size > 2) cleanTitle = parts.drop(2).joinToString(" - ")
            } else {
                cleanTitle = parts.drop(1).joinToString(" - ")
            }
        }
        return FilenameMetadata(
            cleanTitle = cleanTitle,
            authorLastName = extractedAuthor,
            year = extractedYear
        )
    }

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(8192)
        file.inputStream().use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun findMatchingExistingDocument(
        incomingFile: File,
        existingDocs: List<DocumentEntity>
    ): DocumentEntity? {
        val incomingSize = incomingFile.length()
        if (incomingSize <= 0L) return null
        var incomingHash: String? = null
        for (doc in existingDocs) {
            if (doc.isTrashed || doc.isLocked || doc.pdfFilePath.isBlank()) continue
            val candidateFile = File(doc.pdfFilePath)
            if (!candidateFile.isFile || candidateFile.length() != incomingSize) continue
            val targetHash = incomingHash ?: sha256Hex(incomingFile).also { incomingHash = it }
            if (sha256Hex(candidateFile) == targetHash) return doc
        }
        return null
    }

    suspend fun importFromUri(
        context: Context,
        repository: DocumentRepository,
        uri: Uri,
        folderId: Long? = null,
        deduplicate: Boolean = false
    ): DocumentEntity? = withContext(Dispatchers.IO) {
        val docId = UUID.randomUUID().toString()
        var pdfFile = File(context.filesDir, "pdfs/$docId.pdf")
        try {
            var displayName: String? = null
            if (uri.scheme == "content") {
                runCatching {
                    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                        if (cursor.moveToFirst()) {
                            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                            if (idx >= 0) displayName = cursor.getString(idx)
                        }
                    }
                }
            }
            val fileName = resolveDisplayFileName(displayName, uri.lastPathSegment)
            val isText = isTextFile(fileName)
            // Mesma pasta e extensão dos textos baixados da nuvem: é a extensão que escolhe o leitor.
            if (isText) pdfFile = File(context.filesDir, "docs/$docId.${fileName.substringAfterLast('.').lowercase()}")
            pdfFile.parentFile?.mkdirs()

            val input = context.contentResolver.openInputStream(uri) ?: return@withContext null
            input.use { src -> pdfFile.outputStream().use { dst -> src.copyTo(dst) } }

            if (!pdfFile.exists() || pdfFile.length() <= 0L) {
                runCatching { pdfFile.delete() }
                return@withContext null
            }

            if (deduplicate) {
                val existing = findMatchingExistingDocument(pdfFile, repository.getAllDocuments().first())
                if (existing != null) {
                    runCatching { pdfFile.delete() }
                    return@withContext existing
                }
            }

            val coverDir = File(context.filesDir, "covers").also { it.mkdirs() }
            val coverFile = File(coverDir, "$docId.jpg")
            if (!isText) PdfCoverUtil.generateCover(pdfFile, coverFile)

            val meta = parseFilenameMetadata(fileName)
            val doc = DocumentEntity(
                id = docId,
                fileName = fileName,
                title = meta.cleanTitle,
                dateAdded = System.currentTimeMillis(),
                folderId = folderId,
                pdfFilePath = pdfFile.absolutePath,
                authorLastName = meta.authorLastName,
                year = meta.year
            )
            repository.saveDocument(doc)
            doc
        } catch (e: Exception) {
            Log.e("PdfImportUtil", "Erro ao importar PDF: ${e.message}", e)
            runCatching { pdfFile.delete() }
            null
        }
    }
}
