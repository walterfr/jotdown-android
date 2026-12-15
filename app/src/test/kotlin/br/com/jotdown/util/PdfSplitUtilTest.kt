package br.com.jotdown.util

import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.math.abs

class PdfSplitUtilTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val eps = 1e-3f

    private fun assertBoxClose(actual: PdfBoxRect, expected: PdfBoxRect, label: String) {
        assertEquals("$label.x", expected.x, actual.x, eps)
        assertEquals("$label.y", expected.y, actual.y, eps)
        assertEquals("$label.width", expected.width, actual.width, eps)
        assertEquals("$label.height", expected.height, actual.height, eps)
    }

    private fun assertBoxClose(actual: PDRectangle, expected: PdfBoxRect, label: String) {
        assertBoxClose(
            PdfBoxRect(actual.lowerLeftX, actual.lowerLeftY, actual.width, actual.height),
            expected,
            label
        )
    }

    private fun createTestPdf(specs: List<Pair<PdfBoxRect, Int>>): File {
        val file = tempFolder.newFile("in_${System.nanoTime()}.pdf")
        PDDocument().use { doc ->
            for ((rect, rotate) in specs) {
                val pdRect = PDRectangle(rect.x, rect.y, rect.width, rect.height)
                val page = PDPage(pdRect)
                page.mediaBox = pdRect
                page.cropBox = pdRect
                if (rotate != 0) page.rotation = rotate
                doc.addPage(page)
            }
            doc.save(file)
        }
        return file
    }

    @Test
    fun rotationsAndDirections_allCombinationsAndPreRotatedPages() {
        val box = PdfBoxRect(10f, 20f, 800f, 600f)

        val expectedByDir = mapOf(
            SplitDirection.VERTICAL to mapOf(
                0 to (PdfBoxRect(10f, 20f, 400f, 600f) to PdfBoxRect(410f, 20f, 400f, 600f)),
                90 to (PdfBoxRect(10f, 20f, 800f, 300f) to PdfBoxRect(10f, 320f, 800f, 300f)),
                180 to (PdfBoxRect(410f, 20f, 400f, 600f) to PdfBoxRect(10f, 20f, 400f, 600f)),
                270 to (PdfBoxRect(10f, 320f, 800f, 300f) to PdfBoxRect(10f, 20f, 800f, 300f))
            ),
            SplitDirection.HORIZONTAL to mapOf(
                0 to (PdfBoxRect(10f, 320f, 800f, 300f) to PdfBoxRect(10f, 20f, 800f, 300f)),
                90 to (PdfBoxRect(10f, 20f, 400f, 600f) to PdfBoxRect(410f, 20f, 400f, 600f)),
                180 to (PdfBoxRect(10f, 20f, 800f, 300f) to PdfBoxRect(10f, 320f, 800f, 300f)),
                270 to (PdfBoxRect(410f, 20f, 400f, 600f) to PdfBoxRect(10f, 20f, 400f, 600f))
            )
        )

        for (dir in SplitDirection.entries) {
            for ((initialRot, userRot) in listOf(0 to 0, 90 to 0, 90 to 90, 180 to 90, 270 to 0)) {
                val totalRot = PdfSplitUtil.normalizeAngle(initialRot + userRot)
                val inputFile = createTestPdf(listOf(box to initialRot))
                val outputFile = File(tempFolder.root, "out_${dir}_${initialRot}_${userRot}.pdf")

                val stats = PdfSplitUtil.splitPdfFile(
                    inputFile = inputFile,
                    outputFile = outputFile,
                    options = SplitOptions(
                        splitDirection = dir,
                        rotationAngle = userRot,
                        skipFirstPage = false
                    )
                )

                assertEquals(SplitStats(inputPages = 1, outputPages = 2, skippedPages = 0), stats)
                PDDocument.load(outputFile).use { outDoc ->
                    assertEquals(2, outDoc.numberOfPages)
                    val (exp1, exp2) = expectedByDir.getValue(dir).getValue(totalRot)
                    val p1 = outDoc.getPage(0)
                    val p2 = outDoc.getPage(1)

                    assertBoxClose(p1.cropBox, exp1, "$dir rot=$totalRot p1 crop")
                    assertBoxClose(p1.mediaBox, exp1, "$dir rot=$totalRot p1 media")
                    assertBoxClose(p2.cropBox, exp2, "$dir rot=$totalRot p2 crop")
                    assertBoxClose(p2.mediaBox, exp2, "$dir rot=$totalRot p2 media")
                    assertEquals(totalRot, PdfSplitUtil.normalizeAngle(p1.rotation))
                    assertEquals(totalRot, PdfSplitUtil.normalizeAngle(p2.rotation))
                }
            }
        }
    }

    @Test
    fun customSplitRatio_asymmetricAndClamped() {
        val box = PdfBoxRect(0f, 0f, 1000f, 500f)

        for (dir in SplitDirection.entries) {
            for (totalRot in listOf(0, 90, 180, 270)) {
                val (c1, c2) = PdfSplitUtil.computeSplitCrops(box, totalRot, dir, 0.45f, false)
                val splitAlongX = (dir == SplitDirection.VERTICAL && (totalRot == 0 || totalRot == 180)) ||
                    (dir == SplitDirection.HORIZONTAL && (totalRot == 90 || totalRot == 270))

                if (splitAlongX) {
                    assertEquals(450f, c1.width, eps)
                    assertEquals(550f, c2.width, eps)
                    assertEquals(500f, c1.height, eps)
                    assertEquals(500f, c2.height, eps)
                    val (left, right) = if (c1.x < c2.x) c1 to c2 else c2 to c1
                    assertEquals(left.x + left.width, right.x, eps)
                    assertEquals(box.x + box.width, right.x + right.width, eps)
                } else {
                    assertEquals(225f, c1.height, eps)
                    assertEquals(275f, c2.height, eps)
                    assertEquals(1000f, c1.width, eps)
                    assertEquals(1000f, c2.width, eps)
                    val (bottom, top) = if (c1.y < c2.y) c1 to c2 else c2 to c1
                    assertEquals(bottom.y + bottom.height, top.y, eps)
                    assertEquals(box.y + box.height, top.y + top.height, eps)
                }
            }
        }

        val (clampedLow1, _) = PdfSplitUtil.computeSplitCrops(box, 0, SplitDirection.VERTICAL, 0.2f, false)
        assertEquals(400f, clampedLow1.width, eps)
        val (clampedHigh1, _) = PdfSplitUtil.computeSplitCrops(box, 0, SplitDirection.VERTICAL, 0.9f, false)
        assertEquals(600f, clampedHigh1.width, eps)
    }

    @Test
    fun rtlOrder_swapsVerticalOnly() {
        val inputFile = createTestPdf(listOf(PdfBoxRect(0f, 0f, 800f, 600f) to 0))

        val vertOut = File(tempFolder.root, "rtl_vert.pdf")
        PdfSplitUtil.splitPdfFile(
            inputFile,
            vertOut,
            SplitOptions(
                splitDirection = SplitDirection.VERTICAL,
                splitRatio = 0.45f,
                rtlOrder = true,
                skipFirstPage = false
            )
        )
        PDDocument.load(vertOut).use { outDoc ->
            assertBoxClose(outDoc.getPage(0).cropBox, PdfBoxRect(360f, 0f, 440f, 600f), "rtl vert p1")
            assertBoxClose(outDoc.getPage(1).cropBox, PdfBoxRect(0f, 0f, 360f, 600f), "rtl vert p2")
        }

        val horizOut = File(tempFolder.root, "rtl_horiz.pdf")
        PdfSplitUtil.splitPdfFile(
            inputFile,
            horizOut,
            SplitOptions(
                splitDirection = SplitDirection.HORIZONTAL,
                splitRatio = 0.45f,
                rtlOrder = true,
                skipFirstPage = false
            )
        )
        PDDocument.load(horizOut).use { outDoc ->
            assertBoxClose(outDoc.getPage(0).cropBox, PdfBoxRect(0f, 330f, 800f, 270f), "rtl horiz p1")
            assertBoxClose(outDoc.getPage(1).cropBox, PdfBoxRect(0f, 0f, 800f, 330f), "rtl horiz p2")
        }
    }

    @Test
    fun skipFirstAndLast_threePageAndSinglePagePdf() {
        val threePageIn = createTestPdf(
            listOf(
                PdfBoxRect(0f, 0f, 800f, 600f) to 0,
                PdfBoxRect(0f, 0f, 800f, 600f) to 0,
                PdfBoxRect(0f, 0f, 800f, 600f) to 0
            )
        )
        val threePageOut = File(tempFolder.root, "three_out.pdf")
        val stats3 = PdfSplitUtil.splitPdfFile(
            threePageIn,
            threePageOut,
            SplitOptions(
                splitDirection = SplitDirection.VERTICAL,
                skipFirstPage = true,
                skipLastPage = true
            )
        )
        assertEquals(SplitStats(inputPages = 3, outputPages = 4, skippedPages = 2), stats3)
        PDDocument.load(threePageOut).use { doc3 ->
            assertEquals(4, doc3.numberOfPages)
            assertBoxClose(doc3.getPage(0).cropBox, PdfBoxRect(0f, 0f, 800f, 600f), "first")
            assertBoxClose(doc3.getPage(1).cropBox, PdfBoxRect(0f, 0f, 400f, 600f), "mid1")
            assertBoxClose(doc3.getPage(2).cropBox, PdfBoxRect(400f, 0f, 400f, 600f), "mid2")
            assertBoxClose(doc3.getPage(3).cropBox, PdfBoxRect(0f, 0f, 800f, 600f), "last")
        }

        val onePageIn = createTestPdf(listOf(PdfBoxRect(0f, 0f, 800f, 600f) to 0))
        val onePageOut = File(tempFolder.root, "one_out.pdf")
        val stats1 = PdfSplitUtil.splitPdfFile(
            onePageIn,
            onePageOut,
            SplitOptions(
                splitDirection = SplitDirection.VERTICAL,
                skipFirstPage = true,
                skipLastPage = true
            )
        )
        assertEquals(SplitStats(inputPages = 1, outputPages = 1, skippedPages = 1), stats1)
        PDDocument.load(onePageOut).use { doc1 ->
            assertEquals(1, doc1.numberOfPages)
        }
    }

    @Test
    fun autoSkipSingle_mixedLandscapeAndPortraitWithProgress() {
        assertTrue(PdfSplitUtil.isSinglePage(PdfBoxRect(0f, 0f, 400f, 600f), 0, SplitDirection.VERTICAL))
        assertFalse(PdfSplitUtil.isSinglePage(PdfBoxRect(0f, 0f, 800f, 500f), 0, SplitDirection.VERTICAL))
        assertFalse(PdfSplitUtil.isSinglePage(PdfBoxRect(0f, 0f, 400f, 600f), 90, SplitDirection.VERTICAL))

        val mixedIn = createTestPdf(
            listOf(
                PdfBoxRect(0f, 0f, 800f, 500f) to 0,
                PdfBoxRect(0f, 0f, 400f, 600f) to 0
            )
        )
        val mixedOut = File(tempFolder.root, "mixed_out.pdf")
        val progressEvents = mutableListOf<Float>()
        val stats = PdfSplitUtil.splitPdfFile(
            mixedIn,
            mixedOut,
            SplitOptions(
                splitDirection = SplitDirection.VERTICAL,
                skipFirstPage = false,
                autoSkipSingle = true
            ),
            onProgress = { frac, _, _ -> progressEvents.add(frac) }
        )

        assertEquals(SplitStats(inputPages = 2, outputPages = 3, skippedPages = 1), stats)
        PDDocument.load(mixedOut).use { outDoc ->
            assertEquals(3, outDoc.numberOfPages)
            assertBoxClose(outDoc.getPage(0).cropBox, PdfBoxRect(0f, 0f, 400f, 500f), "mixed p1")
            assertBoxClose(outDoc.getPage(1).cropBox, PdfBoxRect(400f, 0f, 400f, 500f), "mixed p2")
            assertBoxClose(outDoc.getPage(2).cropBox, PdfBoxRect(0f, 0f, 400f, 600f), "mixed p3")
        }
        assertTrue(progressEvents.any { abs(it - 0.10f) < 1e-3f })
        assertTrue(progressEvents.any { abs(it - 0.35f) < 1e-3f })
        assertTrue(progressEvents.any { abs(it - 0.95f) < 1e-3f })
    }

    @Test
    fun inheritedPageTreeAttributes_arePinnedOnOutputPages() {
        val inFile = tempFolder.newFile("inherited.pdf")
        PDDocument().use { doc ->
            repeat(2) { doc.addPage(PDPage()) }
            val pagesRoot = doc.documentCatalog.cosObject.getCOSDictionary(COSName.PAGES)
            val res = PDResources().apply { cosObject.setItem(COSName.getPDFName("Marker"), COSName.getPDFName("X")) }
            pagesRoot.setItem(COSName.RESOURCES, res.cosObject)
            pagesRoot.setItem(COSName.MEDIA_BOX, PDRectangle(0f, 0f, 800f, 600f).cosArray)
            pagesRoot.setInt(COSName.ROTATE, 90)
            doc.pages.forEach { p ->
                listOf(COSName.RESOURCES, COSName.MEDIA_BOX, COSName.CROP_BOX, COSName.ROTATE)
                    .forEach { p.cosObject.removeItem(it) }
            }
            doc.save(inFile)
        }

        val out = tempFolder.newFile("inherited_out.pdf")
        PdfSplitUtil.splitPdfFile(inFile, out, SplitOptions(skipFirstPage = true))

        PDDocument.load(out).use { outDoc ->
            assertEquals(3, outDoc.numberOfPages)
            outDoc.pages.forEachIndexed { i, page ->
                val dict = page.cosObject
                assertTrue("p$i MediaBox", dict.containsKey(COSName.MEDIA_BOX))
                assertEquals("p$i Rotate", 90, dict.getInt(COSName.ROTATE))
                val pageRes = dict.getCOSDictionary(COSName.RESOURCES)
                assertTrue("p$i Resources", pageRes?.containsKey(COSName.getPDFName("Marker")) == true)
            }
            assertBoxClose(outDoc.getPage(0).cropBox, PdfBoxRect(0f, 0f, 800f, 600f), "cover")
        }
    }

    @Test
    fun perPageSplitRatio_overridesOnlySelectedPages() {
        val inputFile = createTestPdf(
            listOf(
                PdfBoxRect(0f, 0f, 1000f, 500f) to 0,
                PdfBoxRect(0f, 0f, 1000f, 500f) to 0,
                PdfBoxRect(0f, 0f, 1000f, 500f) to 0
            )
        )
        val outFile = File(tempFolder.root, "per_page_ratio.pdf")
        val stats = PdfSplitUtil.splitPdfFile(
            inputFile = inputFile,
            outputFile = outFile,
            options = SplitOptions(
                splitDirection = SplitDirection.VERTICAL,
                skipFirstPage = false,
                splitRatio = 0.50f,
                pageSplitRatios = mapOf(1 to 0.42f)
            )
        )
        assertEquals(SplitStats(inputPages = 3, outputPages = 6, skippedPages = 0), stats)
        PDDocument.load(outFile).use { doc ->
            assertEquals(6, doc.numberOfPages)
            assertBoxClose(doc.getPage(0).cropBox, PdfBoxRect(0f, 0f, 500f, 500f), "p0 left")
            assertBoxClose(doc.getPage(1).cropBox, PdfBoxRect(500f, 0f, 500f, 500f), "p0 right")
            assertBoxClose(doc.getPage(2).cropBox, PdfBoxRect(0f, 0f, 420f, 500f), "p1 custom left")
            assertBoxClose(doc.getPage(3).cropBox, PdfBoxRect(420f, 0f, 580f, 500f), "p1 custom right")
            assertBoxClose(doc.getPage(4).cropBox, PdfBoxRect(0f, 0f, 500f, 500f), "p2 left")
            assertBoxClose(doc.getPage(5).cropBox, PdfBoxRect(500f, 0f, 500f, 500f), "p2 right")
        }
    }

    @Test
    fun largeDocumentSplit_120PagesInPlaceWithoutCorruption() {
        val specs = (0 until 120).map { idx ->
            val w = 800f + (idx % 5) * 10f
            PdfBoxRect(0f, 0f, w, 600f) to 0
        }
        val inputFile = createTestPdf(specs)
        val outFile = File(tempFolder.root, "large_120_out.pdf")
        val stats = PdfSplitUtil.splitPdfFile(
            inputFile = inputFile,
            outputFile = outFile,
            options = SplitOptions(
                splitDirection = SplitDirection.VERTICAL,
                skipFirstPage = false,
                splitRatio = 0.5f
            ),
            cacheDir = tempFolder.root
        )
        assertEquals(SplitStats(inputPages = 120, outputPages = 240, skippedPages = 0), stats)
        PDDocument.load(outFile).use { doc ->
            assertEquals(240, doc.numberOfPages)
            for (idx in 0 until 120) {
                val halfW = (800f + (idx % 5) * 10f) / 2f
                assertBoxClose(doc.getPage(idx * 2).cropBox, PdfBoxRect(0f, 0f, halfW, 600f), "p$idx left")
                assertBoxClose(doc.getPage(idx * 2 + 1).cropBox, PdfBoxRect(halfW, 0f, halfW, 600f), "p$idx right")
            }
        }
    }
}
