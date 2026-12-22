package br.com.jotdown.util

import br.com.jotdown.util.NoteCalloutUtil.CalloutType
import br.com.jotdown.util.NoteCalloutUtil.NoteBlock
import org.junit.Assert.assertEquals
import org.junit.Test

class NoteCalloutUtilTest {

    @Test
    fun parseBlocks_blankInput_returnsEmpty() {
        assertEquals(emptyList<NoteBlock>(), NoteCalloutUtil.parseBlocks(""))
        assertEquals(emptyList<NoteBlock>(), NoteCalloutUtil.parseBlocks("   \n\t  "))
    }

    @Test
    fun parseBlocks_plainText_returnsSingleTextBlock() {
        val raw = "  First line\nSecond line  "
        assertEquals(
            listOf(NoteBlock.TextBlock("First line\nSecond line")),
            NoteCalloutUtil.parseBlocks(raw)
        )
    }

    @Test
    fun parseBlocks_singleCalloutWithoutTitle() {
        val raw = "> [!NOTE]\n> Important detail"
        assertEquals(
            listOf(NoteBlock.CalloutBlock(CalloutType.NOTE, null, "Important detail")),
            NoteCalloutUtil.parseBlocks(raw)
        )
    }

    @Test
    fun parseBlocks_singleCalloutWithCustomTitle() {
        val raw = "> [!TIP] Study hack\n> Review before sleep"
        assertEquals(
            listOf(NoteBlock.CalloutBlock(CalloutType.TIP, "Study hack", "Review before sleep")),
            NoteCalloutUtil.parseBlocks(raw)
        )
    }

    @Test
    fun parseBlocks_multiLineCalloutBody() {
        val raw = "> [!WARNING] Check source\n> Line one\n>\n> Line two"
        assertEquals(
            listOf(NoteBlock.CalloutBlock(CalloutType.WARNING, "Check source", "Line one\n\nLine two")),
            NoteCalloutUtil.parseBlocks(raw)
        )
    }

    @Test
    fun parseBlocks_mixedTextCalloutText() {
        val raw = "Intro paragraph\n> [!QUESTION] Why?\n> Because of X.\nClosing note"
        assertEquals(
            listOf(
                NoteBlock.TextBlock("Intro paragraph"),
                NoteBlock.CalloutBlock(CalloutType.QUESTION, "Why?", "Because of X."),
                NoteBlock.TextBlock("Closing note")
            ),
            NoteCalloutUtil.parseBlocks(raw)
        )
    }

    @Test
    fun parseBlocks_caseInsensitiveType() {
        val raw = "> [!quote] Cicero\n> Historia magistra vitae."
        assertEquals(
            listOf(NoteBlock.CalloutBlock(CalloutType.QUOTE, "Cicero", "Historia magistra vitae.")),
            NoteCalloutUtil.parseBlocks(raw)
        )
    }

    @Test
    fun parseBlocks_unknownCalloutType_treatedAsPlainText() {
        val raw = "> [!DANGER] Not supported\n> Still plain text"
        assertEquals(
            listOf(NoteBlock.TextBlock("> [!DANGER] Not supported\n> Still plain text")),
            NoteCalloutUtil.parseBlocks(raw)
        )
    }
}
