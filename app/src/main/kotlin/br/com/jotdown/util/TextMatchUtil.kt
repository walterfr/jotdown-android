package br.com.jotdown.util

import java.text.Normalizer

private const val SOFT_HYPHEN = '\u00AD'
private fun isHyphen(c: Char) = c == '-' || c == '\u2010' || c == SOFT_HYPHEN

/**
 * [raw] as searches compare it: no case, accents or hyphens, one space between words, and a word broken at the end of
 * a line in one piece. [positions] gives, for each character of [text], where it came from in [raw].
 */
class FoldedText(raw: String) {
    val text: String
    val positions: List<Int>

    init {
        val sb = StringBuilder(raw.length)
        val from = ArrayList<Int>(raw.length)
        fun add(c: Char, at: Int) {
            if (c.isWhitespace() && (sb.isEmpty() || sb.last() == ' ')) return
            sb.append(if (c.isWhitespace()) ' ' else c.lowercaseChar())
            from.add(at)
        }
        var i = 0
        while (i < raw.length) {
            val c = raw[i]
            if (isHyphen(c)) {
                val next = (i + 1 until raw.length).firstOrNull { !raw[it].isWhitespace() } ?: raw.length
                val breaksWord = i > 0 && raw[i - 1].isLetterOrDigit() && raw.substring(i, next).any { it == '\n' || it == '\r' }
                i = if (breaksWord) next else i + 1
                continue
            }
            if (c.code < 0x80) {
                add(c, i)
            } else {
                Normalizer.normalize(c.toString(), Normalizer.Form.NFKD)
                    .filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
                    .forEach { add(it, i) }
            }
            i++
        }
        text = sb.toString()
        positions = from
    }

    /** Where [query] (already folded) appears, as ranges of the original text. */
    fun find(query: String): Sequence<IntRange> =
        if (query.isEmpty()) {
            emptySequence()
        } else {
            generateSequence(text.indexOf(query)) { text.indexOf(query, it + query.length) }
                .takeWhile { it >= 0 }
                .map { positions[it]..positions[it + query.length - 1] }
        }
}

fun foldQuery(query: String): String = FoldedText(query).text.trim()

/** Like `contains(query, ignoreCase = true)`, but "memoria" also finds "Memória". */
fun String.containsFolded(query: String): Boolean = FoldedText(this).text.contains(foldQuery(query))

/** Lines as one text; a word broken by a hyphen at the end of a line is put back together. */
fun joinLines(lines: List<String>): String {
    val sb = StringBuilder()
    for (line in lines.map { it.trim() }.filter { it.isNotEmpty() }) {
        if (sb.length < 2 || !isHyphen(sb.last()) || !sb[sb.length - 2].isLetterOrDigit()) {
            if (sb.isNotEmpty()) sb.append(' ')
        } else {
            val before = sb.dropLast(1).takeLastWhile { it.isLetterOrDigit() }.toString()
            val after = line.takeWhile { it.isLetterOrDigit() }
            when {
                // "pré- e pós-guerra"
                after == "e" || after == "ou" -> sb.append(' ')
                sb.last() == SOFT_HYPHEN || !hyphenBelongs(before, after) -> sb.setLength(sb.length - 1)
            }
        }
        sb.append(line)
    }
    return sb.toString()
}

private val HYPHENATED_PREFIXES = setOf("pós", "pré", "pró", "recém", "além", "aquém")

/**
 * Whether the hyphen between [before] and [after] is part of the word ("disse-lhe") and not a line break ("histo-riador").
 *
 * ponytail: spelling rules for Portuguese, no dictionary. A compound broken exactly at its hyphen ("guarda-chuva") loses
 * it, and a few nouns in -se keep one ("hipóte-se"). Look words up in a word list if that ever bothers readers.
 */
private fun hyphenBelongs(before: String, after: String): Boolean {
    val last = before.last()
    val first = after.firstOrNull() ?: return true
    if (!last.isLetter() || !first.isLetter()) return true // 1939-1945, covid-19
    if (first.isUpperCase()) return !last.isUpperCase() // Rio-São Paulo, but HISTO-RIADOR
    if (before.lowercase() in HYPHENATED_PREFIXES) return true
    return when (after) {
        "o", "a", "lhe", "lhes", "feira", "feiras" -> true
        "lo", "la", "los", "las" -> last in "áâéêíóôú"
        "se" -> last in "áâéêíóôúumr" || (before.length > 3 && last in "aeo") // tornou-se, trata-se; not clas-se, ba-se
        else -> false
    }
}
