package br.com.jotdown.ui.viewmodel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.*
import br.com.jotdown.JotdownApplication
import br.com.jotdown.R
import br.com.jotdown.data.dao.DocumentSummary
import br.com.jotdown.data.entity.DocumentEntity
import br.com.jotdown.data.repository.DocumentRepository
import br.com.jotdown.data.entity.FolderEntity
import br.com.jotdown.data.sync.CloudFileInfo
import br.com.jotdown.util.LibrarySearchFilterUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.flow.flatMap
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/** UI model for a PDF that lives in the user's configured Drive folder. */
data class DriveDocumentUiItem(
    val driveFileId: String,
    val name: String,
    val sizeBytes: Long,
    val isFolder: Boolean = false,
    val mimeType: String = "",
    /** Non-null when this file has already been downloaded and imported locally. */
    val localDocId: String? = null,
    /** 0-100 while downloading, null when idle. */
    val downloadProgress: Int? = null
)

class LibraryViewModel(private val repository: DocumentRepository, private val application: JotdownApplication) : ViewModel() {
    val syncWorkInfo = application.syncManager.getSyncWorkInfo()

    private val _currentFolder = MutableStateFlow<FolderEntity?>(null)
    val currentFolder: StateFlow<FolderEntity?> = _currentFolder.asStateFlow()

    private val _currentFilter = MutableStateFlow("Tudo")
    val currentFilter: StateFlow<String> = _currentFilter.asStateFlow()

    private val _currentTab = MutableStateFlow("Tudo")
    val currentTab: StateFlow<String> = _currentTab.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val validSortOrders = setOf("Recentes", "A-Z", "Z-A", "Fichamentos", "Favoritos")
    private val libraryPrefs = application.getSharedPreferences("library_prefs", Context.MODE_PRIVATE)

    private val _sortOrder = MutableStateFlow(
        libraryPrefs.getString("sort_order", "Recentes")?.takeIf { it in validSortOrders } ?: "Recentes"
    )
    val sortOrder: StateFlow<String> = _sortOrder.asStateFlow()

    fun isCloudConnected(): Boolean = listOf(application.syncProvider, application.oneDriveProvider)
        .any { it.getSignedInAccountEmail(application) != null }

    fun setSearchQuery(query: String) { _searchQuery.value = query }
    fun setSortOrder(order: String) {
        val safeOrder = if (order in validSortOrders) order else "Recentes"
        _sortOrder.value = safeOrder
        libraryPrefs.edit().putString("sort_order", safeOrder).apply()
    }

    fun setFilter(filter: String) {
        _currentFilter.value = filter
        if (filter != "Tudo") _currentFolder.value = null
    }

