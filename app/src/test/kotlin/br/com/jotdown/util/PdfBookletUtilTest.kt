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

class PdfBookletUtilTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val eps = 1e-3f

    private fun createBlankPdf(pageCount: Int, width: Float = 595.28f, height: Float = 841.89f): File {
        val file = tempFolder.newFile("booklet_in_${System.nanoTime()}.pdf")
        PDDocument().use { doc ->
            repeat(pageCount) {
                doc.addPage(PDPage(PDRectangle(width, height)))
            }
            doc.save(file)
        }
        return file
    }

    @Test
    fun zeroAndNegativePages_returnEmptyPlan() {
        val zero = PdfBookletUtil.planBooklet(0)
        assertEquals(BookletPlan(0, 0, 0, emptyList()), zero)

        val neg = PdfBookletUtil.planBooklet(-5)
        assertEquals(BookletPlan(0, 0, 0, emptyList()), neg)
    }

    @Test
    fun singleBooklet_4Pages() {
        val plan = PdfBookletUtil.planBooklet(4, SignatureSize.SINGLE_BOOKLET)
        assertEquals(4, plan.totalInputPages)
        assertEquals(4, plan.paddedPages)
        assertEquals(1, plan.signatureCount)
        assertEquals(
            listOf(
                ImposedSheet(0, frontLeftPage = 4, frontRightPage = 1, backLeftPage = 2, backRightPage = 3, creepOffsetPt = 0f)
            ),
            plan.sheets
        )
    }

    @Test
    fun singleBooklet_6PagesPaddedTo8() {
        val plan = PdfBookletUtil.planBooklet(6, SignatureSize.SINGLE_BOOKLET)
        assertEquals(6, plan.totalInputPages)
        assertEquals(8, plan.paddedPages)
        assertEquals(1, plan.signatureCount)
        assertEquals(
            listOf(
                ImposedSheet(0, frontLeftPage = null, frontRightPage = 1, backLeftPage = 2, backRightPage = null, creepOffsetPt = 0f),
                ImposedSheet(1, frontLeftPage = 6, frontRightPage = 3, backLeftPage = 4, backRightPage = 5, creepOffsetPt = 0f)
            ),
            plan.sheets
        )
    }

    @Test
    fun singleBooklet_8Pages() {
        val plan = PdfBookletUtil.planBooklet(8, SignatureSize.SINGLE_BOOKLET)
        assertEquals(8, plan.totalInputPages)
        assertEquals(8, plan.paddedPages)
        assertEquals(1, plan.signatureCount)
        assertEquals(
            listOf(
                ImposedSheet(0, frontLeftPage = 8, frontRightPage = 1, backLeftPage = 2, backRightPage = 7, creepOffsetPt = 0f),
                ImposedSheet(1, frontLeftPage = 6, frontRightPage = 3, backLeftPage = 4, backRightPage = 5, creepOffsetPt = 0f)
            ),
            plan.sheets
        )
    }

    @Test
    fun octavo_16Pages() {
        val plan = PdfBookletUtil.planBooklet(16, SignatureSize.OCTAVO)
        assertEquals(16, plan.totalInputPages)
        assertEquals(16, plan.paddedPages)
        assertEquals(1, plan.signatureCount)
        assertEquals(
            listOf(
                ImposedSheet(0, 16, 1, 2, 15, 0f),
                ImposedSheet(1, 14, 3, 4, 13, 0f),
                ImposedSheet(2, 12, 5, 6, 11, 0f),
                ImposedSheet(3, 10, 7, 8, 9, 0f)
            ),
            plan.sheets
        )
    }

    @Test
    fun quarto_12Pages_twoSignatures8And4() {
        val plan = PdfBookletUtil.planBooklet(12, SignatureSize.QUARTO)
        assertEquals(12, plan.totalInputPages)
        assertEquals(12, plan.paddedPages)
        assertEquals(2, plan.signatureCount)
        assertEquals(
            listOf(
                ImposedSheet(0, 8, 1, 2, 7, 0f),
                ImposedSheet(1, 6, 3, 4, 5, 0f),
                ImposedSheet(2, 12, 9, 10, 11, 0f)
            ),
            plan.sheets
        )
    }

    @Test
    fun rtl_swapsLeftAndRightOnFrontAndBack() {
        val plan = PdfBookletUtil.planBooklet(8, SignatureSize.SINGLE_BOOKLET, rtl = true)
        assertEquals(
            listOf(
                ImposedSheet(0, frontLeftPage = 1, frontRightPage = 8, backLeftPage = 7, backRightPage = 2, creepOffsetPt = 0f),
                ImposedSheet(1, frontLeftPage = 3, frontRightPage = 6, backLeftPage = 5, backRightPage = 4, creepOffsetPt = 0f)
            ),
            plan.sheets
        )
    }

    @Test
    fun creepOffset_progressesPerSheetWithinEachSignature() {
        val plan = PdfBookletUtil.planBooklet(12, SignatureSize.QUARTO, creepPerSheetPt = 1.5f)
        assertEquals(3, plan.sheets.size)
        assertEquals(0f, plan.sheets[0].creepOffsetPt, eps)
        assertEquals(1.5f, plan.sheets[1].creepOffsetPt, eps)
        assertEquals(0f, plan.sheets[2].creepOffsetPt, eps)
    }

    @Test
    fun generateBookletPdf_createsTwoLandscapePagesPerSheet() {
        val input = createBlankPdf(pageCount = 6)
        val output = File(tempFolder.root, "booklet_6_out.pdf")

        val result = PdfBookletUtil.generateBookletPdf(
            inputFile = input,
            outputFile = output,
            signatureSize = SignatureSize.SINGLE_BOOKLET,
            creepPerSheetPt = 2f
        )

        assertTrue(result.isSuccess)
        val plan = result.getOrThrow()
        assertEquals(2, plan.sheets.size)
        assertTrue(output.exists())

        PDDocument.load(output).use { outDoc ->
            assertEquals(4, outDoc.numberOfPages)
            for (i in 0 until outDoc.numberOfPages) {
                val box = outDoc.getPage(i).mediaBox
                assertEquals(PdfBookletUtil.A4_LANDSCAPE_WIDTH_PT, box.width, eps)
                assertEquals(PdfBookletUtil.A4_LANDSCAPE_HEIGHT_PT, box.height, eps)
            }
        }
    }
}
