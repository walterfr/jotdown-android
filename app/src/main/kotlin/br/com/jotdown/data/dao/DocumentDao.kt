package br.com.jotdown.data.dao

import androidx.room.*
import br.com.jotdown.data.entity.DocumentEntity
import kotlinx.coroutines.flow.Flow

@Dao
@JvmSuppressWildcards
abstract class DocumentDao {
    @Query("SELECT * FROM documents ORDER BY dateAdded DESC")
    abstract fun getAllDocuments(): Flow<List<DocumentEntity>>

    @Query("UPDATE documents SET folderId = :folderId WHERE id = :docId")
    abstract suspend fun setDocumentFolder(docId: String, folderId: Long?): Int

    @Query("UPDATE documents SET folderId = NULL WHERE folderId = :folderId")
    abstract suspend fun clearFolder(folderId: Long): Int

    @Query("SELECT * FROM documents WHERE id = :id")
    abstract suspend fun getDocumentById(id: String): DocumentEntity?

    @Upsert
    abstract suspend fun upsertDocument(document: DocumentEntity): Long

    @Query("DELETE FROM documents WHERE id = :id")
    abstract suspend fun deleteDocument(id: String): Int

    @Query("UPDATE documents SET title = :newTitle WHERE id = :id")
    abstract suspend fun renameDocument(id: String, newTitle: String): Int

    @Query("UPDATE documents SET isFavorite = :isFavorite WHERE id = :id")
    abstract suspend fun updateFavoriteStatus(id: String, isFavorite: Boolean): Int

    @Query("UPDATE documents SET isTrashed = :isTrashed WHERE id = :id")
    abstract suspend fun updateTrashStatus(id: String, isTrashed: Boolean): Int

    @Query("UPDATE documents SET lastOpenedAt = :openedAt WHERE id = :id")
    abstract suspend fun updateLastOpenedAt(id: String, openedAt: Long): Int

    @Query("SELECT id, fileName, title, dateAdded, lastOpenedAt, docType, authorLastName, authorFirstName, year, isFavorite, isTrashed, labels, readingStatus, isLocked, (SELECT COUNT(*) FROM highlights h WHERE h.documentId = d.id) AS highlightCount, (SELECT COUNT(*) FROM annotations a WHERE a.documentId = d.id AND a.text != '') AS annotationCount FROM documents d WHERE isTrashed = 0 ORDER BY d.dateAdded DESC")
    abstract fun getAllDocumentSummaries(): Flow<List<DocumentSummary>>

    /** With no folder, also returns documents whose folder no longer exists: nothing else would show them. */
    @Query("SELECT id, fileName, title, dateAdded, lastOpenedAt, docType, authorLastName, authorFirstName, year, isFavorite, isTrashed, labels, readingStatus, isLocked, (SELECT COUNT(*) FROM highlights h WHERE h.documentId = d.id) AS highlightCount, (SELECT COUNT(*) FROM annotations a WHERE a.documentId = d.id AND a.text != '') AS annotationCount FROM documents d WHERE isTrashed = 0 AND ((:folderId IS NULL AND (d.folderId IS NULL OR d.folderId NOT IN (SELECT id FROM folders))) OR (d.folderId = :folderId)) ORDER BY d.dateAdded DESC")
    abstract fun getDocumentSummariesByFolder(folderId: Long?): Flow<List<DocumentSummary>>

    @Query("SELECT id, fileName, title, dateAdded, lastOpenedAt, docType, authorLastName, authorFirstName, year, isFavorite, isTrashed, labels, readingStatus, isLocked, (SELECT COUNT(*) FROM highlights h WHERE h.documentId = d.id) AS highlightCount, (SELECT COUNT(*) FROM annotations a WHERE a.documentId = d.id AND a.text != '') AS annotationCount FROM documents d WHERE isTrashed = 0 AND isFavorite = 1 ORDER BY d.dateAdded DESC")
    abstract fun getFavoriteDocumentSummaries(): Flow<List<DocumentSummary>>

    @Query("SELECT id, fileName, title, dateAdded, lastOpenedAt, docType, authorLastName, authorFirstName, year, isFavorite, isTrashed, labels, readingStatus, isLocked, (SELECT COUNT(*) FROM highlights h WHERE h.documentId = d.id) AS highlightCount, (SELECT COUNT(*) FROM annotations a WHERE a.documentId = d.id AND a.text != '') AS annotationCount FROM documents d WHERE isTrashed = 1 ORDER BY d.dateAdded DESC")
    abstract fun getTrashedDocumentSummaries(): Flow<List<DocumentSummary>>

    @Query("UPDATE documents SET labels = :labels WHERE id = :id")
    abstract suspend fun updateDocumentLabels(id: String, labels: String): Int

    @Query("SELECT * FROM documents WHERE driveFileId = :driveFileId LIMIT 1")
    abstract suspend fun getDocumentByDriveFileId(driveFileId: String): DocumentEntity?

    @Query("SELECT * FROM documents WHERE driveFileId IN (:driveFileIds)")
    abstract suspend fun getDocumentsByDriveFileIds(driveFileIds: List<String>): List<DocumentEntity>

    @Query("UPDATE documents SET readingStatus = :status WHERE id = :id")
    abstract suspend fun updateReadingStatus(id: String, status: String): Int

    @Query("UPDATE documents SET pagePaddingMode = :mode, pagePaddingColor = :color WHERE id = :id")
    abstract suspend fun updatePagePadding(id: String, mode: String, color: String): Int

    @Query("UPDATE documents SET readingTheme = :theme WHERE id = :id")
    abstract suspend fun updateReadingTheme(id: String, theme: String): Int

    @Query("UPDATE documents SET readingMode = :mode WHERE id = :id")
    abstract suspend fun updateReadingMode(id: String, mode: String): Int

    @Query("UPDATE documents SET isLocked = :isLocked WHERE id = :id")
    abstract suspend fun updateLockedStatus(id: String, isLocked: Boolean): Int

}

data class DocumentSummary(
    val id: String, val fileName: String, val title: String, val dateAdded: Long, val lastOpenedAt: Long,
    val docType: String, val authorLastName: String, val authorFirstName: String,
    val isFavorite: Boolean = false, val isTrashed: Boolean = false, val labels: String = "",
    val readingStatus: String = "TO_READ",
    val isLocked: Boolean = false,
    val highlightCount: Int = 0, val annotationCount: Int = 0,
    val year: String = ""
)

