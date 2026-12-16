package br.com.jotdown.util

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileInputStream
import java.util.zip.ZipInputStream

class BackupUtilTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun mapBackupEntryTarget_supportsModernAndLegacyPrefixes() {
        assertEquals("db" to "jotdown_stable.db", BackupUtil.mapBackupEntryTarget("db/jotdown_stable.db"))
        assertEquals("pdfs" to "book.pdf", BackupUtil.mapBackupEntryTarget("pdfs/book.pdf"))
        assertEquals("covers" to "thumb.jpg", BackupUtil.mapBackupEntryTarget("covers/thumb.jpg"))
        assertEquals("audio" to "12/clip.m4a", BackupUtil.mapBackupEntryTarget("audio/12/clip.m4a"))

        assertEquals(
            "db" to "jotdown_stable.db",
            BackupUtil.mapBackupEntryTarget("backup/databases/jotdown_stable.db")
        )
        assertEquals("pdfs" to "book.pdf", BackupUtil.mapBackupEntryTarget("backup/pdfs/book.pdf"))
        assertEquals("pdfs" to "book.pdf", BackupUtil.mapBackupEntryTarget("/backup\\pdfs\\book.pdf"))

        assertNull(BackupUtil.mapBackupEntryTarget("other/file.txt"))
        assertNull(BackupUtil.mapBackupEntryTarget("backup/unknown/x"))
    }

    @Test
    fun everyBackedUpFolder_isRestoredToItself() {
        assertTrue("docs" in BackupUtil.FILE_DIRS)
        for (dir in BackupUtil.FILE_DIRS) {
            assertEquals(dir to "x.bin", BackupUtil.mapBackupEntryTarget("$dir/x.bin"))
        }
    }

    @Test
    fun writeEntriesToZip_reportsMonotonicProgressAndPreservesBytes() {
        val dbBytes = "SQLite test payload repeated\n".repeat(200).toByteArray()
        val pdfBytes = ByteArray(1_200_000) { i -> ((i * 31) and 0xFF).toByte() }

        val dbFile = File(tempFolder.root, "jotdown_stable.db").apply { writeBytes(dbBytes) }
        val pdfFile = File(tempFolder.root, "book.pdf").apply { writeBytes(pdfBytes) }
        val zipFile = File(tempFolder.root, "out.zip")

        val entries = listOf(
            BackupUtil.ZipSourceEntry("db/jotdown_stable.db", dbFile, compress = true),
            BackupUtil.ZipSourceEntry("pdfs/book.pdf", pdfFile, compress = false)
        )
        val total = dbBytes.size.toLong() + pdfBytes.size.toLong()
        val callbacks = mutableListOf<Pair<Long, Long>>()

        BackupUtil.writeEntriesToZip(zipFile, entries) { done, tot ->
            callbacks += done to tot
        }

        assertTrue(callbacks.size >= 3)
        assertEquals(0L to total, callbacks.first())
        assertEquals(total to total, callbacks.last())
        for (i in 1 until callbacks.size) {
            assertTrue(callbacks[i].first >= callbacks[i - 1].first)
            assertEquals(total, callbacks[i].second)
        }

        val extracted = mutableMapOf<String, ByteArray>()
        ZipInputStream(FileInputStream(zipFile)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                extracted[entry.name] = zis.readBytes()
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        assertArrayEquals(dbBytes, extracted["db/jotdown_stable.db"])
        assertArrayEquals(pdfBytes, extracted["pdfs/book.pdf"])
    }
}
