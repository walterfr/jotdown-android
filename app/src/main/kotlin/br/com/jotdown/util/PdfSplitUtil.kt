package br.com.jotdown.util

import android.content.Context
import br.com.jotdown.data.entity.DocumentEntity
import br.com.jotdown.data.repository.DocumentRepository
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import kotlin.math.roundToInt

enum class SplitDirection {
    VERTICAL,
    HORIZONTAL
}

data class PdfBoxRect(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float
)

data class SplitOptions(
    val splitDirection: SplitDirection = SplitDirection.VERTICAL,
    val rotationAngle: Int = 0,
    val skipFirstPage: Boolean = true,
    val skipLastPage: Boolean = false,
    val autoSkipSingle: Boolean = false,
    val rtlOrder: Boolean = false,
    val splitRatio: Float = 0.5f,
    val pageSplitRatios: Map<Int, Float> = emptyMap()
)

data class SplitStats(
    val inputPages: Int,
    val outputPages: Int,
    val skippedPages: Int
)

data class SplitPageSpec(
    val box: PdfBoxRect,
    val rotation: Int = 0
)

sealed class SplitPageOp {
    abstract val sourceIndex: Int
    abstract val totalRot: Int
    abstract val rotChanged: Boolean

    data class Single(
        override val sourceIndex: Int,
        override val totalRot: Int,
        override val rotChanged: Boolean
    ) : SplitPageOp()

    data class Split(
        override val sourceIndex: Int,
        val crop: PdfBoxRect,
        override val totalRot: Int,
        override val rotChanged: Boolean
    ) : SplitPageOp()
}

data class SplitPlan(
    val ops: List<SplitPageOp>,
    val skippedPages: Int
)

class EncryptedPdfException : Exception("Encrypted PDF")

/**
 * Pure PDF split geometry & PDFBox-Android processor ported from walterfr/mini-pdf-split.
 */
object PdfSplitUtil {

    fun normalizeAngle(angle: Int = 0): Int {
        val rounded = (angle / 90f).roundToInt() * 90
        return ((rounded % 360) + 360) % 360
    }

    fun isSinglePage(box: PdfBoxRect, totalRot: Int, splitDirection: SplitDirection): Boolean {
        val rot = normalizeAngle(totalRot)
        val swapped = rot == 90 || rot == 270
        val visualWidth = if (swapped) box.height else box.width
        val visualHeight = if (swapped) box.width else box.height
        return when (splitDirection) {
            SplitDirection.VERTICAL -> visualWidth <= visualHeight * 1.05f
            SplitDirection.HORIZONTAL -> visualHeight <= visualWidth * 1.05f
        }
    }

    fun computeSplitCrops(
        box: PdfBoxRect,
        totalRot: Int,
        splitDirection: SplitDirection,
        splitRatio: Float = 0.5f,
        rtlOrder: Boolean = false
    ): Pair<PdfBoxRect, PdfBoxRect> {
        val x = box.x
        val y = box.y
        val w = box.width
        val h = box.height
        val r = splitRatio.coerceIn(0.4f, 0.6f)
        val rot = normalizeAngle(totalRot)
        val isVertical = splitDirection == SplitDirection.VERTICAL

        val effectiveRot = if (isVertical) rot else normalizeAngle(rot + 270)
        val (c1, c2) = when (effectiveRot) {
            0 -> PdfBoxRect(x, y, w * r, h) to PdfBoxRect(x + w * r, y, w * (1f - r), h)
            90 -> PdfBoxRect(x, y, w, h * r) to PdfBoxRect(x, y + h * r, w, h * (1f - r))
            180 -> PdfBoxRect(x + w * (1f - r), y, w * r, h) to PdfBoxRect(x, y, w * (1f - r), h)
            else -> PdfBoxRect(x, y + h * (1f - r), w, h * r) to PdfBoxRect(x, y, w, h * (1f - r))
        }

        return if (isVertical && rtlOrder) c2 to c1 else c1 to c2
    }

