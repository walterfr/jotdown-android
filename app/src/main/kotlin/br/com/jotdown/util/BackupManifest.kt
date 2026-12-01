package br.com.jotdown.util

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * Metadata written as `manifest.json` inside the backup zip.
 * Pure Kotlin (Gson only) so it can be unit-tested on the JVM.
 */
data class BackupManifest(
    val format: Int = CURRENT_FORMAT,
    val appVersionName: String?,
    val appVersionCode: Long,
    val dbVersion: Int,
    val createdAt: Long,
    val device: String?
) {

    // JsonObject manual: não depende de reflexão (R8 pode renomear os campos)
    fun toJson(): String {
        val obj = JsonObject()
        obj.addProperty("format", format)
        obj.addProperty("appVersionName", appVersionName)
        obj.addProperty("appVersionCode", appVersionCode)
        obj.addProperty("dbVersion", dbVersion)
        obj.addProperty("createdAt", createdAt)
        obj.addProperty("device", device)
        return obj.toString()
    }

    companion object {
        const val FILE_NAME = "manifest.json"
        const val CURRENT_FORMAT = 1

        const val STAGING_DB = "db"
        const val STAGING_PDFS = "pdfs"
        const val STAGING_COVERS = "covers"
        const val STAGING_AUDIO = "audio"
        val STAGING_SUBDIRS = listOf(STAGING_DB, STAGING_PDFS, STAGING_COVERS, STAGING_AUDIO)

        // Layout atual (BackupUtil) e layout antigo do Google Drive (ZipUtil.zipDirectory de cache/backup)
        private val ENTRY_PREFIXES = listOf(
            "db/" to STAGING_DB,
            "pdfs/" to STAGING_PDFS,
            "covers/" to STAGING_COVERS,
            "audio/" to STAGING_AUDIO,
            "backup/databases/" to STAGING_DB,
            "backup/pdfs/" to STAGING_PDFS
        )

        /** Tolerant parser: unknown fields are ignored, malformed or incomplete JSON returns null. */
        fun parse(json: String?): BackupManifest? {
            if (json.isNullOrBlank()) return null
            return try {
                val element = JsonParser.parseString(json)
                if (!element.isJsonObject) return null
                val obj = element.asJsonObject
                val dbVersion = obj.intOrNull("dbVersion") ?: return null
                BackupManifest(
                    format = obj.intOrNull("format") ?: CURRENT_FORMAT,
                    appVersionName = obj.stringOrNull("appVersionName"),
                    appVersionCode = obj.longOrNull("appVersionCode") ?: 0L,
                    dbVersion = dbVersion,
                    createdAt = obj.longOrNull("createdAt") ?: 0L,
                    device = obj.stringOrNull("device")
                )
            } catch (e: Exception) {
                null
            }
        }

        /** Backups without manifest (older app versions) are accepted. */
        fun isRestorable(manifest: BackupManifest?, installedDbVersion: Int): Boolean {
            if (manifest == null) return true
            return manifest.dbVersion <= installedDbVersion
        }

        /**
         * Maps a zip entry to (staging subdir, relative path), or null when the entry is skipped.
         * Path traversal is NOT checked here; callers must still use a safe resolver.
         */
        fun mapEntry(entryName: String): Pair<String, String>? {
            val name = entryName.replace('\\', '/').trimStart('/')
            if (name.isEmpty() || name.endsWith("/")) return null
            if (name == FILE_NAME) return null
            for ((prefix, subdir) in ENTRY_PREFIXES) {
                if (name.startsWith(prefix)) {
                    val rel = name.removePrefix(prefix)
                    return if (rel.isBlank()) null else subdir to rel
                }
            }
            return null
        }

        private fun JsonObject.primitiveOrNull(key: String): JsonElement? {
            val value = get(key) ?: return null
            return if (value.isJsonPrimitive) value else null
        }

        private fun JsonObject.intOrNull(key: String): Int? {
            val p = primitiveOrNull(key)?.asJsonPrimitive ?: return null
            if (!p.isNumber) return null
            return runCatching { p.asInt }.getOrNull()
        }

        private fun JsonObject.longOrNull(key: String): Long? {
            val p = primitiveOrNull(key)?.asJsonPrimitive ?: return null
            if (!p.isNumber) return null
            return runCatching { p.asLong }.getOrNull()
        }

        private fun JsonObject.stringOrNull(key: String): String? {
            val p = primitiveOrNull(key)?.asJsonPrimitive ?: return null
            return if (p.isString) p.asString else null
        }
    }
}

/** Failure raised by the checked restore. */
class BackupRestoreException(val reason: Reason, message: String) : Exception(message) {
    enum class Reason { INVALID_ARCHIVE, NEWER_SCHEMA, IO_ERROR }
}
