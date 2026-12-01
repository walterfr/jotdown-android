package br.com.jotdown.data.sync

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import br.com.jotdown.util.BackupUtil
import kotlin.coroutines.cancellation.CancellationException

class BackupWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val context = applicationContext
        val targets = CloudBackends.all(context).filter {
            it.isAvailable(context) &&
                it.isConnected(context) &&
                CloudBackends.isAutoBackupEnabled(context, it.id)
        }
        if (targets.isEmpty()) return Result.success()

        // Build the zip once and send the same file to every destination.
        val zip = BackupUtil.createZipBackupFile(context) ?: return retryOrFail()
        try {
            var anyFailed = false
            for (backend in targets) {
                val result = try {
                    backend.uploadBackup(context, zip)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    kotlin.Result.failure(e)
                }
                if (result.isFailure) {
                    anyFailed = true
                    Log.w(TAG, "Auto-backup to ${backend.id} failed", result.exceptionOrNull())
                }
            }
            return if (anyFailed) retryOrFail() else Result.success()
        } finally {
            runCatching { zip.delete() }
        }
    }

    private fun retryOrFail(): Result =
        if (runAttemptCount < MAX_ATTEMPTS) Result.retry() else Result.failure()

    private companion object {
        const val TAG = "BackupWorker"
        const val MAX_ATTEMPTS = 3
    }
}
