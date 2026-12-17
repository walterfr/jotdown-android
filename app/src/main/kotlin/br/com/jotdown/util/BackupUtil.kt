package br.com.jotdown.util

import android.content.Context
import android.content.Intent
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.core.content.FileProvider
import br.com.jotdown.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** The backup comes from a newer app version, whose database this one cannot read. */
class NewerBackupException(message: String) : Exception(message)

object BackupUtil {

    private const val DB_NAME = "jotdown_stable.db"
    /** Folders under filesDir that hold user files; "docs" has the TXT/MD downloaded from the cloud. */
    internal val FILE_DIRS = listOf("covers", "pdfs", "audio", "docs")
    private const val STREAM_BUFFER_BYTES = 64 * 1024
    private const val PROGRESS_STEP_BYTES = 512L * 1024L

    internal data class ZipSourceEntry(
        val entryName: String,
        val file: File,
        val compress: Boolean
    )

    internal fun mapBackupEntryTarget(entryName: String): Pair<String, String>? {
        val normalized = entryName.replace('\\', '/').trimStart('/')
        return when {
            normalized.startsWith("db/") -> "db" to normalized.removePrefix("db/")
            normalized.startsWith("pdfs/") -> "pdfs" to normalized.removePrefix("pdfs/")
            normalized.startsWith("covers/") -> "covers" to normalized.removePrefix("covers/")
            normalized.startsWith("audio/") -> "audio" to normalized.removePrefix("audio/")
            normalized.startsWith("docs/") -> "docs" to normalized.removePrefix("docs/")
            normalized.startsWith("backup/databases/") -> "db" to normalized.removePrefix("backup/databases/")
            normalized.startsWith("backup/pdfs/") -> "pdfs" to normalized.removePrefix("backup/pdfs/")
            else -> null
        }
    }

    /**
     * Generates a backup ZIP file containing Room DB, covers, PDFs, TXT/MD documents, and synced audio recordings.
     */
    suspend fun createZipBackupFile(
        context: Context,
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ): File? = withContext(Dispatchers.IO) {
        val dateFormat = SimpleDateFormat("yyyy-MM-dd_HHmm", Locale.US).format(Date())
        val backupFile = File(context.cacheDir, "Jotdown_Backup_$dateFormat.zip")
        try {
            runCatching {
                val app = context.applicationContext as? br.com.jotdown.JotdownApplication
                app?.database?.openHelper?.writableDatabase?.query("PRAGMA wal_checkpoint(TRUNCATE)")?.use {
                    it.moveToFirst()
                }
            }

            val entries = mutableListOf<ZipSourceEntry>()

            // 1. Room DB + WAL/SHM
            val dbNames = listOf(DB_NAME, "$DB_NAME-wal", "$DB_NAME-shm")
            for (dbName in dbNames) {
                val file = context.getDatabasePath(dbName)
                if (file.exists() && file.isFile) {
                    entries += ZipSourceEntry("db/${file.name}", file, compress = true)
                }
            }

            // 2. User files (mostly already compressed formats -> store without deflate CPU)
            for (dir in FILE_DIRS) {
                collectDirectoryEntries(File(context.filesDir, dir), dir, compress = false, entries)
            }

            writeEntriesToZip(backupFile, entries, onProgress)
            backupFile
        } catch (e: Exception) {
            Log.e("BackupUtil", "Erro ao criar ZIP: ${e.message}")
            runCatching { backupFile.delete() }
            null
        }
    }

