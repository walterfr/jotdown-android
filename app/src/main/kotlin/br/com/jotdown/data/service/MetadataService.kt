package br.com.jotdown.data.service

import br.com.jotdown.data.entity.Author
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class DOIMetadata(
    val title: String = "",
    val authorFirstName: String = "",
    val authorLastName: String = "",
    val coAuthors: String = "",
    val publisher: String = "",
    val year: String = "",
    val journal: String = "",
    val volume: String = "",
    val issue: String = "",
    val pages: String = ""
)

data class ISBNMetadata(
    val title: String = "",
    val subtitle: String = "",
    val authorFirstName: String = "",
    val authorLastName: String = "",
    val coAuthors: String = "",
    val publisher: String = "",
    val year: String = "",
    val pages: String = ""
)

class MetadataService {
    suspend fun searchDOI(doi: String): DOIMetadata? = withContext(Dispatchers.IO) {
        return@withContext try {
            val url = "https://api.crossref.org/works/${URLEncoder.encode(doi, "UTF-8")}"
            parseCrossRef(URL(url).readText())
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /** CrossRef /works response → metadata. `title` and `container-title` are JSON arrays. */
    internal fun parseCrossRef(response: String): DOIMetadata? {
        val message = JSONObject(response).optJSONObject("message") ?: return null
        fun first(key: String) = message.optJSONArray(key)?.optString(0, "")?.trim().orEmpty()

        val authorsJson = message.optJSONArray("author")
        val authors = (0 until (authorsJson?.length() ?: 0)).mapNotNull { i ->
            val a = authorsJson!!.optJSONObject(i) ?: return@mapNotNull null
            // Organizations come as {"name": ...} with no family name.
            Author(a.optString("family", "").ifBlank { a.optString("name", "") }.trim(), a.optString("given", "").trim())
        }.filter { it.last.isNotBlank() }
        val year = message.optJSONObject("issued")?.optJSONArray("date-parts")?.optJSONArray(0)
            ?.optInt(0, 0)?.takeIf { it > 0 }?.toString().orEmpty()

        return DOIMetadata(
            title = first("title"),
            authorFirstName = authors.firstOrNull()?.first.orEmpty(),
            authorLastName = authors.firstOrNull()?.last.orEmpty(),
            coAuthors = coAuthorsOf(authors),
            publisher = message.optString("publisher", ""),
            year = year,
            journal = first("container-title"),
            volume = message.optString("volume", ""),
            issue = message.optString("issue", ""),
            pages = message.optString("page", "")
        )
    }

    suspend fun searchISBN(isbn: String): ISBNMetadata? = withContext(Dispatchers.IO) {
        val cleanIsbn = isbn.filter { it.isDigit() || it == 'X' || it == 'x' }
        if (cleanIsbn.isBlank()) return@withContext null

        return@withContext try {
            val urlString = "https://openlibrary.org/api/books?bibkeys=ISBN:$cleanIsbn&format=json&jscmd=data"
            val url = URL(urlString)
            val conn = (url.openConnection() as HttpURLConnection).apply {
                connectTimeout = 10000
                readTimeout = 10000
                setRequestProperty("User-Agent", "Jotdown/0.3.0 (Android; https://github.com/walterfr/jotdown)")
            }
            val response = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(response)
            val key = if (json.has("ISBN:$cleanIsbn")) "ISBN:$cleanIsbn" else "ISBN:${cleanIsbn.uppercase()}"
            val book = json.optJSONObject(key) ?: return@withContext null

            val title = book.optString("title", "")
            val subtitle = book.optString("subtitle", "")

            val authorsJson = book.optJSONArray("authors")
            // Open Library gives full names; the last word is taken as the surname.
            val authors = (0 until (authorsJson?.length() ?: 0)).mapNotNull { i ->
                val parts = authorsJson!!.optJSONObject(i)?.optString("name", "")?.trim()
                    ?.split("\\s+".toRegex())?.filter { it.isNotEmpty() }.orEmpty()
                if (parts.isEmpty()) null else Author(parts.last(), parts.dropLast(1).joinToString(" "))
            }

            val publishers = book.optJSONArray("publishers")
            val publisher = if (publishers != null && publishers.length() > 0) {
                publishers.getJSONObject(0).optString("name", "")
            } else ""

            val publishDate = book.optString("publish_date", "")
            val year = Regex("\\b(19|20)\\d{2}\\b").find(publishDate)?.value ?: publishDate

            val numPages = book.optInt("number_of_pages", 0)
            val pages = if (numPages > 0) numPages.toString() else book.optString("pagination", "")

            ISBNMetadata(
                title = title,
                subtitle = subtitle,
                authorFirstName = authors.firstOrNull()?.first.orEmpty(),
                authorLastName = authors.firstOrNull()?.last.orEmpty(),
                coAuthors = coAuthorsOf(authors),
                publisher = publisher,
                year = year,
                pages = pages
            )
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    /** Authors after the first, in DocumentEntity.coAuthors format ("Last, First; Last, First"). */
    private fun coAuthorsOf(authors: List<Author>) =
        authors.drop(1).joinToString("; ") { if (it.first.isNotBlank()) "${it.last}, ${it.first}" else it.last }
}
