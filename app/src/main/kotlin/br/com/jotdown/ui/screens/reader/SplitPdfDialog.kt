package br.com.jotdown.ui.screens.reader

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import br.com.jotdown.R
import br.com.jotdown.data.repository.DocumentRepository
import br.com.jotdown.ui.theme.Indigo600
import br.com.jotdown.util.EncryptedPdfException
import br.com.jotdown.util.PdfBoxRect
import br.com.jotdown.util.PdfSplitUtil
import br.com.jotdown.util.SplitDirection
import br.com.jotdown.util.SplitOptions
import br.com.jotdown.util.SplitStats
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

@Composable
fun SplitPdfDialog(
    documentId: String,
    documentTitle: String,
    pdfFile: File,
    repository: DocumentRepository,
    onDismiss: () -> Unit,
    onSplitSuccess: (newDocId: String, stats: SplitStats) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var splitDirection by remember { mutableStateOf(SplitDirection.VERTICAL) }
    var rotationAngle by remember { mutableIntStateOf(0) }
    var splitRatio by remember { mutableFloatStateOf(0.5f) }
    var pageSplitRatios by remember { mutableStateOf<Map<Int, Float>>(emptyMap()) }
    var adjustCurrentPageOnly by remember { mutableStateOf(false) }
    var skipFirstPage by remember { mutableStateOf(true) }
    var skipLastPage by remember { mutableStateOf(false) }
    var autoSkipSingle by remember { mutableStateOf(false) }
    var rtlOrder by remember { mutableStateOf(false) }

    var pageCount by remember { mutableIntStateOf(0) }
    var currentPageIndex by remember { mutableIntStateOf(0) }
    var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var previewError by remember { mutableStateOf(false) }
    var previewReloadKey by remember { mutableIntStateOf(0) }

    var isProcessing by remember { mutableStateOf(false) }
    var progressFraction by remember { mutableFloatStateOf(0f) }
    var progressProcessed by remember { mutableIntStateOf(0) }
    var progressTotal by remember { mutableIntStateOf(0) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val activeRatio = pageSplitRatios[currentPageIndex] ?: splitRatio
    val hasCurrentPageOverride = pageSplitRatios.containsKey(currentPageIndex)

    val rendererMutex = remember { Mutex() }
    var pfdState by remember { mutableStateOf<ParcelFileDescriptor?>(null) }
    var rendererState by remember { mutableStateOf<PdfRenderer?>(null) }

    DisposableEffect(pdfFile) {
        onDispose {
            runCatching { rendererState?.close() }
            runCatching { pfdState?.close() }
            rendererState = null
            pfdState = null
        }
    }

    LaunchedEffect(pdfFile, previewReloadKey) {
        withContext(Dispatchers.IO) {
            try {
                val pfd = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY)
                val renderer = PdfRenderer(pfd)
                rendererMutex.withLock {
                    runCatching { rendererState?.close() }
                    runCatching { pfdState?.close() }
                    pfdState = pfd
                    rendererState = renderer
                }
                val count = renderer.pageCount
                withContext(Dispatchers.Main) {
                    pageCount = count
                    if (previewReloadKey == 0) {
                        currentPageIndex = if (skipFirstPage && count >= 2) 1 else 0
                    } else {
                        currentPageIndex = currentPageIndex.coerceIn(0, (count - 1).coerceAtLeast(0))
                    }
                    previewError = count <= 0
                }
            } catch (_: Exception) {
                withContext(Dispatchers.Main) {
                    previewError = true
                }
            }
        }
    }

    LaunchedEffect(rendererState, currentPageIndex, rotationAngle, pageCount) {
        val renderer = rendererState ?: return@LaunchedEffect
        if (pageCount <= 0 || currentPageIndex !in 0 until pageCount) return@LaunchedEffect

        val rendered = withContext(Dispatchers.IO) {
            rendererMutex.withLock {
                try {
                    renderer.openPage(currentPageIndex).use { page ->
                        val maxSide = 600f
                        val scale = minOf(
                            maxSide / page.width.coerceAtLeast(1),
                            maxSide / page.height.coerceAtLeast(1)
                        ).coerceIn(0.35f, 2.0f)
                        val w = (page.width * scale).roundToInt().coerceAtLeast(1)
                        val h = (page.height * scale).roundToInt().coerceAtLeast(1)
                        val baseBmp = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565)
                        AndroidCanvas(baseBmp).drawColor(AndroidColor.WHITE)
                        page.render(baseBmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                        val normRot = PdfSplitUtil.normalizeAngle(rotationAngle)
                        if (normRot == 0) {
                            baseBmp
                        } else {
                            val matrix = Matrix().apply { postRotate(normRot.toFloat()) }
                            val rotatedBmp = Bitmap.createBitmap(baseBmp, 0, 0, baseBmp.width, baseBmp.height, matrix, true)
                            if (rotatedBmp !== baseBmp) baseBmp.recycle()
                            rotatedBmp
                        }
                    }
                } catch (_: Exception) {
                    null
                }
            }
        }
        if (rendered != null) {
            previewBitmap = rendered
            previewError = false
        } else {
            previewError = true
        }
    }

    val skipReason = remember(
        currentPageIndex,
        pageCount,
        skipFirstPage,
        skipLastPage,
        autoSkipSingle,
        splitDirection,
        previewBitmap
    ) {
        when {
            pageCount <= 0 -> null
            currentPageIndex == 0 && skipFirstPage -> R.string.split_pdf_skip_cover
            currentPageIndex == pageCount - 1 && skipLastPage -> R.string.split_pdf_skip_back_cover
            autoSkipSingle && previewBitmap != null && PdfSplitUtil.isSinglePage(
                box = PdfBoxRect(0f, 0f, previewBitmap!!.width.toFloat(), previewBitmap!!.height.toFloat()),
                totalRot = 0,
                splitDirection = splitDirection
            ) -> R.string.split_pdf_skip_single
            else -> null
        }
    }

    Dialog(
        onDismissRequest = { if (!isProcessing) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = !isProcessing,
            dismissOnClickOutside = !isProcessing
        )
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 560.dp)
                .heightIn(max = 740.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCut,
                        contentDescription = null,
                        tint = Indigo600,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.split_pdf_title),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = documentTitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = onDismiss, enabled = !isProcessing) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.common_close))
                    }
                }
                HorizontalDivider()

                // Scrollable Body
                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Live Preview Header
                    if (pageCount > 0) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = stringResource(R.string.split_pdf_preview),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { if (currentPageIndex > 0) currentPageIndex-- },
                                    enabled = !isProcessing && currentPageIndex > 0,
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        Icons.Default.ChevronLeft,
                                        contentDescription = stringResource(R.string.split_pdf_prev_page)
                                    )
                                }
                                Text(
                                    text = stringResource(R.string.split_pdf_page_of, currentPageIndex + 1, pageCount),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                IconButton(
                                    onClick = { if (currentPageIndex < pageCount - 1) currentPageIndex++ },
                                    enabled = !isProcessing && currentPageIndex < pageCount - 1,
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        Icons.Default.ChevronRight,
                                        contentDescription = stringResource(R.string.split_pdf_next_page)
                                    )
                                }
                            }
                        }
                    }

                    // Live Preview Canvas + Cut Overlay
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                            .padding(8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val bmp = previewBitmap
                        when {
                            previewError -> Text(
                                text = stringResource(R.string.split_pdf_preview_error),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                                textAlign = TextAlign.Center
                            )
                            bmp == null -> CircularProgressIndicator(modifier = Modifier.size(28.dp))
                            else -> {
                                val imgRatio = bmp.width.toFloat() / bmp.height.toFloat().coerceAtLeast(1f)
                                val boxRatio = maxWidth / maxHeight
                                val (stageW, stageH) = if (imgRatio > boxRatio) {
                                    maxWidth to (maxWidth / imgRatio)
                                } else {
                                    (maxHeight * imgRatio) to maxHeight
                                }
                                Box(
                                    modifier = Modifier
                                        .size(stageW, stageH)
                                        .clip(RoundedCornerShape(4.dp))
                                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(4.dp))
                                ) {
                                    Image(
                                        bitmap = bmp.asImageBitmap(),
                                        contentDescription = null,
                                        contentScale = ContentScale.FillBounds,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    if (skipReason != null) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(Color.Black.copy(alpha = 0.38f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = Color.Black.copy(alpha = 0.78f)
                                            ) {
                                                Text(
                                                    text = stringResource(skipReason),
                                                    color = Color.White,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                                )
                                            }
                                        }
                                    } else {
                                        val ratio = activeRatio.coerceIn(0.4f, 0.6f)
                                        Canvas(modifier = Modifier.fillMaxSize()) {
                                            val dash = PathEffect.dashPathEffect(floatArrayOf(14f, 10f), 0f)
                                            if (splitDirection == SplitDirection.VERTICAL) {
                                                val x = size.width * ratio
                                                drawLine(
                                                    color = Color(0xFF4F46E5),
                                                    start = Offset(x, 0f),
                                                    end = Offset(x, size.height),
                                                    strokeWidth = 4f,
                                                    pathEffect = dash
                                                )
                                            } else {
                                                val y = size.height * ratio
                                                drawLine(
                                                    color = Color(0xFF4F46E5),
                                                    start = Offset(0f, y),
                                                    end = Offset(size.width, y),
                                                    strokeWidth = 4f,
                                                    pathEffect = dash
                                                )
                                            }
                                        }
                                        val firstLabel = if (splitDirection == SplitDirection.VERTICAL && rtlOrder) "2" else "1"
                                        val secondLabel = if (splitDirection == SplitDirection.VERTICAL && rtlOrder) "1" else "2"
                                        val badgeSize = 26.dp
                                        val (x1Frac, y1Frac, x2Frac, y2Frac) = if (splitDirection == SplitDirection.VERTICAL) {
                                            listOf(ratio / 2f, 0.5f, ratio + (1f - ratio) / 2f, 0.5f)
                                        } else {
                                            listOf(0.5f, ratio / 2f, 0.5f, ratio + (1f - ratio) / 2f)
                                        }
                                        SplitOrderBadge(
                                            text = firstLabel,
                                            modifier = Modifier.offset(
                                                x = (stageW * x1Frac) - (badgeSize / 2),
                                                y = (stageH * y1Frac) - (badgeSize / 2)
                                            )
                                        )
                                        SplitOrderBadge(
                                            text = secondLabel,
                                            modifier = Modifier.offset(
                                                x = (stageW * x2Frac) - (badgeSize / 2),
                                                y = (stageH * y2Frac) - (badgeSize / 2)
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Cut Ratio Slider (40% - 60%) — global or individual page override
                    val sliderRatio = if (adjustCurrentPageOnly) activeRatio else splitRatio
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${stringResource(R.string.split_pdf_cut_position)}: ${(sliderRatio * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelLarge
                            )
                            if (adjustCurrentPageOnly && hasCurrentPageOverride) {
                                TextButton(
                                    onClick = { pageSplitRatios = pageSplitRatios - currentPageIndex },
                                    enabled = !isProcessing,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    modifier = Modifier.height(28.dp)
                                ) {
                                    Text(stringResource(R.string.split_pdf_use_default), fontSize = 12.sp)
                                }
                            } else if (!adjustCurrentPageOnly) {
                                TextButton(
                                    onClick = { splitRatio = 0.5f },
                                    enabled = !isProcessing && kotlin.math.abs(splitRatio - 0.5f) > 0.005f,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                    modifier = Modifier.height(28.dp)
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("50%", fontSize = 12.sp)
                                }
                            }
                        }
                        if (pageCount > 0) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilterChip(
                                    selected = !adjustCurrentPageOnly,
                                    onClick = { if (!isProcessing) adjustCurrentPageOnly = false },
                                    label = { Text(stringResource(R.string.split_pdf_scope_all), fontSize = 12.sp, maxLines = 1) },
                                    modifier = Modifier.weight(1f)
                                )
                                FilterChip(
                                    selected = adjustCurrentPageOnly,
                                    onClick = { if (!isProcessing) adjustCurrentPageOnly = true },
                                    label = {
                                        Text(
                                            stringResource(R.string.split_pdf_scope_current, currentPageIndex + 1),
                                            fontSize = 12.sp,
                                            maxLines = 1
                                        )
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                        Slider(
                            value = sliderRatio,
                            onValueChange = { raw ->
                                val rounded = (raw * 100f).roundToInt() / 100f
                                if (adjustCurrentPageOnly) {
                                    pageSplitRatios = pageSplitRatios + (currentPageIndex to rounded)
                                } else {
                                    splitRatio = rounded
                                }
                            },
                            valueRange = 0.40f..0.60f,
                            steps = 19,
                            enabled = !isProcessing
                        )
                        if (pageSplitRatios.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = stringResource(R.string.split_pdf_custom_pages_count, pageSplitRatios.size),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Indigo600
                                )
                                TextButton(
                                    onClick = { pageSplitRatios = emptyMap() },
                                    enabled = !isProcessing,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                    modifier = Modifier.height(26.dp)
                                ) {
                                    Text(stringResource(R.string.split_pdf_clear_custom), fontSize = 12.sp)
                                }
                            }
                        }
                    }

                    // Split Direction
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.split_pdf_direction), style = MaterialTheme.typography.labelLarge)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = splitDirection == SplitDirection.VERTICAL,
                                onClick = { if (!isProcessing) splitDirection = SplitDirection.VERTICAL },
                                label = { Text(stringResource(R.string.split_pdf_direction_vertical), maxLines = 1) },
                                modifier = Modifier.weight(1f)
                            )
                            FilterChip(
                                selected = splitDirection == SplitDirection.HORIZONTAL,
                                onClick = { if (!isProcessing) splitDirection = SplitDirection.HORIZONTAL },
                                label = { Text(stringResource(R.string.split_pdf_direction_horizontal), maxLines = 1) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    // Rotation Before Split
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(stringResource(R.string.split_pdf_rotation), style = MaterialTheme.typography.labelLarge)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                0 to R.string.split_pdf_rot_0,
                                90 to R.string.split_pdf_rot_90,
                                270 to R.string.split_pdf_rot_270,
                                180 to R.string.split_pdf_rot_180
                            ).forEach { (angle, labelRes) ->
                                FilterChip(
                                    selected = rotationAngle == angle,
                                    onClick = { if (!isProcessing) rotationAngle = angle },
                                    label = { Text(stringResource(labelRes), fontSize = 12.sp, maxLines = 1) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    // Skip & Order Options
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        SplitOptionCheckboxRow(
                            checked = skipFirstPage,
                            enabled = !isProcessing,
                            label = stringResource(R.string.split_pdf_skip_first),
                            onCheckedChange = { skipFirstPage = it }
                        )
                        SplitOptionCheckboxRow(
                            checked = skipLastPage,
                            enabled = !isProcessing,
                            label = stringResource(R.string.split_pdf_skip_last),
                            onCheckedChange = { skipLastPage = it }
                        )
                        SplitOptionCheckboxRow(
                            checked = autoSkipSingle,
                            enabled = !isProcessing,
                            label = stringResource(R.string.split_pdf_auto_skip),
                            onCheckedChange = { autoSkipSingle = it }
                        )
                        if (splitDirection == SplitDirection.VERTICAL) {
                            SplitOptionCheckboxRow(
                                checked = rtlOrder,
                                enabled = !isProcessing,
                                label = stringResource(R.string.split_pdf_rtl_order),
                                onCheckedChange = { rtlOrder = it }
                            )
                        }
                    }

                    if (isProcessing) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            LinearProgressIndicator(
                                progress = { progressFraction.coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth()
                            )
                            if (progressTotal > 0) {
                                Text(
                                    text = stringResource(R.string.split_pdf_processing, progressProcessed, progressTotal),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    errorMessage?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }

                HorizontalDivider()
                // Actions
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss, enabled = !isProcessing) {
                        Text(stringResource(R.string.common_cancel))
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = !isProcessing && !previewError,
                        onClick = {
                            isProcessing = true
                            errorMessage = null
                            progressFraction = 0.05f
                            val suffix = context.getString(R.string.split_pdf_suffix)
                            val options = SplitOptions(
                                splitDirection = splitDirection,
                                rotationAngle = rotationAngle,
                                skipFirstPage = skipFirstPage,
                                skipLastPage = skipLastPage,
                                autoSkipSingle = autoSkipSingle,
                                rtlOrder = rtlOrder,
                                splitRatio = splitRatio,
                                pageSplitRatios = pageSplitRatios
                            )
                            scope.launch {
                                previewBitmap = null
                                withContext(Dispatchers.IO) {
                                    rendererMutex.withLock {
                                        runCatching { rendererState?.close() }
                                        runCatching { pfdState?.close() }
                                        rendererState = null
                                        pfdState = null
                                    }
                                }
                                val result = PdfSplitUtil.splitDocumentAndSave(
                                    context = context,
                                    repository = repository,
                                    sourceDocId = documentId,
                                    options = options,
                                    splitTitleSuffix = suffix,
                                    onProgress = { frac, done, total ->
                                        scope.launch(Dispatchers.Main) {
                                            progressFraction = frac
                                            progressProcessed = done
                                            progressTotal = total
                                        }
                                    }
                                )
                                isProcessing = false
                                result.fold(
                                    onSuccess = { (newDoc, stats) ->
                                        onSplitSuccess(newDoc.id, stats)
                                    },
                                    onFailure = { err ->
                                        previewReloadKey++
                                        errorMessage = when (err) {
                                            is EncryptedPdfException -> context.getString(R.string.split_pdf_err_encrypted)
                                            else -> err.message?.takeIf { it.isNotBlank() }
                                                ?: context.getString(R.string.split_pdf_err_generic)
                                        }
                                    }
                                )
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Indigo600)
                    ) {
                        Icon(Icons.Default.ContentCut, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.split_pdf_action))
                    }
                }
            }
        }
    }
}

@Composable
private fun SplitOrderBadge(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(26.dp)
            .clip(CircleShape)
            .background(Indigo600.copy(alpha = 0.88f))
            .border(1.5.dp, Color.White, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun SplitOptionCheckboxRow(
    checked: Boolean,
    enabled: Boolean,
    label: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled) { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = checked,
            enabled = enabled,
            onCheckedChange = { onCheckedChange(it) }
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