    internal fun writeEntriesToZip(
        destFile: File,
        entries: List<ZipSourceEntry>,
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ) {
        val totalBytes = entries.sumOf { it.file.length() }
        onProgress(0L, totalBytes)

        val buffer = ByteArray(STREAM_BUFFER_BYTES)
        var bytesDone = 0L
        var lastReported = 0L

        ZipOutputStream(BufferedOutputStream(FileOutputStream(destFile), STREAM_BUFFER_BYTES)).use { out ->
            for (entry in entries) {
                // Keep DEFLATED method for single-pass CRC32; level 0 skips compression CPU on binaries.
                out.setLevel(if (entry.compress) Deflater.BEST_SPEED else Deflater.NO_COMPRESSION)
                out.putNextEntry(ZipEntry(entry.entryName))
                entry.file.inputStream().use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        out.write(buffer, 0, read)
                        bytesDone += read
                        if (bytesDone - lastReported >= PROGRESS_STEP_BYTES) {
                            onProgress(bytesDone, totalBytes)
                            lastReported = bytesDone
                        }
                    }
                }
                out.closeEntry()
            }
        }
        onProgress(totalBytes, totalBytes)
    }

    private fun collectDirectoryEntries(
        dir: File,
        prefix: String,
        compress: Boolean,
        outList: MutableList<ZipSourceEntry>
    ) {
        if (!dir.exists() || !dir.isDirectory) return
        dir.listFiles()?.forEach { child ->
            val entryName = "$prefix/${child.name}"
            if (child.isDirectory) {
                collectDirectoryEntries(child, entryName, compress, outList)
            } else if (child.isFile) {
                outList += ZipSourceEntry(entryName, child, compress)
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

    /** @throws NewerBackupException when the backup was made by a newer app version; the library is left untouched. */
    suspend fun restoreFromZipFile(
        context: Context,
        zipFile: File,
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ): Boolean = withContext(Dispatchers.IO) {
        if (!zipFile.exists()) return@withContext false
        val totalBytes = zipFile.length()
        onProgress(0L, totalBytes)
        try {
            FileInputStream(zipFile).use { raw ->
                val countingInput = object : FilterInputStream(raw) {
                    private var readBytes = 0L
                    private var lastReported = 0L

                    private fun advance(count: Int) {
                        if (count <= 0) return
                        readBytes += count
                        if (readBytes - lastReported >= PROGRESS_STEP_BYTES) {
                            onProgress(readBytes.coerceAtMost(totalBytes), totalBytes)
                            lastReported = readBytes
                        }
                    }

                    override fun read(): Int = super.read().also { if (it >= 0) advance(1) }

                    override fun read(b: ByteArray, off: Int, len: Int): Int =
                        super.read(b, off, len).also { if (it > 0) advance(it) }
                }
                restoreFromStream(context, countingInput).also { ok ->
                    if (ok) onProgress(totalBytes, totalBytes)
                }
            }
        } catch (e: NewerBackupException) {
            throw e
        } catch (e: Exception) {
            Log.e("BackupUtil", "Erro ao restaurar ZIP: ${e.message}")
            false
        }
    }

    private fun restoreFromStream(context: Context, inputStream: InputStream): Boolean {
        val stagingDir = File(context.cacheDir, "restore_staging_${System.nanoTime()}").also { it.mkdirs() }
        try {
            val stagedSubdirs = (listOf("db") + FILE_DIRS).associateWith { name ->
                File(stagingDir, name).also { it.mkdirs() }
            }
            var restoredAny = false
            ZipInputStream(inputStream).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val mapped = mapBackupEntryTarget(entry.name)
                    if (mapped != null) {
                        val (bucket, relPath) = mapped
                        val stageSubdir = stagedSubdirs.getValue(bucket)
                        val safeTarget = resolveSafeTarget(stageSubdir, relPath)
                        if (safeTarget != null) {
                            if (entry.isDirectory) {
                                safeTarget.mkdirs()
                            } else {
                                safeTarget.parentFile?.mkdirs()
                                safeTarget.outputStream().use { zis.copyTo(it, STREAM_BUFFER_BYTES) }
                                restoredAny = true
                            }
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }

            if (!restoredAny) return false

            val dbDir = context.getDatabasePath(DB_NAME).parentFile?.also { if (!it.exists()) it.mkdirs() }
                ?: return false

            val application = context.applicationContext as br.com.jotdown.JotdownApplication

            // Room wipes a database newer than the app (fallbackToDestructiveMigration), so refuse it here,
            // before anything in the current library is replaced.
            val stagedDb = File(stagedSubdirs.getValue("db"), DB_NAME)
            if (stagedDb.isFile) {
                val backupVersion = SQLiteDatabase.openDatabase(stagedDb.path, null, SQLiteDatabase.OPEN_READWRITE).use { it.version }
                if (backupVersion > application.database.openHelper.readableDatabase.version) {
                    throw NewerBackupException(context.getString(R.string.msg_restore_newer_backup))
                }
            }
            application.database.close()

            copyDirectoryContents(stagedSubdirs.getValue("db"), dbDir)
            for (dir in FILE_DIRS) {
                copyDirectoryContents(stagedSubdirs.getValue(dir), File(context.filesDir, dir).also { it.mkdirs() })
            }
            return true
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
                    dest.outputStream().use { output -> input.copyTo(output, STREAM_BUFFER_BYTES) }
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
                val ok = context.contentResolver.openInputStream(uri)?.use { inputStream ->
                    restoreFromStream(context, inputStream)
                } ?: false
                if (!ok) throw IllegalStateException("Invalid or empty backup archive")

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
                    val msg = context.getString(R.string.msg_restore_error, e.message ?: "")
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                }
            }
        }
    }
}
