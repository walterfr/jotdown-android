package br.com.jotdown.data.sync

import android.content.Context
import android.content.SharedPreferences
import br.com.jotdown.util.SecureStore

data class WebDavConfig(
    val url: String = "",
    val filename: String = "",
    val username: String = "",
    val password: String = ""
)

/**
 * WebDAV settings. Non-secret fields live in the `jotdown_webdav` preferences;
 * the password lives in [SecureStore]. Older versions kept the password in plain
 * text in `jotdown_webdav`; [load] moves it to [SecureStore] on first read.
 */
object WebDavConfigStore {

    const val DEFAULT_FILENAME = "jotdown_backup.zip"

    internal const val PREFS_NAME = "jotdown_webdav"
    internal const val KEY_URL = "url"
    internal const val KEY_FILENAME = "filename"
    internal const val KEY_USERNAME = "username"
    internal const val KEY_LEGACY_PASSWORD = "password"
    internal const val SECURE_KEY_PASSWORD = "webdav_password"

    /** Minimal key-value view, so the migration can be tested without Android. */
    internal interface KeyValue {
        fun get(key: String): String?
        fun put(key: String, value: String?)
    }

    fun load(context: Context): WebDavConfig {
        val prefs = prefs(context)
        val secure = secureKeyValue(context)
        migrate(prefsKeyValue(prefs), secure)
        return WebDavConfig(
            url = prefs.getString(KEY_URL, "") ?: "",
            filename = prefs.getString(KEY_FILENAME, DEFAULT_FILENAME) ?: DEFAULT_FILENAME,
            username = prefs.getString(KEY_USERNAME, "") ?: "",
            password = secure.get(SECURE_KEY_PASSWORD) ?: ""
        )
    }

    fun save(context: Context, config: WebDavConfig) {
        prefs(context).edit()
            .putString(KEY_URL, config.url)
            .putString(KEY_FILENAME, config.filename)
            .putString(KEY_USERNAME, config.username)
            .remove(KEY_LEGACY_PASSWORD)
            .apply()
        SecureStore.putString(context, SECURE_KEY_PASSWORD, config.password.ifEmpty { null })
    }

    /**
     * Moves a legacy plain-text password from [plain] to [secure]. The plain entry is
     * removed only after the secure copy reads back correctly, so a Keystore failure
     * never loses the password. Idempotent. Returns true if [plain] was cleaned up.
     */
    internal fun migrate(plain: KeyValue, secure: KeyValue): Boolean {
        val legacy = plain.get(KEY_LEGACY_PASSWORD) ?: return false
        if (legacy.isNotEmpty()) {
            secure.put(SECURE_KEY_PASSWORD, legacy)
            if (secure.get(SECURE_KEY_PASSWORD) != legacy) return false
        }
        plain.put(KEY_LEGACY_PASSWORD, null)
        return true
    }

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun prefsKeyValue(prefs: SharedPreferences) = object : KeyValue {
        override fun get(key: String): String? = prefs.getString(key, null)
        override fun put(key: String, value: String?) {
            // commit(): removing the plain-text password must be durable.
            val editor = prefs.edit()
            if (value == null) editor.remove(key) else editor.putString(key, value)
            editor.commit()
        }
    }

    private fun secureKeyValue(context: Context) = object : KeyValue {
        override fun get(key: String): String? = SecureStore.getString(context, key)
        override fun put(key: String, value: String?) = SecureStore.putString(context, key, value)
    }
}
