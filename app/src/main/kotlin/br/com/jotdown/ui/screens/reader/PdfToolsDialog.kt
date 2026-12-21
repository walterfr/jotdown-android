package br.com.jotdown.ui.screens.reader

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import br.com.jotdown.R
import br.com.jotdown.data.entity.DocumentEntity
import br.com.jotdown.data.repository.DocumentRepository
import br.com.jotdown.util.PdfBookletUtil
import br.com.jotdown.util.PdfCoverUtil
import br.com.jotdown.util.PdfRangeMergeUtil
import br.com.jotdown.util.SignatureSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import java.util.UUID

@Composable
fun PdfToolsDialog(
    sourceDoc: DocumentEntity,
    pdfFile: File,
    totalPages: Int,
    otherPdfDocs: List<DocumentEntity>,
    repository: DocumentRepository,
    onDismiss: () -> Unit,
    onGenerated: (newDocId: String, message: String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedTab by remember { mutableIntStateOf(0) }
    var isProcessing by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    // Extract state
    var rangeSpec by remember { mutableStateOf(if (totalPages > 0) "1-$totalPages" else "") }
    val parsedRange = remember(rangeSpec, totalPages) {
        if (totalPages <= 0) null else PdfRangeMergeUtil.parsePageRanges(rangeSpec, totalPages)
    }

    // Merge state (ordered IDs selected after sourceDoc)
    var selectedMergeIds by remember { mutableStateOf<List<String>>(emptyList()) }

    // Booklet state
    var signatureSize by remember { mutableStateOf(SignatureSize.SINGLE_BOOKLET) }
    var creepPt by remember { mutableFloatStateOf(0f) }
    var rtl by remember { mutableStateOf(false) }
    val bookletPlan = remember(totalPages, signatureSize, creepPt, rtl) {
        PdfBookletUtil.planBooklet(totalPages, signatureSize, creepPt, rtl)
    }

    Dialog(
        onDismissRequest = { if (!isProcessing) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 560.dp)
                .wrapContentHeight(),
            shape = MaterialTheme.shapes.large,
            tonalElevation = 6.dp
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.menu_pdf_tools),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(onClick = onDismiss, enabled = !isProcessing) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.common_cancel))
                    }
                }

                TabRow(selectedTabIndex = selectedTab) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { if (!isProcessing) { selectedTab = 0; errorMessage = null } },
                        text = { Text(stringResource(R.string.pdf_tools_tab_extract)) }
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { if (!isProcessing) { selectedTab = 1; errorMessage = null } },
                        text = { Text(stringResource(R.string.pdf_tools_tab_merge)) }
                    )
                    Tab(
                        selected = selectedTab == 2,
                        onClick = { if (!isProcessing) { selectedTab = 2; errorMessage = null } },
                        text = { Text(stringResource(R.string.pdf_tools_tab_booklet)) }
                    )
                }

                Spacer(Modifier.height(14.dp))

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when (selectedTab) {
                        0 -> {
                            Text(
                                text = stringResource(R.string.pdf_tools_extract_hint, totalPages),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedTextField(
                                value = rangeSpec,
                                onValueChange = { rangeSpec = it; errorMessage = null },
                                label = { Text(stringResource(R.string.pdf_tools_range_label)) },
                                placeholder = { Text("1-3, 5, 8-10") },
                                singleLine = true,
                                enabled = !isProcessing,
                                isError = rangeSpec.isNotBlank() && parsedRange?.isFailure == true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            parsedRange?.fold(
                                onSuccess = { pages ->
                                    Text(
                                        text = stringResource(R.string.pdf_tools_extract_preview, pages.size),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                },
                                onFailure = { err ->
                                    if (rangeSpec.isNotBlank()) {
                                        Text(
                                            text = err.message ?: stringResource(R.string.pdf_tools_range_invalid),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            )
                        }

                        1 -> {
                            Text(
                                text = stringResource(R.string.pdf_tools_merge_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text("1.", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                Text(
                                    text = sourceDoc.title.ifBlank { sourceDoc.fileName },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            HorizontalDivider()
                            if (otherPdfDocs.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.pdf_tools_merge_empty),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                otherPdfDocs.forEach { candidate ->
                                    val orderIndex = selectedMergeIds.indexOf(candidate.id)
                                    val checked = orderIndex >= 0
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable(enabled = !isProcessing) {
                                                selectedMergeIds = if (checked) {
                                                    selectedMergeIds - candidate.id
                                                } else {
                                                    selectedMergeIds + candidate.id
                                                }
                                                errorMessage = null
                                            }
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Checkbox(
                                            checked = checked,
                                            onCheckedChange = null,
                                            enabled = !isProcessing
                                        )
                                        Text(
                                            text = if (checked) "${orderIndex + 2}. ${candidate.title.ifBlank { candidate.fileName }}"
                                            else candidate.title.ifBlank { candidate.fileName },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.bodyMedium,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }
                        }

                        2 -> {
                            Text(
                                text = stringResource(R.string.pdf_tools_booklet_signature),
                                style = MaterialTheme.typography.labelLarge
                            )
                            val sizeOptions = listOf(
                                SignatureSize.SINGLE_BOOKLET to stringResource(R.string.pdf_tools_sig_single),
                                SignatureSize.FOLIO to "Folio (4p)",
                                SignatureSize.QUARTO to "Quarto (8p)",
                                SignatureSize.OCTAVO to "Octavo (16p)"
                            )
                            sizeOptions.forEach { (size, label) ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = !isProcessing) { signatureSize = size }
                                        .padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(
                                        selected = signatureSize == size,
                                        onClick = { signatureSize = size },
                                        enabled = !isProcessing
                                    )
                                    Text(label, style = MaterialTheme.typography.bodyMedium)
                                }
                            }

                            Text(
                                text = stringResource(
                                    R.string.pdf_tools_booklet_creep,
                                    String.format(Locale.getDefault(), "%.1f", creepPt)
                                ),
                                style = MaterialTheme.typography.bodySmall
                            )
                            Slider(
                                value = creepPt,
                                onValueChange = { creepPt = it },
                                valueRange = 0f..4f,
                                enabled = !isProcessing
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = stringResource(R.string.pdf_tools_booklet_rtl),
                                    style = MaterialTheme.typography.bodyMedium
                                )
                                Switch(
                                    checked = rtl,
                                    onCheckedChange = { rtl = it },
                                    enabled = !isProcessing
                                )
                            }

                            val blanks = (bookletPlan.paddedPages - bookletPlan.totalInputPages).coerceAtLeast(0)
                            Text(
                                text = stringResource(
                                    R.string.pdf_tools_booklet_summary,
                                    bookletPlan.sheets.size,
                                    bookletPlan.signatureCount,
                                    blanks
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    if (errorMessage != null) {
                        Text(
                            text = errorMessage ?: "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    if (isProcessing) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }

                Spacer(Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss, enabled = !isProcessing) {
                        Text(stringResource(R.string.common_cancel))
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = !isProcessing && when (selectedTab) {
                            0 -> parsedRange?.isSuccess == true
                            1 -> selectedMergeIds.isNotEmpty()
                            else -> totalPages > 0
                        },
                        onClick = {
                            errorMessage = null
                            isProcessing = true
                            scope.launch {
                                val res = withContext(Dispatchers.IO) {
                                    when (selectedTab) {
                                        0 -> {
                                            val pages = parsedRange?.getOrNull()
                                                ?: return@withContext Result.failure<Pair<String, String>>(
                                                    IllegalArgumentException("Invalid range")
                                                )
                                            saveGeneratedPdf(
                                                context.filesDir,
                                                sourceDoc,
                                                repository,
                                                titleSuffix = context.getString(R.string.pdf_tools_suffix_extract),
                                                fileSuffix = "extract"
                                            ) { outFile ->
                                                PdfRangeMergeUtil.extractPageRange(pdfFile, outFile, pages)
                                                    .getOrThrow()
                                                    .let { count ->
                                                        context.getString(R.string.pdf_tools_extract_success, count)
                                                    }
                                            }
                                        }

                                        1 -> {
                                            val pdfDir = File(context.filesDir, "pdfs")
                                            val chosenDocs = selectedMergeIds.mapNotNull { id ->
                                                otherPdfDocs.firstOrNull { it.id == id }
                                            }
                                            val inputFiles = buildList {
                                                add(pdfFile)
                                                chosenDocs.forEach { d ->
                                                    val primary = d.pdfFilePath.takeIf { it.isNotBlank() }?.let { File(it) }
                                                    val fallback = File(pdfDir, "${d.id}.pdf")
                                                    val resolved = if (primary != null && primary.exists()) primary else fallback
                                                    if (resolved.exists()) add(resolved)
                                                }
                                            }
                                            if (inputFiles.size < 2) {
                                                return@withContext Result.failure<Pair<String, String>>(
                                                    IllegalStateException(context.getString(R.string.pdf_tools_merge_empty))
                                                )
                                            }
                                            saveGeneratedPdf(
                                                context.filesDir,
                                                sourceDoc,
                                                repository,
                                                titleSuffix = context.getString(R.string.pdf_tools_suffix_merge),
                                                fileSuffix = "merged"
                                            ) { outFile ->
                                                PdfRangeMergeUtil.mergePdfs(inputFiles, outFile)
                                                    .getOrThrow()
                                                    .let { count ->
                                                        context.getString(R.string.pdf_tools_merge_success, inputFiles.size, count)
                                                    }
                                            }
                                        }

                                        else -> {
                                            saveGeneratedPdf(
                                                context.filesDir,
                                                sourceDoc,
                                                repository,
                                                titleSuffix = context.getString(R.string.pdf_tools_suffix_booklet),
                                                fileSuffix = "booklet"
                                            ) { outFile ->
                                                PdfBookletUtil.generateBookletPdf(
                                                    inputFile = pdfFile,
                                                    outputFile = outFile,
                                                    signatureSize = signatureSize,
                                                    creepPerSheetPt = creepPt,
                                                    rtl = rtl
                                                ).getOrThrow().let { plan ->
                                                    context.getString(R.string.pdf_tools_booklet_success, plan.sheets.size)
                                                }
                                            }
                                        }
                                    }
                                }
                                isProcessing = false
                                res.fold(
                                    onSuccess = { (newDocId, msg) -> onGenerated(newDocId, msg) },
                                    onFailure = { err ->
                                        errorMessage = err.message ?: context.getString(R.string.pdf_tools_error_generic)
                                    }
                                )
                            }
                        }
                    ) {
                        Text(
                            when (selectedTab) {
                                0 -> stringResource(R.string.pdf_tools_action_extract)
                                1 -> stringResource(R.string.pdf_tools_action_merge)
                                else -> stringResource(R.string.pdf_tools_action_booklet)
                            }
                        )
                    }
                }
            }
        }
    }
}

private suspend fun saveGeneratedPdf(
    filesDir: File,
    sourceDoc: DocumentEntity,
    repository: DocumentRepository,
    titleSuffix: String,
    fileSuffix: String,
    generate: (File) -> String
): Result<Pair<String, String>> {
    val newDocId = UUID.randomUUID().toString()
    val pdfDir = File(filesDir, "pdfs").also { it.mkdirs() }
    val destFile = File(pdfDir, "$newDocId.pdf")
    return try {
        val message = generate(destFile)
        val coverDir = File(filesDir, "covers").also { it.mkdirs() }
        PdfCoverUtil.generateCover(destFile, File(coverDir, "$newDocId.jpg"))

        val baseTitle = sourceDoc.title.ifBlank {
            sourceDoc.fileName.removeSuffix(".pdf").removeSuffix(".PDF")
        }
        val baseFileName = sourceDoc.fileName.removeSuffix(".pdf").removeSuffix(".PDF")
        val newDoc = DocumentEntity(
            id = newDocId,
            fileName = "${baseFileName}_${fileSuffix}.pdf",
            title = "$baseTitle ($titleSuffix)",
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
        Result.success(newDocId to message)
    } catch (e: Exception) {
        runCatching { destFile.delete() }
        Result.failure(e)
    }
}
