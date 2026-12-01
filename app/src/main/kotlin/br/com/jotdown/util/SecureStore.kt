package br.com.jotdown.util

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Small encrypted key-value store for secrets (passwords, tokens).
 *
 * Values are encrypted with AES/GCM using a key kept in the Android Keystore and
 * stored as `base64(iv):base64(ciphertext)` in the `jotdown_secure` preferences.
 *
 * The app has `allowBackup="true"`: the preferences file may be restored on another
 * device or after a reinstall, but Keystore keys are never backed up. Such values
 * fail to decrypt; they are then dropped and read as null, so the user just has to
 * enter the secret again.
 */
object SecureStore {

    private const val TAG = "SecureStore"
    private const val PREFS_NAME = "jotdown_secure"
    private const val KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "jotdown_secure_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128

    private val keyLock = Any()

    fun putString(context: Context, key: String, value: String?) {
        val prefs = prefs(context)
        if (value == null) {
            prefs.edit().remove(key).commit()
            return
        }
        try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val ciphertext = cipher.doFinal(value.toByteArray(Charsets.UTF_8))
            val encoded = Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
                Base64.encodeToString(ciphertext, Base64.NO_WRAP)
            prefs.edit().putString(key, encoded).commit()
        } catch (e: Exception) {
            Log.e(TAG, "Failed to encrypt value for '$key'", e)
            // Never leave a stale secret behind when the new one could not be stored.
            prefs.edit().remove(key).commit()
        }
    }

    fun getString(context: Context, key: String): String? {
        val prefs = prefs(context)
        val stored = prefs.getString(key, null) ?: return null
        return try {
            val sep = stored.indexOf(':')
            require(sep > 0) { "malformed value" }
            val iv = Base64.decode(stored.substring(0, sep), Base64.NO_WRAP)
            val ciphertext = Base64.decode(stored.substring(sep + 1), Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (e: Exception) {
            // Key lost (restore/reinstall) or corrupted value: drop it instead of crashing.
            Log.w(TAG, "Failed to decrypt value for '$key'; removing it", e)
            prefs.edit().remove(key).commit()
            null
        }
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun getOrCreateKey(): SecretKey {
        synchronized(keyLock) {
            val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
            val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            if (existing != null) return existing
            return generateKey()
        }
    }

    private fun generateKey(): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE)
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }
}
