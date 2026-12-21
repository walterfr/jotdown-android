package br.com.jotdown.util

import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.LayerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.util.Matrix
import java.io.File

enum class SignatureSize(val pagesPerSignature: Int) {
    SINGLE_BOOKLET(0),
    FOLIO(4),
    QUARTO(8),
    OCTAVO(16)
}

data class ImposedSheet(
    val sheetIndex: Int,
    val frontLeftPage: Int?,
    val frontRightPage: Int?,
    val backLeftPage: Int?,
    val backRightPage: Int?,
    val creepOffsetPt: Float
)

data class BookletPlan(
    val totalInputPages: Int,
    val paddedPages: Int,
    val signatureCount: Int,
    val sheets: List<ImposedSheet>
)

object PdfBookletUtil {

    const val A4_LANDSCAPE_WIDTH_PT = 841.89f
    const val A4_LANDSCAPE_HEIGHT_PT = 595.28f

    fun planBooklet(
        totalPages: Int,
        signatureSize: SignatureSize = SignatureSize.SINGLE_BOOKLET,
        creepPerSheetPt: Float = 0f,
        rtl: Boolean = false
    ): BookletPlan {
        if (totalPages <= 0) {
            return BookletPlan(
                totalInputPages = 0,
                paddedPages = 0,
                signatureCount = 0,
                sheets = emptyList()
            )
        }

        val maxSigSize = if (signatureSize == SignatureSize.SINGLE_BOOKLET) {
            totalPages
        } else {
            signatureSize.pagesPerSignature
        }

        val sheets = mutableListOf<ImposedSheet>()
        var signatureCount = 0
        var totalPaddedPages = 0
        var nextStart = 1

        while (nextStart <= totalPages) {
            val actualEnd = minOf(totalPages, nextStart + maxSigSize - 1)
            val actualLen = actualEnd - nextStart + 1
            val sigLen = ((actualLen + 3) / 4) * 4
            val end = nextStart + sigLen - 1
            val sheetsInSig = sigLen / 4

            for (i in 0 until sheetsInSig) {
                val rawFL = (end - 2 * i).takeIf { it <= totalPages }
                val rawFR = (nextStart + 2 * i).takeIf { it <= totalPages }
                val rawBL = (nextStart + 2 * i + 1).takeIf { it <= totalPages }
                val rawBR = (end - 2 * i - 1).takeIf { it <= totalPages }

                val frontLeft = if (rtl) rawFR else rawFL
                val frontRight = if (rtl) rawFL else rawFR
                val backLeft = if (rtl) rawBR else rawBL
                val backRight = if (rtl) rawBL else rawBR

                sheets.add(
                    ImposedSheet(
                        sheetIndex = sheets.size,
                        frontLeftPage = frontLeft,
                        frontRightPage = frontRight,
                        backLeftPage = backLeft,
                        backRightPage = backRight,
                        creepOffsetPt = i * creepPerSheetPt
                    )
                )
            }

            signatureCount++
            totalPaddedPages += sigLen
            nextStart += sigLen
        }

        return BookletPlan(
            totalInputPages = totalPages,
            paddedPages = totalPaddedPages,
            signatureCount = signatureCount,
            sheets = sheets
        )
    }

