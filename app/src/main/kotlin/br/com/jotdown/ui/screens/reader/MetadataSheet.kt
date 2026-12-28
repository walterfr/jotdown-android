package br.com.jotdown.ui.screens.reader

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.OpenInNew
import br.com.jotdown.ui.theme.Indigo600
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import br.com.jotdown.R
import br.com.jotdown.data.entity.DocumentEntity
import br.com.jotdown.data.entity.HighlightEntity
import br.com.jotdown.data.entity.authors
import br.com.jotdown.ui.viewmodel.MetadataImportStatus
import br.com.jotdown.util.NoteLinkUtil
import java.io.File
import java.io.FileOutputStream

data class MetadataParams(
    val docType: String,
    val authorLastName: String,
    val authorFirstName: String,
    val title: String,
    val subtitle: String,
    val edition: String,
    val city: String,
    val publisher: String,
    val year: String,
    val journal: String,
    val volume: String,
    val pages: String,
    val url: String,
    val accessDate: String,
    val doi: String = "",
    val isbn: String = "",
    val coAuthors: String = ""
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MetadataSheet(
    document: DocumentEntity?, highlights: List<HighlightEntity>, pageOffset: Int,
    onSave: (MetadataParams) -> Unit, onUpdateHighlight: (Long, String) -> Unit, onDeleteHighlight: (Long) -> Unit, onDismiss: () -> Unit,
    onImportDOI: (String) -> Unit = {}, doiImportStatus: MetadataImportStatus? = null,
    onImportISBN: (String) -> Unit = {}, isbnImportStatus: MetadataImportStatus? = null,
    onEditHighlightNote: (Long) -> Unit = {}
) {
    val context = LocalContext.current
    var docType by remember { mutableStateOf(document?.docType?.takeIf { it.isNotBlank() } ?: "Livro / Monografia") }
    var authorLastName by remember { mutableStateOf(document?.authorLastName ?: "") }
    var authorFirstName by remember { mutableStateOf(document?.authorFirstName ?: "") }
    var coAuthors by remember { mutableStateOf(document?.coAuthors ?: "") }
    var title by remember { mutableStateOf(document?.title ?: "") }
    var subtitle by remember { mutableStateOf(document?.subtitle ?: "") }
    var edition by remember { mutableStateOf(document?.edition ?: "") }
    var city by remember { mutableStateOf(document?.city ?: "") }
    var publisher by remember { mutableStateOf(document?.publisher ?: "") }
    var year by remember { mutableStateOf(document?.year ?: "") }
    var journal by remember { mutableStateOf(document?.journal ?: "") }
    var volume by remember { mutableStateOf(document?.volume ?: "") }
    var pages by remember { mutableStateOf(document?.pages ?: "") }
    var url by remember { mutableStateOf(document?.url ?: "") }
    var accessDate by remember { mutableStateOf(document?.accessDate ?: "") }
    var doiInput by remember { mutableStateOf(document?.doi ?: "") }
    var isbnInput by remember { mutableStateOf(document?.isbn ?: "") }

    // Importar DOI/ISBN regrava o documento: só troca o que a importação mudou, sem apagar o que foi digitado.
    var loaded by remember { mutableStateOf(document) }
    LaunchedEffect(document) {
        document?.let {
            val old = loaded
            if (it.docType.isNotBlank() && it.docType != old?.docType) docType = it.docType
            if (it.authorLastName != old?.authorLastName) authorLastName = it.authorLastName
            if (it.authorFirstName != old?.authorFirstName) authorFirstName = it.authorFirstName
            if (it.coAuthors != old?.coAuthors) coAuthors = it.coAuthors
            if (it.title != old?.title) title = it.title
            if (it.subtitle != old?.subtitle) subtitle = it.subtitle
            if (it.edition != old?.edition) edition = it.edition
            if (it.city != old?.city) city = it.city
            if (it.publisher != old?.publisher) publisher = it.publisher
            if (it.year != old?.year) year = it.year
            if (it.journal != old?.journal) journal = it.journal
            if (it.volume != old?.volume) volume = it.volume
            if (it.pages != old?.pages) pages = it.pages
            if (it.url != old?.url) url = it.url
            if (it.accessDate != old?.accessDate) accessDate = it.accessDate
            if (it.doi.isNotBlank() && it.doi != old?.doi) doiInput = it.doi
            if (it.isbn.isNotBlank() && it.isbn != old?.isbn) isbnInput = it.isbn
            loaded = it
        }
    }

    var expandedType by remember { mutableStateOf(false) }
    val typeOptions = listOf("Livro / Monografia", "Cap\u00edtulo de Livro", "Artigo de Peri\u00f3dico", "Trabalho Acad\u00eamico", "Documento Jur\u00eddico")
    // Só as citações editadas: apagar uma ou anotar outra não descarta as edições das demais.
    val editableHighlights = remember { mutableStateMapOf<Long, String>() }

    // 🛡️ MOTOR ABNT & APA 7
    val currentDocEntity = remember(document, docType, authorLastName, authorFirstName, coAuthors, title, subtitle, edition, city, publisher, year, journal, volume, pages, url, accessDate, doiInput, isbnInput) {
        document?.copy(
            docType = docType, authorLastName = authorLastName, authorFirstName = authorFirstName,
            title = title, subtitle = subtitle, edition = edition, city = city, publisher = publisher,
            year = year, journal = journal, volume = volume, pages = pages, url = url, accessDate = accessDate,
            doi = doiInput, isbn = isbnInput, coAuthors = coAuthors
        ) ?: DocumentEntity(
            id = "", fileName = "", title = title, dateAdded = 0L, pdfFilePath = "",
            docType = docType, authorLastName = authorLastName, authorFirstName = authorFirstName,
            subtitle = subtitle, edition = edition, city = city, publisher = publisher,
            year = year, journal = journal, volume = volume, pages = pages, url = url, accessDate = accessDate,
            doi = doiInput, isbn = isbnInput, coAuthors = coAuthors
        )
    }

    val markdownPreview = buildString {
        val ref = br.com.jotdown.util.AbntUtil.format(currentDocEntity)
        val apaRef = br.com.jotdown.util.CitationUtil.formatApa(currentDocEntity)

        append("## Fichamento\n\n**Referência (ABNT):** $ref\n\n**Referência (APA 7ª ed.):** $apaRef\n\n## Destaques\n")
        
        // NBR 10520: up to three surnames separated by ";", four or more → first + "et al."
        val surnames = currentDocEntity.authors.map { it.last }
        val citationName = when {
            docType == "Documento Jur\u00eddico" -> authorLastName.uppercase()
            surnames.size > 3 -> "${surnames.first()} et al."
            else -> surnames.joinToString("; ")
        }
        val citationYear = if (year.isNotBlank()) year else "S.d."

        highlights.forEachIndexed { index, h ->
            val text = editableHighlights[h.id] ?: h.text
            // 🛡️ PADRÃO DE CITAÇÃO EXATO: (Sobrenome, Ano, p. X)
            append("[${index + 1}] > $text (${if (citationName.isBlank()) "" else "$citationName, "}$citationYear, p. ${h.page + pageOffset})\n\n")
            // Fichamento da citação, logo abaixo do trecho que o motivou.
            if (h.note.isNotBlank()) append("${h.note}\n\n")
        }
    }

    val hasUnsavedChanges = document != null && (
        currentDocEntity != document.copy(docType = document.docType.ifBlank { "Livro / Monografia" }) ||
            highlights.any { h -> editableHighlights[h.id]?.let { it != h.text } == true }
        )
    var confirmDiscard by remember { mutableStateOf(false) }
    var pendingDeleteId by remember { mutableStateOf<Long?>(null) }
    val requestDismiss = { if (hasUnsavedChanges) confirmDiscard = true else onDismiss() }
    val saveAndClose = {
        highlights.forEach { h -> val newText = editableHighlights[h.id]; if (newText != null && newText != h.text) { onUpdateHighlight(h.id, newText) } }
        onSave(MetadataParams(docType, authorLastName, authorFirstName, title, subtitle, edition, city, publisher, year, journal, volume, pages, url, accessDate, doiInput, isbnInput, coAuthors))
        onDismiss()
    }

    Dialog(onDismissRequest = requestDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxWidth(0.95f).fillMaxHeight(0.95f), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(modifier = Modifier.fillMaxWidth().background(Color(0xFF1E1B4B)).padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Folder, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp)); Spacer(modifier = Modifier.width(8.dp))
                        Text(stringResource(R.string.meta_title), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                    IconButton(onClick = requestDismiss) { Icon(Icons.Default.Close, contentDescription = stringResource(R.string.common_close), tint = Color.White) }
                }

                Column(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp)) {
                    Text(stringResource(R.string.meta_abnt_reference), color = Color.Gray, fontSize = 12.sp, fontWeight = FontWeight.Bold); Spacer(Modifier.height(8.dp))

                    ExposedDropdownMenuBox(expanded = expandedType, onExpandedChange = { expandedType = !expandedType }, modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(value = stringResource(docTypeLabelRes(docType)), onValueChange = {}, readOnly = true, label = { Text(stringResource(R.string.meta_publication_type)) }, trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expandedType) }, colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(), modifier = Modifier.menuAnchor().fillMaxWidth())
                        ExposedDropdownMenu(expanded = expandedType, onDismissRequest = { expandedType = false }) { typeOptions.forEach { selectionOption -> DropdownMenuItem(text = { Text(stringResource(docTypeLabelRes(selectionOption))) }, onClick = { docType = selectionOption; expandedType = false }) } }
                    }; Spacer(Modifier.height(16.dp))

                    // 🛡️ FORMULÁRIO CAMALEÃO: Muda de acordo com o tipo escolhido
                    when (docType) {
                        "Artigo de Peri\u00f3dico" -> {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { OutlinedTextField(value = authorLastName, onValueChange = { authorLastName = it }, label = { Text(stringResource(R.string.meta_last_name)) }, modifier = Modifier.weight(1f)); OutlinedTextField(value = authorFirstName, onValueChange = { authorFirstName = it }, label = { Text(stringResource(R.string.meta_first_name)) }, modifier = Modifier.weight(1f)) }; Spacer(Modifier.height(8.dp))
                            CoAuthorsField(coAuthors) { coAuthors = it }; Spacer(Modifier.height(8.dp))
                            OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text(stringResource(R.string.meta_article_title)) }, modifier = Modifier.fillMaxWidth()); Spacer(Modifier.height(8.dp))
                            OutlinedTextField(value = journal, onValueChange = { journal = it }, label = { Text(stringResource(R.string.meta_journal_title)) }, modifier = Modifier.fillMaxWidth()); Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { OutlinedTextField(value = city, onValueChange = { city = it }, label = { Text(stringResource(R.string.meta_city)) }, modifier = Modifier.weight(1f)); OutlinedTextField(value = volume, onValueChange = { volume = it }, label = { Text(stringResource(R.string.meta_volume)) }, modifier = Modifier.weight(1f)) }; Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { OutlinedTextField(value = edition, onValueChange = { edition = it }, label = { Text(stringResource(R.string.meta_number)) }, modifier = Modifier.weight(1f)); OutlinedTextField(value = pages, onValueChange = { pages = it }, label = { Text(stringResource(R.string.meta_pages_range)) }, modifier = Modifier.weight(1f)); OutlinedTextField(value = year, onValueChange = { year = it }, label = { Text(stringResource(R.string.meta_date_year)) }, modifier = Modifier.weight(1f)) }
                        }
                        "Cap\u00edtulo de Livro" -> {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { OutlinedTextField(value = authorLastName, onValueChange = { authorLastName = it }, label = { Text(stringResource(R.string.meta_last_name_chapter)) }, modifier = Modifier.weight(1f)); OutlinedTextField(value = authorFirstName, onValueChange = { authorFirstName = it }, label = { Text(stringResource(R.string.meta_first_name)) }, modifier = Modifier.weight(1f)) }; Spacer(Modifier.height(8.dp))
                            CoAuthorsField(coAuthors) { coAuthors = it }; Spacer(Modifier.height(8.dp))
                            OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text(stringResource(R.string.meta_chapter_title)) }, modifier = Modifier.fillMaxWidth()); Spacer(Modifier.height(8.dp))
                            OutlinedTextField(value = subtitle, onValueChange = { subtitle = it }, label = { Text(stringResource(R.string.meta_book_author)) }, modifier = Modifier.fillMaxWidth()); Spacer(Modifier.height(8.dp))
                            OutlinedTextField(value = journal, onValueChange = { journal = it }, label = { Text(stringResource(R.string.meta_book_title)) }, modifier = Modifier.fillMaxWidth()); Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { OutlinedTextField(value = edition, onValueChange = { edition = it }, label = { Text(stringResource(R.string.meta_edition)) }, modifier = Modifier.weight(1f)); OutlinedTextField(value = city, onValueChange = { city = it }, label = { Text(stringResource(R.string.meta_location)) }, modifier = Modifier.weight(1f)) }; Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { OutlinedTextField(value = publisher, onValueChange = { publisher = it }, label = { Text(stringResource(R.string.meta_publisher)) }, modifier = Modifier.weight(1f)); OutlinedTextField(value = year, onValueChange = { year = it }, label = { Text(stringResource(R.string.meta_year)) }, modifier = Modifier.weight(1f)); OutlinedTextField(value = pages, onValueChange = { pages = it }, label = { Text(stringResource(R.string.meta_pagination)) }, modifier = Modifier.weight(1f)) }
                        }
                        "Trabalho Acad\u00eamico" -> {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { OutlinedTextField(value = authorLastName, onValueChange = { authorLastName = it }, label = { Text(stringResource(R.string.meta_last_name)) }, modifier = Modifier.weight(1f)); OutlinedTextField(value = authorFirstName, onValueChange = { authorFirstName = it }, label = { Text(stringResource(R.string.meta_first_name)) }, modifier = Modifier.weight(1f)) }; Spacer(Modifier.height(8.dp))
                            CoAuthorsField(coAuthors) { coAuthors = it }; Spacer(Modifier.height(8.dp))
                            OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text(stringResource(R.string.meta_work_title)) }, modifier = Modifier.fillMaxWidth()); Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { OutlinedTextField(value = journal, onValueChange = { journal = it }, label = { Text(stringResource(R.string.meta_degree_course)) }, modifier = Modifier.weight(1f)); OutlinedTextField(value = year, onValueChange = { year = it }, label = { Text(stringResource(R.string.meta_deposit_year)) }, modifier = Modifier.weight(1f)) }; Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { OutlinedTextField(value = publisher, onValueChange = { publisher = it }, label = { Text(stringResource(R.string.meta_institution)) }, modifier = Modifier.weight(1f)); OutlinedTextField(value = city, onValueChange = { city = it }, label = { Text(stringResource(R.string.meta_city)) }, modifier = Modifier.weight(1f)) }
                        }
                        "Documento Jur\u00eddico" -> {
                            OutlinedTextField(value = authorLastName, onValueChange = { authorLastName = it }, label = { Text(stringResource(R.string.meta_jurisdiction)) }, modifier = Modifier.fillMaxWidth()); Spacer(Modifier.height(8.dp))
                            OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text(stringResource(R.string.meta_law_title)) }, modifier = Modifier.fillMaxWidth()); Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { OutlinedTextField(value = edition, onValueChange = { edition = it }, label = { Text(stringResource(R.string.meta_number)) }, modifier = Modifier.weight(1f)); OutlinedTextField(value = year, onValueChange = { year = it }, label = { Text(stringResource(R.string.meta_date)) }, modifier = Modifier.weight(1f)) }; Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { OutlinedTextField(value = publisher, onValueChange = { publisher = it }, label = { Text(stringResource(R.string.meta_publication_data)) }, modifier = Modifier.weight(1f)); OutlinedTextField(value = city, onValueChange = { city = it }, label = { Text(stringResource(R.string.meta_location)) }, modifier = Modifier.weight(1f)) }
                        }
                        else -> { // Livro / Monografia
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { OutlinedTextField(value = authorLastName, onValueChange = { authorLastName = it }, label = { Text(stringResource(R.string.meta_last_name)) }, modifier = Modifier.weight(1f)); OutlinedTextField(value = authorFirstName, onValueChange = { authorFirstName = it }, label = { Text(stringResource(R.string.meta_first_name)) }, modifier = Modifier.weight(1f)) }; Spacer(Modifier.height(8.dp))
                            CoAuthorsField(coAuthors) { coAuthors = it }; Spacer(Modifier.height(8.dp))
                            OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text(stringResource(R.string.meta_opus_title)) }, modifier = Modifier.fillMaxWidth()); Spacer(Modifier.height(8.dp))
                            OutlinedTextField(value = subtitle, onValueChange = { subtitle = it }, label = { Text(stringResource(R.string.meta_subtitle)) }, modifier = Modifier.fillMaxWidth()); Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { OutlinedTextField(value = edition, onValueChange = { edition = it }, label = { Text(stringResource(R.string.meta_edition)) }, modifier = Modifier.weight(1f)); OutlinedTextField(value = city, onValueChange = { city = it }, label = { Text(stringResource(R.string.meta_city)) }, modifier = Modifier.weight(1f)) }; Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { OutlinedTextField(value = publisher, onValueChange = { publisher = it }, label = { Text(stringResource(R.string.meta_publisher)) }, modifier = Modifier.weight(1f)); OutlinedTextField(value = year, onValueChange = { year = it }, label = { Text(stringResource(R.string.meta_year)) }, modifier = Modifier.weight(1f)) }
                        }
                    }

                    Spacer(Modifier.height(16.dp))
                    Text(stringResource(R.string.meta_online_access), color = Color.Gray, fontSize = 12.sp, fontWeight = FontWeight.Bold); Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { OutlinedTextField(value = url, onValueChange = { url = it }, label = { Text(stringResource(R.string.meta_available_at)) }, modifier = Modifier.weight(1.5f)); OutlinedTextField(value = accessDate, onValueChange = { accessDate = it }, label = { Text(stringResource(R.string.meta_accessed_on)) }, modifier = Modifier.weight(1f)) }

                    Spacer(Modifier.height(16.dp))
                    Text(stringResource(R.string.doi_label), color = Color.Gray, fontSize = 12.sp, fontWeight = FontWeight.Bold); Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(value = doiInput, onValueChange = { doiInput = it }, label = { Text("e.g. 10.1038/nature12373") }, modifier = Modifier.weight(1f), singleLine = true)
                        Button(onClick = { if (doiInput.isNotBlank()) onImportDOI(doiInput) }, modifier = Modifier.height(56.dp)) { Text(stringResource(R.string.common_search)) }
                    }
                    val doiUrl = remember(doiInput) { NoteLinkUtil.normalizeDoiUrl(doiInput) }
                    if (doiUrl != null) {
                        TextButton(
                            onClick = {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(doiUrl)))
                                }
                            },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Default.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(doiUrl, fontSize = 12.sp, maxLines = 1)
                        }
                    }
                    ImportStatusText(doiImportStatus, R.string.meta_doi_not_found)

                    Spacer(Modifier.height(16.dp))
                    Text(stringResource(R.string.isbn_label), color = Color.Gray, fontSize = 12.sp, fontWeight = FontWeight.Bold); Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                        OutlinedTextField(value = isbnInput, onValueChange = { isbnInput = it }, label = { Text(stringResource(R.string.isbn_hint)) }, modifier = Modifier.weight(1f), singleLine = true)
                        Button(onClick = { if (isbnInput.isNotBlank()) onImportISBN(isbnInput) }, modifier = Modifier.height(56.dp)) { Text(stringResource(R.string.common_search)) }
                    }
                    ImportStatusText(isbnImportStatus, R.string.meta_isbn_not_found)

                    Spacer(Modifier.height(24.dp))
                    if (highlights.isNotEmpty()) {
                        Text(stringResource(R.string.meta_edit_quotes, highlights.size), color = Color.Gray, fontSize = 12.sp, fontWeight = FontWeight.Bold); Spacer(Modifier.height(8.dp))
                        highlights.forEachIndexed { index, h -> OutlinedTextField(value = editableHighlights[h.id] ?: h.text, onValueChange = { editableHighlights[h.id] = it }, label = { Text(stringResource(R.string.meta_quote_label, index + 1, h.page + pageOffset, h.page)) }, modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp), maxLines = 5, trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { onEditHighlightNote(h.id) }) { Icon(Icons.Default.EditNote, contentDescription = stringResource(R.string.highlight_note_title), tint = if (h.note.isNotBlank()) Indigo600 else Color.Gray) }
                                IconButton(onClick = { pendingDeleteId = h.id }) { Icon(Icons.Default.Close, contentDescription = stringResource(R.string.meta_delete), tint = Color.Red.copy(alpha = 0.8f)) }
                            }
                        }) }; Spacer(Modifier.height(16.dp))
                    }

                    Text(stringResource(R.string.meta_preview), color = Color.Gray, fontSize = 12.sp, fontWeight = FontWeight.Bold); Spacer(Modifier.height(8.dp))
                    Box(modifier = Modifier.fillMaxWidth().background(Color(0xFF0F172A), RoundedCornerShape(8.dp)).padding(16.dp)) { Text(markdownPreview, color = Color(0xFFE2E8F0), fontFamily = FontFamily.Monospace, fontSize = 12.sp) }
                }

                Column(modifier = Modifier.background(Color(0xFF1E1B4B)).padding(16.dp)) {
                    Button(onClick = saveAndClose, modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4F46E5))) { Text(stringResource(R.string.meta_save)) }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(onClick = { exportFile(context, title, markdownPreview, "pdf") }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 4.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF450a0a))) { Text(".PDF") }
                        Button(onClick = { exportFile(context, title, markdownPreview, "txt") }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 4.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF064E3B))) { Text(".TXT") }
                        Button(onClick = { exportFile(context, title, markdownPreview, "md") }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 4.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1E1B4B))) { Text(".MD") }
                        Button(onClick = {
                            val bib = br.com.jotdown.util.CitationUtil.toBibtex(currentDocEntity)
                            exportFile(context, title, bib, "bib")
                        }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 4.dp), colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF312E81))) { Text(".BIB") }
                    }
                }
            }
        }
        pendingDeleteId?.let { id ->
            ConfirmDeleteDialog(R.string.highlight_delete_confirm, onConfirm = { onDeleteHighlight(id) }, onDismiss = { pendingDeleteId = null })
        }
        if (confirmDiscard) {
            AlertDialog(
                onDismissRequest = { confirmDiscard = false },
                text = { Text(stringResource(R.string.meta_unsaved_confirm)) },
                confirmButton = { TextButton(onClick = saveAndClose) { Text(stringResource(R.string.common_save)) } },
                dismissButton = {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_discard), color = MaterialTheme.colorScheme.error) }
                }
            )
        }
    }
}