    fun planSplitOperations(pages: List<SplitPageSpec>, options: SplitOptions): SplitPlan {
        val ops = mutableListOf<SplitPageOp>()
        var skippedPages = 0
        val lastIdx = pages.lastIndex
        val rotChanged = options.rotationAngle != 0

        pages.forEachIndexed { index, spec ->
            val currentRot = normalizeAngle(spec.rotation)
            val totalRot = normalizeAngle(currentRot + options.rotationAngle)
            val shouldSkip =
                (index == 0 && options.skipFirstPage) ||
                    (index == lastIdx && options.skipLastPage) ||
                    (options.autoSkipSingle && isSinglePage(spec.box, totalRot, options.splitDirection))

            if (shouldSkip) {
                skippedPages++
                ops.add(SplitPageOp.Single(sourceIndex = index, totalRot = totalRot, rotChanged = rotChanged))
            } else {
                val pageRatio = options.pageSplitRatios[index] ?: options.splitRatio
                val (crop1, crop2) = computeSplitCrops(
                    box = spec.box,
                    totalRot = totalRot,
                    splitDirection = options.splitDirection,
                    splitRatio = pageRatio,
                    rtlOrder = options.rtlOrder
                )
                ops.add(SplitPageOp.Split(sourceIndex = index, crop = crop1, totalRot = totalRot, rotChanged = rotChanged))
                ops.add(SplitPageOp.Split(sourceIndex = index, crop = crop2, totalRot = totalRot, rotChanged = rotChanged))
            }
        }
        return SplitPlan(ops = ops, skippedPages = skippedPages)
    }

    fun splitPdfFile(
        inputFile: File,
        outputFile: File,
        options: SplitOptions,
        cacheDir: File? = null,
        onProgress: (fraction: Float, processedPages: Int, totalPages: Int) -> Unit = { _, _, _ -> }
    ): SplitStats {
        try {
            onProgress(0.10f, 0, 0)
            val memSetting = MemoryUsageSetting.setupTempFileOnly().apply {
                if (cacheDir != null && cacheDir.isDirectory) {
                    setTempDir(cacheDir)
                }
            }
            val loadedDoc = try {
                PDDocument.load(inputFile, memSetting)
            } catch (_: InvalidPasswordException) {
                throw EncryptedPdfException()
            }
            return loadedDoc.use { srcDoc ->
                if (srcDoc.isEncrypted) {
                    throw EncryptedPdfException()
                }

                val pageCount = srcDoc.numberOfPages
                val originalPages = (0 until pageCount).map { idx -> srcDoc.getPage(idx) }
                val specs = originalPages.map { page ->
                    val rect = page.cropBox ?: page.mediaBox ?: PDRectangle.A4
                    SplitPageSpec(
                        box = PdfBoxRect(rect.lowerLeftX, rect.lowerLeftY, rect.width, rect.height),
                        rotation = page.rotation
                    )
                }

                val plan = planSplitOperations(specs, options)
                val opsBySource = plan.ops.groupBy { it.sourceIndex }
                val totalOut = plan.ops.size

                onProgress(0.35f, 0, totalOut)

                var processed = 0
                for (sourceIndex in 0 until pageCount) {
                    val pageOps = opsBySource[sourceIndex].orEmpty()
                    if (pageOps.isEmpty()) continue
                    val origPage = originalPages[sourceIndex]

                    // Pin any inherited page-tree attributes directly on the page before copying/splitting
                    origPage.mediaBox = origPage.mediaBox
                    origPage.cropBox = origPage.cropBox
                    origPage.rotation = origPage.rotation
                    origPage.resources?.let { origPage.resources = it }

                    if (pageOps.size == 1) {
                        val op = pageOps[0]
                        if (op.rotChanged) {
                            origPage.rotation = op.totalRot
                        }
                        processed++
                    } else {
                        val half2Dict = COSDictionary(origPage.cosObject).apply {
                            removeItem(COSName.PARENT)
                        }
                        val op1 = pageOps[0]
                        if (op1 is SplitPageOp.Split) {
                            val r1 = PDRectangle(op1.crop.x, op1.crop.y, op1.crop.width, op1.crop.height)
                            origPage.cropBox = r1
                            origPage.mediaBox = r1
                        }
                        if (op1.rotChanged) {
                            origPage.rotation = op1.totalRot
                        }

                        val op2 = pageOps[1]
                        val half2 = PDPage(half2Dict)
                        if (op2 is SplitPageOp.Split) {
                            val r2 = PDRectangle(op2.crop.x, op2.crop.y, op2.crop.width, op2.crop.height)
                            half2.cropBox = r2
                            half2.mediaBox = r2
                        }
                        if (op2.rotChanged) {
                            half2.rotation = op2.totalRot
                        }
                        srcDoc.pages.insertAfter(half2, origPage)
                        processed += 2
                    }

                    if (processed % 10 == 0 || sourceIndex == pageCount - 1) {
                        val frac = 0.35f + (processed.toFloat() / totalOut.coerceAtLeast(1)) * 0.55f
                        onProgress(frac, processed, totalOut)
                    }
                }

                onProgress(0.95f, totalOut, totalOut)
                outputFile.parentFile?.mkdirs()
                srcDoc.save(outputFile)
                onProgress(1.0f, totalOut, totalOut)

                SplitStats(
                    inputPages = pageCount,
                    outputPages = totalOut,
                    skippedPages = plan.skippedPages
                )
            }
        } catch (e: Exception) {
            runCatching { outputFile.delete() }
            throw e
        }
    }

