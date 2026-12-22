package br.com.jotdown.util

data class FacetedQuery(
    val freeText: String,
    val status: String? = null,
    val tag: String? = null,
    val author: String? = null,
    val year: String? = null,
    val docType: String? = null
)

object LibrarySearchFilterUtil {

    fun parse(rawQuery: String): FacetedQuery {
        var status: String? = null
        var tag: String? = null
        var author: String? = null
        var year: String? = null
        var docType: String? = null
        val freeTokens = mutableListOf<String>()

        var i = 0
        val n = rawQuery.length
        while (i < n) {
            while (i < n && rawQuery[i].isWhitespace()) i++
            if (i >= n) break

            val start = i
            val colonIdx = rawQuery.indexOf(':', start)
            val firstSpace = (start until n).firstOrNull { rawQuery[it].isWhitespace() } ?: n

            if (colonIdx in (start + 1) until firstSpace) {
                val rawKey = rawQuery.substring(start, colonIdx)
                val key = foldQuery(rawKey)
                val facetKey = when (key) {
                    "status" -> "status"
                    "tag", "label", "rotulo" -> "tag"
                    "author", "autor" -> "author"
                    "year", "ano" -> "year"
                    "type", "tipo" -> "type"
                    else -> null
                }

                if (facetKey != null) {
                    val valueStart = colonIdx + 1
                    val value: String
                    if (valueStart < n && rawQuery[valueStart] == '"') {
                        val closeQuote = rawQuery.indexOf('"', valueStart + 1)
                        if (closeQuote >= 0) {
                            value = rawQuery.substring(valueStart + 1, closeQuote).trim()
                            i = closeQuote + 1
                        } else {
                            value = rawQuery.substring(valueStart + 1).trim()
                            i = n
                        }
                    } else {
                        val valueEnd = (valueStart until n).firstOrNull { rawQuery[it].isWhitespace() } ?: n
                        value = rawQuery.substring(valueStart, valueEnd).trim()
                        i = valueEnd
                    }

                    if (value.isNotEmpty()) {
                        when (facetKey) {
                            "status" -> status = normalizeStatus(value)
                            "tag" -> tag = value
                            "author" -> author = value
                            "year" -> year = value
                            "type" -> docType = value
                        }
                    }
                    continue
                }
            }

            freeTokens.add(rawQuery.substring(start, firstSpace))
            i = firstSpace
        }

        return FacetedQuery(
            freeText = freeTokens.joinToString(" "),
            status = status,
            tag = tag,
            author = author,
            year = year,
            docType = docType
        )
    }

    fun hasFacets(query: FacetedQuery): Boolean =
        query.status != null ||
            query.tag != null ||
            query.author != null ||
            query.year != null ||
            query.docType != null

    fun matches(
        query: FacetedQuery,
        title: String,
        fileName: String,
        authorText: String,
        year: String,
        labels: String,
        readingStatus: String,
        docType: String
    ): Boolean {
        if (query.status != null && !readingStatus.equals(query.status, ignoreCase = true)) return false
        if (query.tag != null && !labels.containsFolded(query.tag)) return false
        if (query.author != null && !authorText.containsFolded(query.author)) return false
        if (query.year != null && !year.containsFolded(query.year)) return false
        if (query.docType != null && !docType.containsFolded(query.docType)) return false

        if (query.freeText.isNotBlank()) {
            val hit = title.containsFolded(query.freeText) ||
                fileName.containsFolded(query.freeText) ||
                authorText.containsFolded(query.freeText) ||
                labels.containsFolded(query.freeText) ||
                year.containsFolded(query.freeText)
            if (!hit) return false
        }
        return true
    }

    private fun normalizeStatus(raw: String): String =
        when (foldQuery(raw).replace(" ", "").replace("_", "")) {
            "toread", "paraler" -> "TO_READ"
            "reading", "lendo" -> "READING"
            "read", "lido" -> "READ"
            else -> raw.trim().uppercase()
        }
}
