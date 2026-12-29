package br.com.jotdown.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import br.com.jotdown.data.entity.ReadingSessionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ReadingSessionDao {
    @Insert
    suspend fun insert(session: ReadingSessionEntity): Long

    @Query("SELECT * FROM reading_sessions ORDER BY startedAt DESC")
    fun observeAll(): Flow<List<ReadingSessionEntity>>

    @Query("SELECT * FROM reading_sessions WHERE documentId = :docId ORDER BY startedAt DESC")
    fun observeForDocument(docId: String): Flow<List<ReadingSessionEntity>>

    @Query("SELECT COUNT(*) FROM documents WHERE readingStatus = 'READ' AND isTrashed = 0")
    fun observeCompletedCount(): Flow<Int>
}
