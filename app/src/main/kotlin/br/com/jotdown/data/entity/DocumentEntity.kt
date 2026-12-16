package br.com.jotdown.data.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "documents")
data class DocumentEntity(
    @PrimaryKey val id: String,
    val fileName: String,
    val title: String,
    val dateAdded: Long,
    val folderId: Long? = null,
    val pdfFilePath: String,
    val docType: String = "livro",
    val authorLastName: String = "",
    val authorFirstName: String = "",
    val subtitle: String = "",
    val edition: String = "",
    val city: String = "",
    val publisher: String = "",
    val year: String = "",
    val journal: String = "",
    val volume: String = "",
    val pages: String = "",
    val url: String = "",
    val accessDate: String = "",
    val isFavorite: Boolean = false,
    val isTrashed: Boolean = false,
    val labels: String = "",
    /** Google Drive file ID — null for locally-imported documents. */
    val driveFileId: String? = null,
    @ColumnInfo(defaultValue = "TO_READ")
    val readingStatus: String = ReadingStatus.TO_READ.name,
    @ColumnInfo(defaultValue = "")
    val doi: String = "",
    @ColumnInfo(defaultValue = "")
    val isbn: String = "",
    @ColumnInfo(defaultValue = "NONE")
    val pagePaddingMode: String = "NONE",
    @ColumnInfo(defaultValue = "#FFFFFF")
    val pagePaddingColor: String = "#FFFFFF",
    @ColumnInfo(defaultValue = "LIGHT")
    val readingTheme: String = "LIGHT",
    @ColumnInfo(defaultValue = "VERTICAL")
    val readingMode: String = "VERTICAL",
    @ColumnInfo(defaultValue = "0")
    val isLocked: Boolean = false,
    /** Authors after the first, as "Last, First; Last, First". */
    @ColumnInfo(defaultValue = "")
    val coAuthors: String = "",
    /** Last time the reader opened it, epoch millis; 0 = never. Not [accessDate], which is citation text typed by the user. */
    @ColumnInfo(defaultValue = "0")
    val lastOpenedAt: Long = 0L
)

data class Author(val last: String, val first: String)

/** First author (authorLastName/authorFirstName) followed by the parsed [DocumentEntity.coAuthors]. */
val DocumentEntity.authors: List<Author>
    get() {
        val head = Author(authorLastName.trim(), authorFirstName.trim()).takeIf { it.last.isNotBlank() }
        val rest = coAuthors.split(';').map { it.trim() }.filter { it.isNotEmpty() }.map { entry ->
            val comma = entry.indexOf(',')
            if (comma < 0) Author(entry, "") else Author(entry.substring(0, comma).trim(), entry.substring(comma + 1).trim())
        }
        return listOfNotNull(head) + rest
    }
