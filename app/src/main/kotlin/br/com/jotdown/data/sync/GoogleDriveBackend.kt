package br.com.jotdown.data.sync

import android.content.Context
import br.com.jotdown.JotdownApplication
import java.io.File

/** Google Drive appDataFolder backup, a Pro feature of the full flavor. */
object GoogleDriveBackend : CloudBackend {
    const val ID = "gdrive"

    override val id: String = ID
    override val displayName: String = "Google Drive"

    private fun app(context: Context) = context.applicationContext as JotdownApplication

    override fun isAvailable(context: Context): Boolean {
        val billing = app(context).billingProvider
        return billing.isBillingSupported && billing.isPro.value
    }

    override fun isConnected(context: Context): Boolean = accountLabel(context) != null

    override fun accountLabel(context: Context): String? =
        app(context).syncProvider.getSignedInAccountEmail(context)

    override suspend fun uploadBackup(context: Context, zip: File): Result<Unit> =
        app(context).syncProvider.uploadBackupFile(context, zip)

    override suspend fun downloadLatestBackup(context: Context, dest: File): Result<Unit> =
        app(context).syncProvider.downloadBackupFile(context, dest)
}