    val folders: StateFlow<List<FolderEntity>> = repository.getAllFolders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val availableTags: StateFlow<List<String>> = repository.getAllDocumentSummaries()
        .map { docs -> docs.flatMap { it.labels.split(",").map { t -> t.trim() }.filter { t -> t.isNotEmpty() } }.distinct().sorted() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(ExperimentalCoroutinesApi::class)
    val displayDocuments: StateFlow<List<DocumentSummary>> = combine(
        _currentFilter, _currentFolder, _currentTab, _searchQuery, _sortOrder
    ) { filter, folder, tab, query, sort ->
        Tuple5(filter, folder, tab, query, sort)
    }.flatMapLatest { (filter, folder, tab, query, sort) ->
        val rawDocs = when {
            filter == "Recentes" -> repository.getAllDocumentSummaries()
            filter == "Favoritos" -> repository.getFavoriteDocumentSummaries()
            filter == "Lixo" -> repository.getTrashedDocumentSummaries()
            filter.startsWith("Tag:") -> {
                val tag = filter.removePrefix("Tag:")
                repository.getAllDocumentSummaries().map { list -> list.filter { it.labels.split(",").map { l -> l.trim() }.contains(tag) } }
            }
            filter.startsWith("Status:") -> {
                val status = filter.removePrefix("Status:")
                repository.getAllDocumentSummaries().map { list -> list.filter { it.readingStatus == status } }
            }
            // Na raiz, a busca também alcança o que está dentro das pastas.
            folder == null && query.isNotBlank() -> repository.getAllDocumentSummaries()
            else -> repository.getDocumentSummariesByFolder(folder?.id)
        }
        
        rawDocs.map { list ->
            // Filtro por Tab
            var filtered = when (tab) {
                "PDF" -> list.filter { it.docType != "nota" } 
                "Nota" -> list.filter { it.docType == "nota" || it.annotationCount > 0 || it.highlightCount > 0 }
                "Pasta" -> if (folder == null) emptyList() else list
                "Drive"  -> emptyList() // Drive tab uses its own driveDocuments flow
                else -> list
            }
            
            // Filtro por Busca
            if (query.isNotBlank()) {
                val parsed = LibrarySearchFilterUtil.parse(query)
                filtered = filtered.filter {
                    LibrarySearchFilterUtil.matches(
                        query = parsed,
                        title = it.title,
                        fileName = it.fileName,
                        authorText = "${it.authorFirstName} ${it.authorLastName}".trim(),
                        year = it.year,
                        labels = it.labels,
                        readingStatus = it.readingStatus,
                        docType = it.docType
                    )
                }
            }
            
            // Ordenação
            when (sort) {
                "A-Z" -> filtered.sortedBy { it.title.ifBlank { it.fileName }.lowercase() }
                "Z-A" -> filtered.sortedByDescending { it.title.ifBlank { it.fileName }.lowercase() }
                "Fichamentos" -> filtered.sortedByDescending { it.highlightCount + it.annotationCount }
                "Favoritos" -> filtered.sortedWith(compareByDescending<DocumentSummary> { it.isFavorite }.thenByDescending { it.dateAdded })
                else -> filtered.sortedByDescending { maxOf(it.lastOpenedAt, it.dateAdded) } // "Recentes"
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Whole trash, regardless of search/tab: what emptyTrash() deletes. */
    val trashCount: StateFlow<Int> = repository.getTrashedDocumentSummaries().map { it.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    private data class Tuple5<A, B, C, D, E>(val a: A, val b: B, val c: C, val d: D, val e: E)

    fun enterFolder(folder: FolderEntity?) { _currentFolder.value = folder }
    fun setTab(tab: String) { _currentTab.value = tab }

    fun renameFolder(id: Long, newName: String) = viewModelScope.launch { repository.renameFolder(id, newName) }
    fun renameDocument(id: String, newTitle: String) = viewModelScope.launch { repository.renameDocument(id, newTitle) }
    fun updateLabels(id: String, labels: String) = viewModelScope.launch { repository.updateDocumentLabels(id, labels) }

    fun renameTagGlobally(oldTag: String, newTag: String) = viewModelScope.launch {
        withContext(Dispatchers.IO) {
            try {
                val allDocs = repository.getAllDocumentSummaries().first()
                allDocs.forEach { doc ->
                    if (doc.labels.contains(oldTag, ignoreCase = true)) {
                        val tags = doc.labels.split(",").map { it.trim() }.filter { it.isNotEmpty() }
                        val newTagsList = tags.map { if (it.equals(oldTag, ignoreCase = true)) newTag else it }
                        val finalTags = newTagsList.joinToString(", ")
                        repository.updateDocumentLabels(doc.id, finalTags)
                    }
                }
            } catch (e: Exception) { e.printStackTrace() }
        }
    }

    private var isMerging = false

    fun mergeIntoFolder(doc1Id: String, doc2Id: String) = viewModelScope.launch {
        if (isMerging) return@launch
        isMerging = true
        try {
            val folderId = repository.insertFolder(FolderEntity(name = application.getString(R.string.new_folder_name)))
            repository.setDocumentFolder(doc1Id, folderId)
            repository.setDocumentFolder(doc2Id, folderId)
        } finally {
            isMerging = false
        }
    }

    /** Creates the folder and, when a document is given, moves it there. */
    fun createFolder(name: String, docId: String? = null) = viewModelScope.launch {
        val folderId = repository.insertFolder(FolderEntity(name = name))
        if (docId != null) repository.setDocumentFolder(docId, folderId)
    }

    fun moveToFolder(docId: String, folderId: Long) = viewModelScope.launch { repository.setDocumentFolder(docId, folderId) }
    fun removeFromFolder(docId: String) = viewModelScope.launch { repository.setDocumentFolder(docId, null) }

    fun deleteCurrentFolder() = viewModelScope.launch {
        val folder = _currentFolder.value ?: return@launch
        deleteFolderKeepingContents(folder.id)
        _currentFolder.value = null
    }

    /**
     * Apaga a pasta sem apagar o conteúdo: primeiro solta os documentos
     * (folderId = NULL) e só então remove a pasta. Invertida, a ordem deixaria
     * documentos apontando para uma pasta inexistente — sumiriam da biblioteca.
     */
    fun deleteFolder(folderId: Long) = viewModelScope.launch {
        deleteFolderKeepingContents(folderId)
        if (_currentFolder.value?.id == folderId) _currentFolder.value = null
    }

    private suspend fun deleteFolderKeepingContents(folderId: Long) {
        repository.clearFolder(folderId)
        repository.deleteFolder(folderId)
    }

    fun toggleFavorite(id: String, isFavorite: Boolean) = viewModelScope.launch { repository.updateFavoriteStatus(id, isFavorite) }
    fun toggleLocked(id: String, isLocked: Boolean) = viewModelScope.launch { repository.updateLockedStatus(id, isLocked) }
    fun moveToTrash(id: String) = viewModelScope.launch { repository.updateTrashStatus(id, true); repository.setDocumentFolder(id, null) }
    fun restoreFromTrash(id: String) = viewModelScope.launch { repository.updateTrashStatus(id, false) }

    // ── Drive Library ────────────────────────────────────────────────────────

    private val _driveDocuments = MutableStateFlow<List<DriveDocumentUiItem>>(emptyList())
    val driveDocuments: StateFlow<List<DriveDocumentUiItem>> = _driveDocuments.asStateFlow()

    private val _driveLoading = MutableStateFlow(false)
    val driveLoading: StateFlow<Boolean> = _driveLoading.asStateFlow()

    private val _driveError = MutableStateFlow<String?>(null)
    val driveError: StateFlow<String?> = _driveError.asStateFlow()

    private var driveRootId: String? = null

    private val _drivePath = MutableStateFlow<List<CloudFileInfo>>(emptyList())
    val drivePath: StateFlow<List<CloudFileInfo>> = _drivePath.asStateFlow()

    /** The cloud that owns the library folder chosen in Settings ("onedrive" or Google). */
    private fun libraryProvider(context: Context) =
        if (context.getSharedPreferences("jotdown_drive", Context.MODE_PRIVATE)
                .getString("provider", null) == "onedrive"
        ) application.oneDriveProvider else application.syncProvider

    fun loadDriveDocuments(context: Context) = viewModelScope.launch {
        val prefs = context.getSharedPreferences("jotdown_drive", Context.MODE_PRIVATE)
        val rootFolderId = prefs.getString("folder_id", null)
        if (rootFolderId == null) {
            _driveError.value = application.getString(R.string.err_drive_not_configured)
            return@launch
        }
        // Library folder (or cloud) changed in Settings: the old subfolder path no longer applies.
        if (rootFolderId != driveRootId) {
            driveRootId = rootFolderId
            _drivePath.value = emptyList()
        }
        val currentFolderId = _drivePath.value.lastOrNull()?.id ?: rootFolderId

        _driveLoading.value = true
        _driveError.value = null
        val result = withContext(Dispatchers.IO) {
            libraryProvider(context).listCloudDocuments(context, currentFolderId)
        }
        result.fold(
            onSuccess = { files ->
                val items = withContext(Dispatchers.IO) {
                    // Uma query em lote em vez de uma por arquivo (blocos de 900 respeitam
                    // o limite de variáveis do SQLite)
                    val localByDriveId = files.map { it.id }.chunked(900)
                        .flatMap { repository.getDocumentsByDriveFileIds(it) }
                        .associateBy { it.driveFileId }
                    files.map { file ->
                        DriveDocumentUiItem(
                            driveFileId = file.id,
                            name = file.name,
                            sizeBytes = file.sizeBytes,
                            isFolder = file.isFolder,
                            mimeType = file.mimeType,
                            localDocId = localByDriveId[file.id]?.id
                        )
                    }
                }
                _driveDocuments.value = items
            },
            onFailure = { e ->
                _driveError.value = application.getString(R.string.err_drive_list, e.message ?: "")
            }
        )
        _driveLoading.value = false
    }

    fun navigateIntoDriveFolder(context: Context, folderId: String, folderName: String) {
        val newPath = _drivePath.value.toMutableList()
        newPath.add(CloudFileInfo(id = folderId, name = folderName, sizeBytes = 0L, isFolder = true))
        _drivePath.value = newPath
        loadDriveDocuments(context)
    }

    fun navigateDriveUp(context: Context) {
        if (_drivePath.value.isNotEmpty()) {
            val newPath = _drivePath.value.toMutableList()
            // removeAt em vez de removeLast(): com compileSdk 35, removeLast() resolve para
            // java.util.List.removeLast (API 35+) e crasha com NoSuchMethodError em Android <15
            newPath.removeAt(newPath.lastIndex)
            _drivePath.value = newPath
            loadDriveDocuments(context)
        }
    }

    /**
     * Downloads a Drive PDF to local storage, generates a cover thumbnail, saves it in Room,
     * and calls [onComplete] with the new local document ID upon success.
     */
    fun importFromDrive(
        context: Context,
        item: DriveDocumentUiItem,
        onComplete: (docId: String) -> Unit
    ) = viewModelScope.launch {
        updateDriveProgress(item.driveFileId, 0)
        val result = withContext(Dispatchers.IO) {
            try {
                val docId = UUID.randomUUID().toString()
                
                val ext = when {
                    item.name.endsWith(".txt", ignoreCase = true) -> "txt"
                    item.name.endsWith(".md", ignoreCase = true) -> "md"
                    item.name.endsWith(".pdf", ignoreCase = true) -> "pdf"
                    // Sem extensão no nome: decide pelo mimeType reportado pelo Drive,
                    // senão um text/plain sem extensão seria salvo e aberto como PDF
                    item.mimeType == "text/plain" -> "txt"
                    item.mimeType == "text/markdown" || item.mimeType == "text/x-markdown" -> "md"
                    else -> "pdf"
                }
                
                val destDir = File(context.filesDir, if (ext == "pdf") "pdfs" else "docs").also { it.mkdirs() }
                val destFile = File(destDir, "$docId.$ext")
                
                libraryProvider(context).downloadDriveFile(
                    context = context,
                    fileId = item.driveFileId,
                    destFile = destFile,
                    onProgress = { progress -> updateDriveProgress(item.driveFileId, progress) }
                ).getOrThrow()

                if (ext == "pdf") {
                    val coverDir = File(context.filesDir, "covers").also { it.mkdirs() }
                    br.com.jotdown.util.PdfCoverUtil.generateCover(destFile, File(coverDir, "$docId.jpg"))
                }

                val cleanTitle = item.name.removeSuffix(".$ext").removeSuffix(".${ext.uppercase()}")
                repository.saveDocument(
                    DocumentEntity(
                        id = docId,
                        fileName = item.name,
                        title = cleanTitle,
                        dateAdded = System.currentTimeMillis(),
                        pdfFilePath = destFile.absolutePath,
                        driveFileId = item.driveFileId
                    )
                )
                Result.success(docId)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
        result.fold(
            onSuccess = { docId ->
                _driveDocuments.value = _driveDocuments.value.map {
                    if (it.driveFileId == item.driveFileId) it.copy(localDocId = docId, downloadProgress = null) else it
                }
                onComplete(docId)
            },
            onFailure = { e ->
                _driveError.value = application.getString(R.string.err_drive_download, e.message ?: "")
                updateDriveProgress(item.driveFileId, null)
            }
        )
    }

    private fun updateDriveProgress(driveFileId: String, progress: Int?) {
        _driveDocuments.value = _driveDocuments.value.map {
            if (it.driveFileId == driveFileId) it.copy(downloadProgress = progress) else it
        }
    }

    // ── Local Import ─────────────────────────────────────────────────────────

    fun importPdf(context: Context, uri: Uri) = viewModelScope.launch {
        br.com.jotdown.util.PdfImportUtil.importFromUri(
            context = context,
            repository = repository,
            uri = uri,
            folderId = _currentFolder.value?.id,
            deduplicate = false
        )
    }

    // 📝 NOVO: Cria um PDF com pautas (estilo caderno) e suporte a templates
    fun createBlankNote(context: Context, title: String, template: String = "Pautado") = viewModelScope.launch {
        br.com.jotdown.util.QuickNoteUtil.createNotebook(
            context = context,
            repository = repository,
            title = title,
            template = template,
            folderId = _currentFolder.value?.id
        )
    }

    suspend fun resolveDocumentFile(context: Context, docId: String): File? = withContext(Dispatchers.IO) {
        val doc = repository.getDocumentById(docId) ?: return@withContext null
        val primary = doc.pdfFilePath.takeIf { it.isNotBlank() }?.let { File(it) }
        val fallback = File(context.filesDir, "pdfs/${doc.id}.pdf")
        when {
            primary != null && primary.exists() -> primary
            fallback.exists() -> fallback
            else -> null
        }
    }

    fun deleteDocument(context: Context, id: String) = viewModelScope.launch {
        withContext(Dispatchers.IO) {
            deleteDocumentResources(context, id)
        }
    }

    fun emptyTrash(context: Context) = viewModelScope.launch {
        withContext(Dispatchers.IO) {
            val trashed = repository.getTrashedDocumentSummaries().first()
            trashed.forEach { doc ->
                deleteDocumentResources(context, doc.id)
            }
        }
    }

    private suspend fun deleteDocumentResources(context: Context, id: String) {
        val doc = repository.getDocumentById(id)
        doc?.pdfFilePath?.let { File(it).delete() }

        repository.getAudioRecordingsListForDocument(id).forEach { rec ->
            runCatching { File(rec.filePath).delete() }
        }
        runCatching { File(context.filesDir, "audio/$id").deleteRecursively() }

        val fallbackPdfFile = File(context.filesDir, "pdfs/$id.pdf")
        if (fallbackPdfFile.exists()) fallbackPdfFile.delete()
        val fallbackTxtFile = File(context.filesDir, "docs/$id.txt")
        if (fallbackTxtFile.exists()) fallbackTxtFile.delete()
        val fallbackMdFile = File(context.filesDir, "docs/$id.md")
        if (fallbackMdFile.exists()) fallbackMdFile.delete()

        val coverFile = File(context.filesDir, "covers/$id.jpg")
        if (coverFile.exists()) coverFile.delete()

        context.getSharedPreferences("pdf_prefs", Context.MODE_PRIVATE).edit()
            .remove("last_$id")
            .remove("anchor_$id")
            .remove("scroll_offset_$id")
            .remove("page_offset_$id")
            .remove("pages_$id")
            .apply()

        repository.deleteDocument(id)
    }

    fun exportBackup(context: Context) = viewModelScope.launch { br.com.jotdown.util.BackupUtil.exportBackup(context) }
    fun importBackup(context: Context, uri: Uri) = viewModelScope.launch { br.com.jotdown.util.BackupUtil.importBackup(context, uri) }
    
    suspend fun getBackupFile(context: Context): File? = br.com.jotdown.util.BackupUtil.getBackupFileForSaving(context)
    fun saveBackupToUri(context: Context, sourceFile: File, uri: Uri) = viewModelScope.launch {
        br.com.jotdown.util.BackupUtil.saveBackupToUri(context, sourceFile, uri)
    }

    fun updateReadingStatus(id: String, status: String) = viewModelScope.launch {
        repository.updateReadingStatus(id, status)
    }

}

class LibraryViewModelFactory(
    private val repository: DocumentRepository,
    private val application: br.com.jotdown.JotdownApplication
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(LibraryViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return LibraryViewModel(repository, application) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