    fun generateBookletPdf(
        inputFile: File,
        outputFile: File,
        signatureSize: SignatureSize = SignatureSize.SINGLE_BOOKLET,
        creepPerSheetPt: Float = 0f,
        rtl: Boolean = false,
        sheetWidthPt: Float = A4_LANDSCAPE_WIDTH_PT,
        sheetHeightPt: Float = A4_LANDSCAPE_HEIGHT_PT
    ): Result<BookletPlan> = runCatching {
        require(inputFile.exists()) { "Input PDF does not exist: ${inputFile.absolutePath}" }
        require(sheetWidthPt > 0f && sheetHeightPt > 0f) { "Sheet dimensions must be positive" }

        PDDocument.load(inputFile, MemoryUsageSetting.setupTempFileOnly()).use { srcDoc ->
            val plan = planBooklet(
                totalPages = srcDoc.numberOfPages,
                signatureSize = signatureSize,
                creepPerSheetPt = creepPerSheetPt,
                rtl = rtl
            )

            PDDocument().use { outDoc ->
                val layerUtility = LayerUtility(outDoc)
                val sheetBox = PDRectangle(sheetWidthPt, sheetHeightPt)
                val halfWidth = sheetWidthPt / 2f

                for (sheet in plan.sheets) {
                    appendImposedSide(
                        outDoc = outDoc,
                        srcDoc = srcDoc,
                        layerUtility = layerUtility,
                        sheetBox = sheetBox,
                        leftPage = sheet.frontLeftPage,
                        rightPage = sheet.frontRightPage,
                        creepOffsetPt = sheet.creepOffsetPt,
                        halfWidth = halfWidth,
                        sheetHeightPt = sheetHeightPt
                    )
                    appendImposedSide(
                        outDoc = outDoc,
                        srcDoc = srcDoc,
                        layerUtility = layerUtility,
                        sheetBox = sheetBox,
                        leftPage = sheet.backLeftPage,
                        rightPage = sheet.backRightPage,
                        creepOffsetPt = sheet.creepOffsetPt,
                        halfWidth = halfWidth,
                        sheetHeightPt = sheetHeightPt
                    )
                }

                outputFile.parentFile?.mkdirs()
                outDoc.save(outputFile)
            }

            plan
        }
    }

    private fun appendImposedSide(
        outDoc: PDDocument,
        srcDoc: PDDocument,
        layerUtility: LayerUtility,
        sheetBox: PDRectangle,
        leftPage: Int?,
        rightPage: Int?,
        creepOffsetPt: Float,
        halfWidth: Float,
        sheetHeightPt: Float
    ) {
        val outPage = PDPage(sheetBox)
        outDoc.addPage(outPage)

        if (leftPage == null && rightPage == null) return

        PDPageContentStream(outDoc, outPage).use { cs ->
            if (leftPage != null) {
                drawPageInHalf(
                    cs = cs,
                    srcDoc = srcDoc,
                    layerUtility = layerUtility,
                    pageNumber1Based = leftPage,
                    isLeft = true,
                    creepOffsetPt = creepOffsetPt,
                    halfWidth = halfWidth,
                    sheetHeightPt = sheetHeightPt
                )
            }
            if (rightPage != null) {
                drawPageInHalf(
                    cs = cs,
                    srcDoc = srcDoc,
                    layerUtility = layerUtility,
                    pageNumber1Based = rightPage,
                    isLeft = false,
                    creepOffsetPt = creepOffsetPt,
                    halfWidth = halfWidth,
                    sheetHeightPt = sheetHeightPt
                )
            }
        }
    }

    private fun drawPageInHalf(
        cs: PDPageContentStream,
        srcDoc: PDDocument,
        layerUtility: LayerUtility,
        pageNumber1Based: Int,
        isLeft: Boolean,
        creepOffsetPt: Float,
        halfWidth: Float,
        sheetHeightPt: Float
    ) {
        val form = layerUtility.importPageAsForm(srcDoc, pageNumber1Based - 1)
        val bbox = form.bBox
        if (bbox.width <= 0f || bbox.height <= 0f) return

        val scale = minOf(halfWidth / bbox.width, sheetHeightPt / bbox.height)
        val drawnWidth = bbox.width * scale
        val drawnHeight = bbox.height * scale

        val offsetY = (sheetHeightPt - drawnHeight) / 2f
        val baseOffsetX = if (isLeft) {
            (halfWidth - drawnWidth) / 2f + creepOffsetPt
        } else {
            halfWidth + (halfWidth - drawnWidth) / 2f - creepOffsetPt
        }

        val matrix = Matrix.getTranslateInstance(
            baseOffsetX - bbox.lowerLeftX * scale,
            offsetY - bbox.lowerLeftY * scale
        )
        matrix.scale(scale, scale)

        cs.saveGraphicsState()
        cs.transform(matrix)
        cs.drawForm(form)
        cs.restoreGraphicsState()
    }
}