@Composable
private fun ImportStatusText(
    status: MetadataImportStatus?,
    @androidx.annotation.StringRes notFoundRes: Int
) {
    if (status == null) return
    Spacer(Modifier.height(8.dp))
    val (textRes, color) = when (status) {
        MetadataImportStatus.SEARCHING -> R.string.meta_import_searching to Color.Yellow
        MetadataImportStatus.SUCCESS -> R.string.meta_import_success to Color.Green
        MetadataImportStatus.NOT_FOUND -> notFoundRes to Color.Yellow
    }
    Text(stringResource(textRes), color = color, fontSize = 12.sp)
}

fun exportFile(context: Context, title: String, content: String, extension: String) {
    try {
        val fileName = (if (title.isBlank()) "fichamento" else title.replace(" ", "_")) + ".$extension"
        val file = File(context.cacheDir, fileName)
        if (extension == "pdf") {
            writeTextPdf(file, br.com.jotdown.util.ExportUtil.fichamentoToPlainText(content))
        } else {
            file.writeText(if (extension == "txt") br.com.jotdown.util.ExportUtil.fichamentoToPlainText(content) else content)
        }
        val uri = androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.provider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = if (extension == "md" || extension == "txt" || extension == "bib") "text/plain" else "application/pdf"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, context.getString(R.string.meta_export_chooser)))
    } catch (e: Exception) { e.printStackTrace() }
}

