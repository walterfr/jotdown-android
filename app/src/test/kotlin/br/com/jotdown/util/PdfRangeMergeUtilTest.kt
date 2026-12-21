package br.com.jotdown.util

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PdfRangeMergeUtilTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    /** Creates a test PDF where each page's width encodes its unique marker. */
    private fun createMarkedPdf(widths: List<Float>, name: String = "doc_${System.nanoTime()}.pdf"): File {
        val file = tempFolder.newFile(name)
        PDDocument().use { doc ->
            for (w in widths) {
                doc.addPage(PDPage(PDRectangle(w, 600f)))
            }
            doc.save(file)
        }
        return file
    }

    private fun readPageWidths(file: File): List<Float> =
        PDDocument.load(file).use { doc ->
            (0 until doc.numberOfPages).map { doc.getPage(it).mediaBox.width }
        }

    // --- parsePageRanges ---

    @Test
    fun parsePageRanges_validSingleAndRangesWithWhitespace() {
        val result = PdfRangeMergeUtil.parsePageRanges(" 1 - 3 , 5 , 8-10 ", totalPages = 10)
        assertEquals(listOf(1, 2, 3, 5, 8, 9, 10), result.getOrThrow())
    }

    @Test
    fun parsePageRanges_reversedRangePreservesOrder() {
        val result = PdfRangeMergeUtil.parsePageRanges("5-3, 1", totalPages = 10)
        assertEquals(listOf(5, 4, 3, 1), result.getOrThrow())
    }

    @Test
    fun parsePageRanges_openEdges() {
        assertEquals(listOf(1, 2, 3), PdfRangeMergeUtil.parsePageRanges("-3", totalPages = 10).getOrThrow())
        assertEquals(listOf(8, 9, 10), PdfRangeMergeUtil.parsePageRanges("8-", totalPages = 10).getOrThrow())
        assertEquals(listOf(1, 2, 8, 9, 10), PdfRangeMergeUtil.parsePageRanges("-2, 8-", totalPages = 10).getOrThrow())
    }

    @Test
    fun parsePageRanges_deduplicatesKeepingFirstOccurrence() {
        val result = PdfRangeMergeUtil.parsePageRanges("3, 1-4, 2, 5-3", totalPages = 6)
        assertEquals(listOf(3, 1, 2, 4, 5), result.getOrThrow())
    }

    @Test
    fun parsePageRanges_rejectsEmptyAndBlankAndInvalidTotal() {
        assertTrue(PdfRangeMergeUtil.parsePageRanges("", totalPages = 5).isFailure)
        assertTrue(PdfRangeMergeUtil.parsePageRanges("   ", totalPages = 5).isFailure)
        assertTrue(PdfRangeMergeUtil.parsePageRanges("1", totalPages = 0).isFailure)
        assertTrue(PdfRangeMergeUtil.parsePageRanges("1", totalPages = -2).isFailure)
    }

    @Test
    fun parsePageRanges_rejectsMalformedTokens() {
        for (bad in listOf("1,,2", "1,2,", ",1", "-", "1-2-3", "abc", "1-a", "a-3", "1.5")) {
            assertTrue("Expected failure for '$bad'", PdfRangeMergeUtil.parsePageRanges(bad, totalPages = 10).isFailure)
        }
    }

    @Test
    fun parsePageRanges_rejectsOutOfBounds() {
        assertTrue(PdfRangeMergeUtil.parsePageRanges("0", totalPages = 5).isFailure)
        assertTrue(PdfRangeMergeUtil.parsePageRanges("6", totalPages = 5).isFailure)
        assertTrue(PdfRangeMergeUtil.parsePageRanges("0-2", totalPages = 5).isFailure)
        assertTrue(PdfRangeMergeUtil.parsePageRanges("3-6", totalPages = 5).isFailure)
        assertTrue(PdfRangeMergeUtil.parsePageRanges("6-", totalPages = 5).isFailure)
        assertTrue(PdfRangeMergeUtil.parsePageRanges("-0", totalPages = 5).isFailure)
    }

    // --- extractPageRange ---

    @Test
    fun extractPageRange_roundTripPreservesOrderAndDimensions() {
        val input = createMarkedPdf(listOf(100f, 200f, 300f, 400f, 500f))
        val output = File(tempFolder.root, "sub/extracted.pdf")

        val count = PdfRangeMergeUtil.extractPageRange(input, output, listOf(4, 1, 5)).getOrThrow()

        assertEquals(3, count)
        assertTrue(output.exists())
        assertEquals(listOf(400f, 100f, 500f), readPageWidths(output))
    }

    @Test
    fun extractPageRange_rejectsInvalidInputs() {
        val input = createMarkedPdf(listOf(100f, 200f))
        val output = File(tempFolder.root, "bad_out.pdf")

        assertTrue(PdfRangeMergeUtil.extractPageRange(File(tempFolder.root, "missing.pdf"), output, listOf(1)).isFailure)
        assertTrue(PdfRangeMergeUtil.extractPageRange(input, output, emptyList()).isFailure)
        assertTrue(PdfRangeMergeUtil.extractPageRange(input, output, listOf(0)).isFailure)
        assertTrue(PdfRangeMergeUtil.extractPageRange(input, output, listOf(3)).isFailure)
    }

    // --- mergePdfs ---

    @Test
    fun mergePdfs_combinesMultipleFilesInOrder() {
        val pdf1 = createMarkedPdf(listOf(100f, 200f))
        val pdf2 = createMarkedPdf(listOf(300f))
        val pdf3 = createMarkedPdf(listOf(400f, 500f, 600f))
        val output = File(tempFolder.root, "merged/out.pdf")

        val count = PdfRangeMergeUtil.mergePdfs(listOf(pdf1, pdf2, pdf3), output).getOrThrow()

        assertEquals(6, count)
        assertTrue(output.exists())
        assertEquals(listOf(100f, 200f, 300f, 400f, 500f, 600f), readPageWidths(output))
    }

    @Test
    fun mergePdfs_singleFileWorks() {
        val pdf1 = createMarkedPdf(listOf(150f, 250f))
        val output = File(tempFolder.root, "single_merged.pdf")

        val count = PdfRangeMergeUtil.mergePdfs(listOf(pdf1), output).getOrThrow()

        assertEquals(2, count)
        assertEquals(listOf(150f, 250f), readPageWidths(output))
    }

    @Test
    fun mergePdfs_rejectsEmptyOrMissingFiles() {
        val pdf1 = createMarkedPdf(listOf(100f))
        val missing = File(tempFolder.root, "nope.pdf")
        val output = File(tempFolder.root, "bad_merge.pdf")

        assertTrue(PdfRangeMergeUtil.mergePdfs(emptyList(), output).isFailure)
        assertTrue(PdfRangeMergeUtil.mergePdfs(listOf(pdf1, missing), output).isFailure)
    }
}
