package br.com.jotdown.ui.screens.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.StickyNote2
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import br.com.jotdown.R
import br.com.jotdown.data.entity.AnnotationEntity
import br.com.jotdown.data.entity.HighlightEntity
import br.com.jotdown.util.NoteCalloutUtil
import br.com.jotdown.util.NoteCalloutUtil.CalloutType
import br.com.jotdown.util.NoteCalloutUtil.NoteBlock

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AnnotationSheet(
    annotations: List<AnnotationEntity>,
    highlights: List<HighlightEntity>,
    pageOffset: Int,
    onDismiss: () -> Unit,
    onDelete: (Long) -> Unit,
    onGoToPage: (Int) -> Unit
) {
    var pendingDeleteId by remember { mutableStateOf<Long?>(null) }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth(0.85f).fillMaxHeight(0.8f),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier.fillMaxWidth().background(Color(0xFFF59E0B)).padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.AutoMirrored.Filled.StickyNote2, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.annot_sheet_title), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.common_close), tint = Color.White)
                    }
                }

                if (annotations.isEmpty() && highlights.isEmpty()) {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(Icons.AutoMirrored.Filled.StickyNote2, contentDescription = null, modifier = Modifier.size(48.dp), tint = Color.Gray.copy(alpha = 0.5f))
                            Spacer(Modifier.height(8.dp))
                            Text(stringResource(R.string.annot_sheet_empty), color = Color.Gray)
                        }
                    }
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (highlights.isNotEmpty()) {
                            item { SectionTitle(stringResource(R.string.reader_highlights)) }
                            items(highlights.sortedBy { it.page }) { hl ->
                                Card(
                                    modifier = Modifier.fillMaxWidth().clickable { onGoToPage(hl.page); onDismiss() },
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                                ) {
                                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(stringResource(R.string.reader_page_n, hl.page + pageOffset), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, fontSize = 12.sp)
                                        if (hl.text.isNotBlank()) Text(hl.text, fontSize = 14.sp)
                                        if (hl.note.isNotBlank()) Text(hl.note, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                        if (highlights.isNotEmpty() && annotations.isNotEmpty()) {
                            item { SectionTitle(stringResource(R.string.reader_annotations_postits)) }
                        }
                        items(annotations) { annot ->
                            Card(
                                modifier = Modifier.fillMaxWidth().clickable { onGoToPage(annot.page); onDismiss() },
                                colors = CardDefaults.cardColors(containerColor = Color(0xFFFEF3C7)),
                                elevation = CardDefaults.cardElevation(2.dp)
                            ) {
                                Column(modifier = Modifier.padding(12.dp)) {
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                                        Text(stringResource(R.string.reader_page_n, annot.page + pageOffset), fontWeight = FontWeight.Bold, color = Color(0xFFB45309), fontSize = 12.sp)
                                        IconButton(onClick = { pendingDeleteId = annot.id }) {
                                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.common_delete), tint = Color.Red.copy(alpha = 0.7f))
                                        }
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    AnnotationBody(annot.text)
                                }
                            }
                        }
                    }
                }
            }
        }
        pendingDeleteId?.let { id ->
            ConfirmDeleteDialog(R.string.annot_delete_confirm, onConfirm = { onDelete(id) }, onDismiss = { pendingDeleteId = null })
        }
    }

}

@Composable
private fun SectionTitle(text: String) {
    Text(text, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = MaterialTheme.colorScheme.outline)
}

@Composable
internal fun ConfirmDeleteDialog(
    @androidx.annotation.StringRes messageRes: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { Text(stringResource(messageRes)) },
        confirmButton = {
            TextButton(onClick = { onConfirm(); onDismiss() }) {
                Text(stringResource(R.string.common_delete), color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
        }
    )
}

@Composable
private fun AnnotationBody(raw: String) {
    val blocks = remember(raw) { NoteCalloutUtil.parseBlocks(raw) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        blocks.forEach { block ->
            when (block) {
                is NoteBlock.TextBlock -> Text(block.text, color = Color.Black, fontSize = 14.sp)
                is NoteBlock.CalloutBlock -> CalloutCard(block)
            }
        }
    }
}

@Composable
private fun CalloutCard(block: NoteBlock.CalloutBlock) {
    val (accent, tint) = when (block.type) {
        CalloutType.NOTE -> Color(0xFF2563EB) to Color(0x142563EB)
        CalloutType.QUOTE -> Color(0xFF6B7280) to Color(0x144B5563)
        CalloutType.TIP -> Color(0xFF059669) to Color(0x14059669)
        CalloutType.QUESTION -> Color(0xFF7C3AED) to Color(0x147C3AED)
        CalloutType.WARNING -> Color(0xFFDC2626) to Color(0x14DC2626)
    }
    val label = if (block.title != null) "${block.type.name} · ${block.title}" else block.type.name
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(tint)
            .height(IntrinsicSize.Min)
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .fillMaxHeight()
                .background(accent)
        )
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            Text(
                text = label,
                color = accent,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp
            )
            if (block.body.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = block.body,
                    color = Color(0xFF1F2937),
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
            }
        }
    }
}
