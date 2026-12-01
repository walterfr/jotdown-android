package br.com.jotdown.util

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.util.Log
import android.widget.Toast
import androidx.core.content.FileProvider
import br.com.jotdown.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

object BackupUtil {

    private const val DB_NAME = "jotdown_stable.db"

    /**
     * Generates a backup ZIP file containing Room DB, covers, PDFs, and synced audio recordings.
     */
    suspend fun createZipBackupFile(context: Context): File? = withContext(Dispatchers.IO) {
        val dateFormat = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(Date())
        val backupFile = File(context.cacheDir, "Jotdown_Backup_$dateFormat.zip")
        try {
            checkpointDatabase(context)
            val manifest = buildManifest(context)
            ZipOutputStream(FileOutputStream(backupFile)).use { out ->
                // 0. manifest.json (sempre a primeira entrada)
                out.putNextEntry(ZipEntry(BackupManifest.FILE_NAME))
                out.write(manifest.toJson().toByteArray(Charsets.UTF_8))
                out.closeEntry()

                // 1. Room DB + WAL/SHM
                val dbNames = listOf(DB_NAME, "$DB_NAME-wal", "$DB_NAME-shm")
                for (dbName in dbNames) {
                    val file = context.getDatabasePath(dbName)
                    if (file.exists()) {
                        out.putNextEntry(ZipEntry("db/${file.name}"))
                        file.inputStream().use { it.copyTo(out) }
                        out.closeEntry()
                    }
                }

                // 2. Covers
                addDirectoryToZip(out, File(context.filesDir, "covers"), "covers")

                // 3. PDFs
                addDirectoryToZip(out, File(context.filesDir, "pdfs"), "pdfs")

                // 4. Synced audio recordings (recursively: audio/<docId>/<file>.m4a)
                addDirectoryToZip(out, File(context.filesDir, "audio"), "audio")
            }
            backupFile
        } catch (e: Exception) {
            Log.e("BackupUtil", "Erro ao criar ZIP: ${e.message}")
            runCatching { backupFile.delete() }
            null
        }
    }

    /** Moves WAL content into the main DB file so the copy is consistent. Failures are only logged. */
    private fun checkpointDatabase(context: Context) {
        try {
            val application = context.applicationContext as br.com.jotdown.JotdownApplication
            application.database.openHelper.writableDatabase
                .query("PRAGMA wal_checkpoint(FULL)")
                .use { cursor -> cursor.moveToFirst() }
        } catch (e: Exception) {
            Log.w("BackupUtil", "wal_checkpoint falhou: ${e.message}")
        }
    }

    private fun installedDbVersion(context: Context): Int? = try {
        val application = context.applicationContext as br.com.jotdown.JotdownApplication
        application.database.openHelper.readableDatabase.version
    } catch (e: Exception) {
        Log.w("BackupUtil", "Nao foi possivel ler a versao do banco: ${e.message}")
        null
    }

