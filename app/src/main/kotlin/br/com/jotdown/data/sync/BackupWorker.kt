package br.com.jotdown.data.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import br.com.jotdown.JotdownApplication

class BackupWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val app = applicationContext as JotdownApplication
        // Back up to every cloud the user is signed in to (Google Drive, OneDrive).
        val providers = listOf(app.syncProvider, app.oneDriveProvider)
            .filter { it.getSignedInAccountEmail(app) != null }
        if (providers.isEmpty()) {
            return Result.failure()
        }

        val ok = providers.map { it.backupNow(app) }.all { it.isSuccess }
        return if (ok) {
            Result.success()
        } else {
            Result.retry()
        }
    }
}
