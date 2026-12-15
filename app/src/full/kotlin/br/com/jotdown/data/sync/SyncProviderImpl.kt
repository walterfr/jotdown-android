package br.com.jotdown.data.sync

import android.content.Context
import android.content.Intent
import android.util.Log
import br.com.jotdown.util.BackupUtil
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.api.client.googleapis.extensions.android.gms.auth.GoogleAccountCredential
import com.google.api.client.googleapis.media.MediaHttpUploader
import com.google.api.client.http.FileContent
import com.google.api.client.http.HttpRequestInitializer
import com.google.api.client.http.javanet.NetHttpTransport
import com.google.api.client.json.gson.GsonFactory
import com.google.api.services.drive.Drive
import com.google.api.services.drive.DriveScopes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class SyncProviderImpl : SyncProvider {

    // ── Sign-In Options ────────────────────────────────────────────────────────

    /** Options for the existing backup flow (DRIVE_APPDATA only). */
    private fun getSignInOptions(): GoogleSignInOptions {
        return GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail()
            .requestScopes(Scope(DriveScopes.DRIVE_APPDATA))
            .build()
    }

    /** Options for Drive Library — requests both DRIVE_APPDATA and DRIVE_READONLY. */
    private fun getDriveLibrarySignInOptions(): GoogleSignInOptions {
        return GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail()
            .requestScopes(Scope(DriveScopes.DRIVE_APPDATA), Scope(DriveScopes.DRIVE_READONLY))
            .build()
    }

    // ── Auth Methods ───────────────────────────────────────────────────────────

    override fun getSignInIntent(context: Context): Intent? {
        val client = GoogleSignIn.getClient(context, getSignInOptions())
        return client.signInIntent
    }

    override fun getDriveLibraryIntent(context: Context): Intent? {
        val client = GoogleSignIn.getClient(context, getDriveLibrarySignInOptions())
        return client.signInIntent
    }

    override fun hasDriveReadAccess(context: Context): Boolean {
        val account = GoogleSignIn.getLastSignedInAccount(context) ?: return false
        return GoogleSignIn.hasPermissions(account, Scope(DriveScopes.DRIVE_READONLY))
    }

    override suspend fun handleSignInResult(context: Context, intent: Intent?): Result<Unit> {
        return try {
            val task = GoogleSignIn.getSignedInAccountFromIntent(intent)
            val account = task.getResult(ApiException::class.java)
            if (account != null) Result.success(Unit)
            else Result.failure(Exception("Account is null"))
        } catch (e: ApiException) {
            // Sem isto a UI mostra so o toString() da excecao, que o R8 ofusca
            // para algo como "j1.d: 10" — inutil para diagnostico. O nome do
            // status distingue DEVELOPER_ERROR (10, cliente OAuth mal
            // configurado) de NETWORK_ERROR (7), SIGN_IN_CANCELLED (12501) etc.
            val name = CommonStatusCodes.getStatusCodeString(e.statusCode)
            Log.e(TAG, "Google Sign-In falhou: $name (${e.statusCode})", e)
            Result.failure(Exception("$name (${e.statusCode})", e))
        } catch (e: Exception) {
            Log.e(TAG, "Google Sign-In falhou", e)
            Result.failure(e)
        }
    }

    override fun getSignedInAccountEmail(context: Context): String? {
        val account = GoogleSignIn.getLastSignedInAccount(context)
        return account?.email
    }

    override fun signOut(context: Context) {
        GoogleSignIn.getClient(context, getSignInOptions()).signOut()
    }

    // ── Drive Services ─────────────────────────────────────────────────────────

    private fun buildDrive(credential: GoogleAccountCredential): Drive {
        val initializer = HttpRequestInitializer { request ->
            credential.initialize(request)
            request.connectTimeout = CONNECT_TIMEOUT_MS
            request.readTimeout = READ_TIMEOUT_MS
        }
        return Drive.Builder(
            NetHttpTransport(),
            GsonFactory.getDefaultInstance(),
            initializer
        ).setApplicationName("Jotdown").build()
    }

    /** Drive service with DRIVE_APPDATA scope — used for backup/restore. */
    private fun getDriveService(context: Context): Drive? {
        val account = GoogleSignIn.getLastSignedInAccount(context) ?: return null
        val credential = GoogleAccountCredential.usingOAuth2(
            context, listOf(DriveScopes.DRIVE_APPDATA)
        )
        credential.selectedAccount = account.account
        return buildDrive(credential)
    }

    /** Drive service with DRIVE_READONLY scope — used for Drive Library. */
    private fun getDriveReadonlyService(context: Context): Drive? {
        val account = GoogleSignIn.getLastSignedInAccount(context) ?: return null
        val credential = GoogleAccountCredential.usingOAuth2(
            context, listOf(DriveScopes.DRIVE_APPDATA, DriveScopes.DRIVE_READONLY)
        )
        credential.selectedAccount = account.account
        return buildDrive(credential)
    }

    // ── Drive Library Methods ──────────────────────────────────────────────────

    override suspend fun findDriveFolderByName(context: Context, name: String): Result<CloudFileInfo?> =
        withContext(Dispatchers.IO) {
            try {
                val drive = getDriveReadonlyService(context)
                    ?: throw Exception("Sem autenticação. Conecte-se ao Google.")
                val safeQ = name.replace("'", "\\'")
                val result = drive.files().list()
                    .setQ("mimeType='application/vnd.google-apps.folder' and name='$safeQ' and trashed=false")
                    .setFields("files(id, name)")
                    .setSpaces("drive")
                    .execute()
                val folder = result.files.firstOrNull()
                Result.success(folder?.let { CloudFileInfo(it.id, it.name, 0L) })
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    override suspend fun listCloudDocuments(context: Context, folderId: String): Result<List<CloudFileInfo>> =
        withContext(Dispatchers.IO) {
            try {
                val drive = getDriveReadonlyService(context)
                    ?: throw Exception("Sem autenticação. Conecte-se ao Google.")
                val files = mutableListOf<CloudFileInfo>()
                var pageToken: String? = null
                // Pagina até o fim: sem o loop, o Drive retorna no máximo 100 itens por chamada
                do {
                    val result = drive.files().list()
                        .setQ("'$folderId' in parents and (mimeType='application/pdf' or mimeType='text/plain' or mimeType='text/markdown' or mimeType='text/x-markdown' or mimeType='application/vnd.google-apps.folder') and trashed=false")
                        .setFields("nextPageToken, files(id, name, size, modifiedTime, mimeType)")
                        .setOrderBy("folder, name")
                        .setSpaces("drive")
                        .setPageSize(1000)
                        .setPageToken(pageToken)
                        .execute()
                    result.files.mapTo(files) { f ->
                        CloudFileInfo(
                            id = f.id,
                            name = f.name,
                            sizeBytes = f.getSize() ?: 0L,
                            modifiedTime = f.modifiedTime?.toStringRfc3339() ?: "",
                            isFolder = f.mimeType == "application/vnd.google-apps.folder",
                            mimeType = f.mimeType ?: ""
                        )
                    }
                    pageToken = result.nextPageToken
                } while (pageToken != null)
                Result.success(files)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    override suspend fun listDriveFolders(context: Context, parentId: String): Result<List<CloudFileInfo>> =
        withContext(Dispatchers.IO) {
            try {
                val drive = getDriveReadonlyService(context)
                    ?: throw Exception("Sem autenticação. Conecte-se ao Google.")
                val safeId = parentId.ifBlank { "root" }
                val folders = mutableListOf<CloudFileInfo>()
                var pageToken: String? = null
                do {
                    val result = drive.files().list()
                        .setQ("'$safeId' in parents and mimeType='application/vnd.google-apps.folder' and trashed=false")
                        .setFields("nextPageToken, files(id, name)")
                        .setOrderBy("name")
                        .setSpaces("drive")
                        .setPageSize(1000)
                        .setPageToken(pageToken)
                        .execute()
                    result.files.mapTo(folders) { CloudFileInfo(it.id, it.name, 0L) }
                    pageToken = result.nextPageToken
                } while (pageToken != null)
                Result.success(folders)
            } catch (e: Exception) {
                Result.failure(e)
            }
        }

    override suspend fun downloadDriveFile(
        context: Context,
        fileId: String,
        destFile: File,
        onProgress: (Int) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val drive = getDriveReadonlyService(context)
                ?: throw Exception("Sem autenticação. Conecte-se ao Google.")

            // Fetch file size for progress reporting
            val meta = drive.files().get(fileId).setFields("size").execute()
            val totalSize = meta.getSize()?.takeIf { it > 0L } ?: 1L

            onProgress(0)
            destFile.parentFile?.mkdirs()

            drive.files().get(fileId).executeMediaAsInputStream().use { input ->
                destFile.outputStream().buffered().use { out ->
                    val buffer = ByteArray(16 * 1024)
                    var downloaded = 0L
                    var bytes = input.read(buffer)
                    while (bytes >= 0) {
                        out.write(buffer, 0, bytes)
                        downloaded += bytes
                        val pct = ((downloaded * 99L) / totalSize).toInt().coerceIn(0, 99)
                        onProgress(pct)
                        bytes = input.read(buffer)
                    }
                }
            }
            onProgress(100)
            Result.success(Unit)
        } catch (e: Exception) {
            destFile.delete() // clean up partial file
            Result.failure(e)
        }
    }

    // ── Backup / Restore ───────────────────────────────────────────────────────

    override suspend fun backupNow(context: Context): Result<Unit> = backupNow(context) {}

    override suspend fun backupNow(
        context: Context,
        onProgress: (BackupProgress) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            // Limpa temporários antigos de backups travados anteriormente.
            runCatching { File(context.cacheDir, "backup").deleteRecursively() }
            runCatching { File(context.cacheDir, "jotdown_backup.zip").delete() }

            val drive = getDriveService(context) ?: throw Exception("Not signed in")

            val zipFile = BackupUtil.createZipBackupFile(context) { done, total ->
                val p = if (total > 0L) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
                onProgress(BackupProgress(BackupPhase.PACKAGING, p, done, total))
            } ?: throw IllegalStateException("Falha ao criar arquivo de backup")

            try {
                val totalBytes = zipFile.length()
                onProgress(BackupProgress(BackupPhase.UPLOADING, 0f, 0L, totalBytes))

                val fileMetadata = com.google.api.services.drive.model.File().apply {
                    name = "jotdown_backup.zip"
                    parents = listOf("appDataFolder")
                }

                val fileList = drive.files().list()
                    .setSpaces("appDataFolder")
                    .setFields("files(id)")
                    .setQ("name='jotdown_backup.zip'")
                    .execute()

                val fileContent = FileContent("application/zip", zipFile)

                val request = if (fileList.files.isNotEmpty()) {
                    drive.files().update(fileList.files[0].id, null, fileContent)
                } else {
                    drive.files().create(fileMetadata, fileContent)
                }

                request.mediaHttpUploader?.apply {
                    isDirectUploadEnabled = false
                    chunkSize = UPLOAD_CHUNK_BYTES
                    setProgressListener { uploader ->
                        val uploaded = when (uploader.uploadState) {
                            MediaHttpUploader.UploadState.MEDIA_COMPLETE -> totalBytes
                            else -> uploader.numBytesUploaded.coerceIn(0L, totalBytes)
                        }
                        val fraction = if (totalBytes > 0L) {
                            (uploaded.toFloat() / totalBytes).coerceIn(0f, 1f)
                        } else {
                            0f
                        }
                        onProgress(BackupProgress(BackupPhase.UPLOADING, fraction, uploaded, totalBytes))
                    }
                }

                request.execute()
                onProgress(BackupProgress(BackupPhase.UPLOADING, 1f, totalBytes, totalBytes))
                Result.success(Unit)
            } finally {
                runCatching { zipFile.delete() }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Backup Drive falhou", e)
            Result.failure(e)
        }
    }

    override suspend fun restoreNow(context: Context): Result<Unit> = restoreNow(context) {}

    override suspend fun restoreNow(
        context: Context,
        onProgress: (BackupProgress) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        try {
            val drive = getDriveService(context) ?: throw Exception("Not signed in")

            val fileList = drive.files().list()
                .setSpaces("appDataFolder")
                .setFields("files(id, size)")
                .setQ("name='jotdown_backup.zip'")
                .execute()

            if (fileList.files.isEmpty()) throw Exception("No backup found")

            val fileId = fileList.files[0].id
            val totalBytes = fileList.files[0].getSize() ?: 0L
            val zipFile = File(context.cacheDir, "jotdown_backup_downloaded.zip")

            try {
                onProgress(BackupProgress(BackupPhase.DOWNLOADING, 0f, 0L, totalBytes))

                var downloaded = 0L
                var lastReported = 0L
                drive.files().get(fileId).executeMediaAsInputStream().use { input ->
                    zipFile.outputStream().buffered(IO_BUFFER_BYTES).use { out ->
                        val buffer = ByteArray(IO_BUFFER_BYTES)
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            out.write(buffer, 0, read)
                            downloaded += read
                            if (downloaded - lastReported >= PROGRESS_STEP_BYTES) {
                                val fraction = if (totalBytes > 0L) {
                                    (downloaded.toFloat() / totalBytes).coerceIn(0f, 1f)
                                } else {
                                    0f
                                }
                                onProgress(BackupProgress(BackupPhase.DOWNLOADING, fraction, downloaded, totalBytes))
                                lastReported = downloaded
                            }
                        }
                    }
                }
                val resolvedTotal = if (totalBytes > 0L) totalBytes else downloaded
                onProgress(BackupProgress(BackupPhase.DOWNLOADING, 1f, downloaded, resolvedTotal))

                val restored = BackupUtil.restoreFromZipFile(context, zipFile) { done, total ->
                    val fraction = if (total > 0L) (done.toFloat() / total).coerceIn(0f, 1f) else 0f
                    onProgress(BackupProgress(BackupPhase.RESTORING, fraction, done, total))
                }
                if (!restored) throw IllegalStateException("Invalid backup archive")
                Result.success(Unit)
            } finally {
                runCatching { zipFile.delete() }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Restauração Drive falhou", e)
            Result.failure(e)
        }
    }

    private companion object {
        const val TAG = "JotdownSync"
        const val CONNECT_TIMEOUT_MS = 30_000
        const val READ_TIMEOUT_MS = 120_000
        const val UPLOAD_CHUNK_BYTES = 2 * 1024 * 1024
        const val IO_BUFFER_BYTES = 64 * 1024
        const val PROGRESS_STEP_BYTES = 512L * 1024L
    }
}
