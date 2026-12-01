package br.com.jotdown.data.sync.onedrive

import android.content.Context
import br.com.jotdown.JotdownApplication
import br.com.jotdown.data.sync.CloudBackend
import java.io.File

/** OneDrive backup destination (full flavor, Pro). Uses the app folder `Apps/Jotdown`. */
object OneDriveBackend : CloudBackend {

    const val ID = "onedrive"
    const val BACKUP_FILE_NAME = "jotdown_backup.zip"

    override val id: String = ID
    override val displayName: String = "OneDrive"

    override fun isAvailable(context: Context): Boolean {
        if (!OneDriveAuth.isConfigured()) return false
        val billing = (context.applicationContext as? JotdownApplication)?.billingProvider ?: return false
        return billing.isBillingSupported && billing.isPro.value
    }

    override fun isConnected(context: Context): Boolean = OneDriveAuth.isSignedIn(context)

    override fun accountLabel(context: Context): String? = OneDriveAuth.accountLabel(context)

    override suspend fun uploadBackup(context: Context, zip: File): Result<Unit> =
        graphClient(context).uploadAppFolderFile(BACKUP_FILE_NAME, zip)

    override suspend fun downloadLatestBackup(context: Context, dest: File): Result<Unit> =
        graphClient(context).downloadAppFolderFile(BACKUP_FILE_NAME, dest)

    suspend fun listVersions(context: Context): Result<List<OneDriveVersion>> =
        graphClient(context).listVersions(BACKUP_FILE_NAME)

    suspend fun downloadVersion(context: Context, versionId: String, dest: File): Result<Unit> =
        graphClient(context).downloadVersion(BACKUP_FILE_NAME, versionId, dest)

    internal fun graphClient(context: Context): OneDriveGraphClient {
        val app = context.applicationContext
        return OneDriveGraphClient(
            tokenSupplier = { OneDriveAuth.freshAccessToken(app) },
            onUnauthorized = { OneDriveAuth.markTokenStale(app) }
        )
    }
}
