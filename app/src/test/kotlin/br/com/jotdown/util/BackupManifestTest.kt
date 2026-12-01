package br.com.jotdown.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupManifestTest {

    private val sample = BackupManifest(
        appVersionName = "3.1.0",
        appVersionCode = 47L,
        dbVersion = 24,
        createdAt = 1_764_547_200_000L,
        device = "Google Pixel 8"
    )

    @Test
    fun toJson_roundTripsThroughParse() {
        val parsed = BackupManifest.parse(sample.toJson())
        assertEquals(sample, parsed)
    }

    @Test
    fun toJson_containsExpectedKeys() {
        val json = sample.toJson()
        for (key in listOf("format", "appVersionName", "appVersionCode", "dbVersion", "createdAt", "device")) {
            assertTrue("missing $key", json.contains("\"$key\""))
        }
        assertTrue(json.contains("\"format\":1"))
    }

    @Test
    fun parse_ignoresUnknownFieldsAndToleratesMissingOptionalOnes() {
        val parsed = BackupManifest.parse("""{"dbVersion":23,"extra":{"a":[1,2]},"format":1}""")
        assertNotNull(parsed)
        assertEquals(23, parsed!!.dbVersion)
        assertNull(parsed.appVersionName)
        assertNull(parsed.device)
        assertEquals(0L, parsed.appVersionCode)
    }

    @Test
    fun parse_returnsNullForMalformedInput() {
        assertNull(BackupManifest.parse(null))
        assertNull(BackupManifest.parse(""))
        assertNull(BackupManifest.parse("not json {"))
        assertNull(BackupManifest.parse("[1,2,3]"))
        assertNull(BackupManifest.parse("""{"format":1}"""))
        assertNull(BackupManifest.parse("""{"dbVersion":"abc"}"""))
        assertNull(BackupManifest.parse("""{"dbVersion":null}"""))
    }

    @Test
    fun isRestorable_acceptsMissingManifestAndSameOrOlderSchema() {
        assertTrue(BackupManifest.isRestorable(null, 24))
        assertTrue(BackupManifest.isRestorable(sample.copy(dbVersion = 24), 24))
        assertTrue(BackupManifest.isRestorable(sample.copy(dbVersion = 10), 24))
        assertFalse(BackupManifest.isRestorable(sample.copy(dbVersion = 25), 24))
    }

    @Test
    fun mapEntry_currentLayout() {
        assertEquals("db" to "jotdown_stable.db", BackupManifest.mapEntry("db/jotdown_stable.db"))
        assertEquals("db" to "jotdown_stable.db-wal", BackupManifest.mapEntry("db/jotdown_stable.db-wal"))
        assertEquals("pdfs" to "a.pdf", BackupManifest.mapEntry("pdfs/a.pdf"))
        assertEquals("covers" to "c.jpg", BackupManifest.mapEntry("covers/c.jpg"))
        assertEquals("audio" to "42/rec.m4a", BackupManifest.mapEntry("audio/42/rec.m4a"))
    }

    @Test
    fun mapEntry_legacyDriveLayout() {
        assertEquals("db" to "jotdown_stable.db", BackupManifest.mapEntry("backup/databases/jotdown_stable.db"))
        assertEquals("pdfs" to "doc.pdf", BackupManifest.mapEntry("backup/pdfs/doc.pdf"))
    }

    @Test
    fun mapEntry_skipsManifestDirectoriesAndUnknownRoots() {
        assertNull(BackupManifest.mapEntry("manifest.json"))
        assertNull(BackupManifest.mapEntry("pdfs/"))
        assertNull(BackupManifest.mapEntry("audio/42/"))
        assertNull(BackupManifest.mapEntry("db/"))
        assertNull(BackupManifest.mapEntry("backup/databases/"))
        assertNull(BackupManifest.mapEntry("other/file.txt"))
        assertNull(BackupManifest.mapEntry("backup/other/file.txt"))
        assertNull(BackupManifest.mapEntry(""))
        assertNull(BackupManifest.mapEntry("pdfsx/a.pdf"))
    }

    @Test
    fun mapEntry_doesNotCrashOnTraversalLikeNames() {
        // A validação de caminho fica com resolveSafeTarget
        assertEquals("pdfs" to "../../x", BackupManifest.mapEntry("pdfs/../../x"))
        assertNull(BackupManifest.mapEntry("../../etc/passwd"))
        assertEquals("db" to "x.db", BackupManifest.mapEntry("/db/x.db"))
    }
}
