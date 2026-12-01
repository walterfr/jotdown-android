package br.com.jotdown.data.sync

import android.content.Context
import br.com.jotdown.util.WebDavSyncUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** WebDAV server (Nextcloud, ownCloud…). Available in both flavors. */
object WebDavBackend : CloudBackend {
    const val ID = "webdav"
    private const val DEFAULT_FILENAME = "jotdown_backup.zip"

    override val id: String = ID
    override val displayName: String = "WebDAV"

    override fun isAvailable(context: Context): Boolean = true

    override fun isConnected(context: Context): Boolean =
        WebDavConfigStore.load(context).url.isNotBlank()

    override fun accountLabel(context: Context): String? =
        WebDavConfigStore.load(context).username.ifBlank { null }

    override suspend fun uploadBackup(context: Context, zip: File): Result<Unit> {
        val config = WebDavConfigStore.load(context)
        return WebDavSyncUtil.uploadFile(
            serverUrl = config.url,
            remoteFileName = config.filename.ifBlank { DEFAULT_FILENAME },
            username = config.username,
            password = config.password,
            file = zip
        )
    }

    override suspend fun downloadLatestBackup(context: Context, dest: File): Result<Unit> {
        val config = WebDavConfigStore.load(context)
        val temp = WebDavSyncUtil.downloadBackup(
            context = context,
            serverUrl = config.url,
            remoteFileName = config.filename.ifBlank { DEFAULT_FILENAME },
            username = config.username,
            password = config.password
        ).getOrElse { return Result.failure(it) }

        return withContext(Dispatchers.IO) {
            try {
                dest.parentFile?.mkdirs()
                if (dest.exists()) dest.delete()
                // renameTo fails across filesystems; fall back to a copy.
                if (!temp.renameTo(dest)) {
                    temp.copyTo(dest, overwrite = true)
                }
                Result.success(Unit)
            } catch (e: Exception) {
                Result.failure(e)
            } finally {
                runCatching { if (temp.exists()) temp.delete() }
            }
        }
    }
}