    suspend fun splitDocumentAndSave(
        context: Context,
        repository: DocumentRepository,
        sourceDocId: String,
        options: SplitOptions,
        splitTitleSuffix: String,
        onProgress: (fraction: Float, processedPages: Int, totalPages: Int) -> Unit = { _, _, _ -> }
    ): Result<Pair<DocumentEntity, SplitStats>> = withContext(Dispatchers.IO) {
        val newDocId = UUID.randomUUID().toString()
        val pdfDir = File(context.filesDir, "pdfs").also { it.mkdirs() }
        val destFile = File(pdfDir, "$newDocId.pdf")
        try {
            val sourceDoc = repository.getDocumentById(sourceDocId)
                ?: return@withContext Result.failure(IllegalStateException("Source document not found"))

            val primaryFile = sourceDoc.pdfFilePath.takeIf { it.isNotBlank() }?.let { File(it) }
            val fallbackFile = File(pdfDir, "${sourceDoc.id}.pdf")
            val sourceFile = when {
                primaryFile != null && primaryFile.exists() -> primaryFile
                fallbackFile.exists() -> fallbackFile
                else -> return@withContext Result.failure(IllegalStateException("Source PDF file not found"))
            }

            val stats = splitPdfFile(sourceFile, destFile, options, context.cacheDir, onProgress)

            val coverDir = File(context.filesDir, "covers").also { it.mkdirs() }
            PdfCoverUtil.generateCover(destFile, File(coverDir, "$newDocId.jpg"))

            val baseTitle = sourceDoc.title.ifBlank {
                sourceDoc.fileName.removeSuffix(".pdf").removeSuffix(".PDF")
            }
            val baseFileName = sourceDoc.fileName.removeSuffix(".pdf").removeSuffix(".PDF")
            val newDoc = DocumentEntity(
                id = newDocId,
                fileName = "${baseFileName}_split.pdf",
                title = "$baseTitle ($splitTitleSuffix)",
                dateAdded = System.currentTimeMillis(),
                folderId = sourceDoc.folderId,
                pdfFilePath = destFile.absolutePath,
                docType = sourceDoc.docType,
                authorLastName = sourceDoc.authorLastName,
                authorFirstName = sourceDoc.authorFirstName,
                subtitle = sourceDoc.subtitle,
                edition = sourceDoc.edition,
                city = sourceDoc.city,
                publisher = sourceDoc.publisher,
                year = sourceDoc.year,
                journal = sourceDoc.journal,
                volume = sourceDoc.volume,
                pages = sourceDoc.pages,
                url = sourceDoc.url,
                labels = sourceDoc.labels,
                doi = sourceDoc.doi,
                isbn = sourceDoc.isbn,
                coAuthors = sourceDoc.coAuthors
            )
            repository.saveDocument(newDoc)
            Result.success(newDoc to stats)
        } catch (e: Exception) {
            runCatching { destFile.delete() }
            Result.failure(e)
        }
    }
}
