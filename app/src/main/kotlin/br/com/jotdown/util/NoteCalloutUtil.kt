package br.com.jotdown.util

object NoteCalloutUtil {
    enum class CalloutType { NOTE, QUOTE, TIP, QUESTION, WARNING }

    sealed class NoteBlock {
        data class TextBlock(val text: String) : NoteBlock()
        data class CalloutBlock(
            val type: CalloutType,
            val title: String?,
            val body: String
        ) : NoteBlock()
    }

    private val CALLOUT_HEADER = Regex("^>\\s*\\[!([A-Za-z]+)](?:\\s+(.*))?$")

    fun parseBlocks(raw: String): List<NoteBlock> {
        if (raw.isBlank()) return emptyList()

        val blocks = mutableListOf<NoteBlock>()
        val textLines = mutableListOf<String>()
        val lines = raw.lineSequence().toList()

        fun flushText() {
            if (textLines.isEmpty()) return
            val joined = textLines.joinToString("\n").trim()
            if (joined.isNotEmpty()) blocks.add(NoteBlock.TextBlock(joined))
            textLines.clear()
        }

        var i = 0
        while (i < lines.size) {
            val trimmed = lines[i].trimStart()
            val match = CALLOUT_HEADER.matchEntire(trimmed)
            val type = match?.let { m ->
                CalloutType.entries.firstOrNull { it.name.equals(m.groupValues[1], ignoreCase = true) }
            }
            if (match != null && type != null) {
                flushText()
                val title = match.groupValues[2].trim().ifEmpty { null }
                val bodyLines = mutableListOf<String>()
                i++
                while (i < lines.size && lines[i].trimStart().startsWith(">")) {
                    bodyLines.add(lines[i].trimStart().removePrefix(">").removePrefix(" "))
                    i++
                }
                blocks.add(NoteBlock.CalloutBlock(type, title, bodyLines.joinToString("\n").trim()))
            } else {
                textLines.add(lines[i])
                i++
            }
        }
        flushText()
        return blocks
    }
}