    private fun buildManifest(context: Context): BackupManifest {
        var versionName: String? = null
        var versionCode = 0L
        try {
            val pm = context.packageManager
            val info: PackageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, 0)
            }
            versionName = info.versionName
            versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
        } catch (e: Exception) {
            Log.w("BackupUtil", "Nao foi possivel ler a versao do app: ${e.message}")
        }
        return BackupManifest(
            appVersionName = versionName,
            appVersionCode = versionCode,
            dbVersion = installedDbVersion(context) ?: 0,
            createdAt = System.currentTimeMillis(),
            device = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
        )
    }

    private fun addDirectoryToZip(out: ZipOutputStream, dir: File, prefix: String) {
        if (!dir.exists() || !dir.isDirectory) return
        dir.listFiles()?.forEach { child ->
            val entryName = "$prefix/${child.name}"
            if (child.isDirectory) {
                addDirectoryToZip(out, child, entryName)
            } else if (child.isFile) {
                out.putNextEntry(ZipEntry(entryName))
                child.inputStream().use { it.copyTo(out) }
                out.closeEntry()
            }
        }
    }

    suspend fun exportBackup(context: Context) {
        val backupFile = createZipBackupFile(context) ?: return
        withContext(Dispatchers.Main) {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.provider", backupFile)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/zip"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, "Salvar Backup do Jotdown").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }
    }

    suspend fun saveBackupToUri(context: Context, sourceFile: File, targetUri: Uri) = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openOutputStream(targetUri)?.use { output ->
                sourceFile.inputStream().use { input ->
                    input.copyTo(output)
                }
            }
            withContext(Dispatchers.Main) {
                Toast.makeText(context, context.getString(R.string.msg_backup_done), Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            Log.e("BackupUtil", "Erro ao salvar em URI: ${e.message}")
        }
    }

    suspend fun getBackupFileForSaving(context: Context): File? = createZipBackupFile(context)

    suspend fun restoreFromZipFile(context: Context, zipFile: File): Boolean =
        restoreFromZipFileChecked(context, zipFile).isSuccess

    /**
     * Restores a backup zip (current layout or the legacy Google Drive layout).
     * Fails with [BackupRestoreException] before touching live files when the archive is
     * invalid or comes from a newer database schema.
     */
    suspend fun restoreFromZipFileChecked(context: Context, zipFile: File): Result<Unit> = withContext(Dispatchers.IO) {
        if (!zipFile.exists()) {
            return@withContext Result.failure(
                BackupRestoreException(BackupRestoreException.Reason.IO_ERROR, "Backup file not found")
            )
        }
        try {
            FileInputStream(zipFile).use { input -> restoreFromStream(context, input) }
        } catch (e: Exception) {
            Log.e("BackupUtil", "Erro ao restaurar ZIP: ${e.message}")
            Result.failure(e.asRestoreException())
        }
    }

    private fun Exception.asRestoreException(): BackupRestoreException =
        this as? BackupRestoreException
            ?: BackupRestoreException(BackupRestoreException.Reason.IO_ERROR, message ?: javaClass.simpleName)

    private fun restoreFromStream(context: Context, inputStream: InputStream): Result<Unit> {
        val stagingDir = File(context.cacheDir, "restore_staging_${System.nanoTime()}").also { it.mkdirs() }
        try {
            val stagedSubdirs = BackupManifest.STAGING_SUBDIRS.associateWith { name ->
                File(stagingDir, name).also { it.mkdirs() }
            }
            var manifestJson: String? = null
            try {
                ZipInputStream(inputStream).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        val name = entry.name
                        if (!entry.isDirectory && name.trimStart('/') == BackupManifest.FILE_NAME) {
                            manifestJson = zis.readBytes().toString(Charsets.UTF_8)
                        } else if (!entry.isDirectory) {
                            val mapped = BackupManifest.mapEntry(name)
                            if (mapped != null) {
                                val stageSubdir = stagedSubdirs.getValue(mapped.first)
                                val safeTarget = resolveSafeTarget(stageSubdir, mapped.second)
                                if (safeTarget != null) {
                                    safeTarget.parentFile?.mkdirs()
                                    safeTarget.outputStream().use { zis.copyTo(it) }
                                }
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            } catch (e: ZipException) {
                return Result.failure(
                    BackupRestoreException(BackupRestoreException.Reason.INVALID_ARCHIVE, e.message ?: "Invalid zip")
                )
            }

            if (!File(stagedSubdirs.getValue(BackupManifest.STAGING_DB), DB_NAME).isFile) {
                return Result.failure(
                    BackupRestoreException(BackupRestoreException.Reason.INVALID_ARCHIVE, "Backup has no database")
                )
            }

            // Recusa backup de esquema mais novo antes de tocar nos arquivos em uso
            val manifest = BackupManifest.parse(manifestJson)
            val installedVersion = installedDbVersion(context)
            if (installedVersion != null && !BackupManifest.isRestorable(manifest, installedVersion)) {
                return Result.failure(
                    BackupRestoreException(
                        BackupRestoreException.Reason.NEWER_SCHEMA,
                        "Backup database version ${manifest?.dbVersion} is newer than $installedVersion"
                    )
                )
            }

            val dbDir = context.getDatabasePath(DB_NAME).parentFile?.also { if (!it.exists()) it.mkdirs() }
                ?: return Result.failure(
                    BackupRestoreException(BackupRestoreException.Reason.IO_ERROR, "Database directory unavailable")
                )
            val pdfDir = File(context.filesDir, "pdfs").also { if (!it.exists()) it.mkdirs() }
            val coverDir = File(context.filesDir, "covers").also { if (!it.exists()) it.mkdirs() }
            val audioDir = File(context.filesDir, "audio").also { if (!it.exists()) it.mkdirs() }

            val application = context.applicationContext as br.com.jotdown.JotdownApplication
            application.database.close()

            // WAL/SHM antigos nao podem ser aplicados sobre o banco restaurado
            listOf("$DB_NAME-wal", "$DB_NAME-shm").forEach { runCatching { File(dbDir, it).delete() } }

            copyDirectoryContents(stagedSubdirs.getValue(BackupManifest.STAGING_DB), dbDir)
            copyDirectoryContents(stagedSubdirs.getValue(BackupManifest.STAGING_PDFS), pdfDir)
            copyDirectoryContents(stagedSubdirs.getValue(BackupManifest.STAGING_COVERS), coverDir)
            copyDirectoryContents(stagedSubdirs.getValue(BackupManifest.STAGING_AUDIO), audioDir)
            return Result.success(Unit)
        } finally {
            runCatching { stagingDir.deleteRecursively() }
        }
    }

    private fun copyDirectoryContents(sourceDir: File, targetDir: File) {
        if (!sourceDir.exists() || !sourceDir.isDirectory) return
        sourceDir.listFiles()?.forEach { child ->
            val dest = File(targetDir, child.name)
            if (child.isDirectory) {
                if (!dest.exists()) dest.mkdirs()
                copyDirectoryContents(child, dest)
            } else if (child.isFile) {
                dest.parentFile?.mkdirs()
                child.inputStream().use { input ->
                    dest.outputStream().use { output -> input.copyTo(output) }
                }
            }
        }
    }

    private fun resolveSafeTarget(baseDir: File, relativePath: String): File? {
        if (relativePath.isBlank()) return null
        val target = File(baseDir, relativePath)
        val baseCanonical = baseDir.canonicalPath + File.separator
        val targetCanonical = target.canonicalPath
        return if (targetCanonical.startsWith(baseCanonical)) target else null
    }

    suspend fun importBackup(context: Context, uri: Uri) {
        withContext(Dispatchers.IO) {
            try {
                val result = context.contentResolver.openInputStream(uri)?.use { inputStream ->
                    restoreFromStream(context, inputStream)
                } ?: Result.failure(
                    BackupRestoreException(BackupRestoreException.Reason.IO_ERROR, "Cannot open backup file")
                )
                result.getOrThrow()

                withContext(Dispatchers.Main) {
                    Toast.makeText(context, context.getString(R.string.msg_restore_done), Toast.LENGTH_LONG).show()
                }

                val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)
                if (intent != null) {
                    intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                }
                Runtime.getRuntime().exit(0)
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    val msg = context.getString(R.string.msg_restore_error, restoreErrorDetail(context, e))
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    /** User-facing text for a restore failure (localized for the known reasons). */
    fun restoreErrorDetail(context: Context, error: Throwable): String =
        when ((error as? BackupRestoreException)?.reason) {
            BackupRestoreException.Reason.NEWER_SCHEMA -> context.getString(R.string.backup_error_newer_schema)
            BackupRestoreException.Reason.INVALID_ARCHIVE -> context.getString(R.string.backup_error_invalid_archive)
            else -> error.message ?: ""
        }
}