private fun writeTextPdf(file: File, content: String) {
    val pageWidth = 595
    val pageHeight = 842
    val margin = 48
    val usableWidth = pageWidth - margin * 2
    val usableHeight = pageHeight - margin * 2

    val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.BLACK
        textSize = 11f
    }
    val layout = StaticLayout.Builder
        .obtain(content, 0, content.length, paint, usableWidth)
        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
        .setIncludePad(false)
        .build()

    val pdfDoc = PdfDocument()
    try {
        var pageNumber = 1
        var startLine = 0
        while (startLine < layout.lineCount) {
            val pageTopY = layout.getLineTop(startLine)
            var endLine = startLine
            while (endLine < layout.lineCount && layout.getLineBottom(endLine) - pageTopY <= usableHeight) {
                endLine++
            }
            if (endLine == startLine) endLine = startLine + 1

            val contentHeightOnPage = layout.getLineBottom(endLine - 1) - pageTopY
            val pageInfo = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, pageNumber++).create()
            val page = pdfDoc.startPage(pageInfo)
            val canvas = page.canvas
            canvas.save()
            canvas.clipRect(
                margin.toFloat(),
                margin.toFloat(),
                (pageWidth - margin).toFloat(),
                (margin + contentHeightOnPage).toFloat()
            )
            canvas.translate(margin.toFloat(), (margin - pageTopY).toFloat())
            layout.draw(canvas)
            canvas.restore()
            pdfDoc.finishPage(page)

            startLine = endLine
        }
        FileOutputStream(file).use { pdfDoc.writeTo(it) }
    } finally {
        pdfDoc.close()
    }
}

/**
 * Mapeia a chave interna (estável, persistida em PT) do tipo de documento
 * para o recurso de string localizado exibido ao usuário.
 */
@androidx.annotation.StringRes
private fun docTypeLabelRes(docType: String): Int = when (docType) {
    "Capítulo de Livro"   -> R.string.doctype_chapter
    "Artigo de Periódico" -> R.string.doctype_article
    "Trabalho Acadêmico"  -> R.string.doctype_thesis
    "Documento Jurídico"  -> R.string.doctype_legal
    else                       -> R.string.doctype_book
}

@Composable
private fun CoAuthorsField(value: String, onValueChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onValueChange,
        label = { Text(stringResource(R.string.meta_co_authors)) },
        supportingText = { Text(stringResource(R.string.meta_co_authors_hint)) },
        modifier = Modifier.fillMaxWidth()
    )
}
