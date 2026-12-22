package br.com.jotdown.util

/**
 * Pure Kotlin helpers for bidirectional note/reference ↔ DOI & page linking.
 */
object NoteLinkUtil {

    private val BARE_DOI_REGEX = Regex("""^10\.\d{4,9}/\S+$""")
    private val DOI_PREFIX_REGEX = Regex("""^doi:\s*""", RegexOption.IGNORE_CASE)
    private val PAGE_REF_REGEX = Regex("""\b(?:pp?\.|p[áa]gina|page)\s*(\d+)\b""", RegexOption.IGNORE_CASE)

    /**
     * Normalizes a raw DOI or URL into an openable HTTP(S) URL.
     * - Returns the trimmed URL if it already starts with `https://` or `http://`.
     * - Returns `"https://doi.org/<doi>"` for valid bare DOIs (with optional `doi:` prefix).
     * - Returns `null` if blank or invalid.
     */
    fun normalizeDoiUrl(rawDoi: String): String? {
        val trimmed = rawDoi.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("http://", ignoreCase = true)
        ) {
            return trimmed
        }
        val bare = DOI_PREFIX_REGEX.replace(trimmed, "").trim()
        return if (BARE_DOI_REGEX.matches(bare)) "https://doi.org/$bare" else null
    }

    /**
     * Formats a 1-based page reference, optionally including a DOI tag.
     * Examples: `"[p. 12]"`, `"[p. 12 · doi:10.1000/xyz]"`.
     */
    fun formatPageReference(page: Int, doi: String? = null): String {
        val cleanDoi = doi
            ?.trim()
            ?.let { DOI_PREFIX_REGEX.replace(it, "").trim() }
            ?.takeIf { it.isNotEmpty() }
        return if (cleanDoi != null) "[p. $page · doi:$cleanDoi]" else "[p. $page]"
    }

    /**
     * Extracts distinct 1-based page numbers mentioned as `p. 12`, `p.12`, `pp. 12`,
     * `página 12`, `page 12`, or `[p. 12]` in order of appearance.
     */
    fun extractPageReferences(text: String): List<Int> =
        PAGE_REF_REGEX.findAll(text)
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .filter { it > 0 }
            .distinct()
            .toList()
}
