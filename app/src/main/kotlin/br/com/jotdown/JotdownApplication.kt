package br.com.jotdown

import android.app.Application
import androidx.room.withTransaction
import br.com.jotdown.data.dao.OfflineDictionaryDao
import br.com.jotdown.data.db.JotdownDatabase
import br.com.jotdown.data.manager.OfflineDictionaryManager
import br.com.jotdown.data.repository.DictionaryRepository
import br.com.jotdown.data.repository.DocumentRepository

class JotdownApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        com.tom_roush.pdfbox.android.PDFBoxResourceLoader.init(this)
    }

    val database by lazy { JotdownDatabase.getInstance(this) }

    val readingSessionDao by lazy { database.readingSessionDao() }

    val repository by lazy {
        DocumentRepository(
            documentDao      = database.documentDao(),
            annotationDao    = database.annotationDao(),
            highlightDao     = database.highlightDao(),
            drawingDao       = database.drawingDao(),
            folderDao        = database.folderDao(),
            bookmarkDao      = database.bookmarkDao(),
            audioRecordingDao = database.audioRecordingDao(),
            runInTransaction = { block -> database.withTransaction { block() } }
        )
    }

    private val offlineDictionaryDao by lazy { OfflineDictionaryDao(this) }
    private val offlineDictionaryManager by lazy { OfflineDictionaryManager(this) }

    val dictionaryRepository by lazy {
        DictionaryRepository(
            cacheDao = database.dictionaryCacheDao(),
            offlineDao = offlineDictionaryDao,
            offlineManager = offlineDictionaryManager
        )
    }

    val syncProvider by lazy { br.com.jotdown.data.sync.SyncProviderImpl() }
    val oneDriveProvider by lazy { br.com.jotdown.data.sync.OneDriveSyncProvider() }
    val syncManager by lazy { br.com.jotdown.data.sync.SyncManager(this) }

    val billingProvider by lazy { br.com.jotdown.data.billing.BillingProviderImpl(this) }
}
