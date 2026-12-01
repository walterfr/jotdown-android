package br.com.jotdown.data.sync

import android.content.Context
import android.content.SharedPreferences

/** Registry of backup destinations plus their per-backend auto-backup switches. */
object CloudBackends {
    private const val PREFS = "jotdown_cloud_backup"
    private const val KEY_INTERVAL_HOURS = "periodic_backup_hours"

    @Suppress("UNUSED_PARAMETER")
    fun all(context: Context): List<CloudBackend> =
        listOf(GoogleDriveBackend, WebDavBackend) + FlavorCloudBackends.extra()

    fun byId(context: Context, id: String): CloudBackend? = all(context).firstOrNull { it.id == id }

    // Google Drive was the only automatic destination before this registry
    // existed, so it stays on by default; every other backend is opt-in.
    fun isAutoBackupEnabled(context: Context, id: String): Boolean =
        prefs(context).getBoolean(autoKey(id), id == GoogleDriveBackend.ID)

    fun setAutoBackupEnabled(context: Context, id: String, enabled: Boolean) {
        prefs(context).edit().putBoolean(autoKey(id), enabled).apply()
    }

    /** Interval of the shared periodic BackupWorker, as last chosen in Settings. */
    fun backupIntervalHours(context: Context): Long =
        prefs(context).getLong(KEY_INTERVAL_HOURS, 1L)

    fun setBackupIntervalHours(context: Context, hours: Long) {
        prefs(context).edit().putLong(KEY_INTERVAL_HOURS, hours).apply()
    }

    private fun autoKey(id: String) = "auto_backup_$id"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
