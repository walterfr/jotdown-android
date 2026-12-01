package br.com.jotdown.data.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WebDavConfigStoreTest {

    private class MemoryKeyValue(
        initial: Map<String, String> = emptyMap(),
        private val failWrites: Boolean = false
    ) : WebDavConfigStore.KeyValue {
        private val map = initial.toMutableMap()
        override fun get(key: String): String? = map[key]
        override fun put(key: String, value: String?) {
            if (failWrites) return
            if (value == null) map.remove(key) else map[key] = value
        }
    }

    private val legacyKey = WebDavConfigStore.KEY_LEGACY_PASSWORD
    private val secureKey = WebDavConfigStore.SECURE_KEY_PASSWORD

    @Test
    fun movesPlainPasswordToSecureStore() {
        val plain = MemoryKeyValue(mapOf(legacyKey to "s3cret", "url" to "https://x"))
        val secure = MemoryKeyValue()

        assertTrue(WebDavConfigStore.migrate(plain, secure))

        assertEquals("s3cret", secure.get(secureKey))
        assertNull(plain.get(legacyKey))
        assertEquals("https://x", plain.get("url"))
    }

    @Test
    fun isIdempotent() {
        val plain = MemoryKeyValue(mapOf(legacyKey to "s3cret"))
        val secure = MemoryKeyValue()

        WebDavConfigStore.migrate(plain, secure)
        assertFalse(WebDavConfigStore.migrate(plain, secure))

        assertEquals("s3cret", secure.get(secureKey))
        assertNull(plain.get(legacyKey))
    }

    @Test
    fun noLegacyPasswordLeavesSecureUntouched() {
        val plain = MemoryKeyValue()
        val secure = MemoryKeyValue(mapOf(secureKey to "existing"))

        assertFalse(WebDavConfigStore.migrate(plain, secure))

        assertEquals("existing", secure.get(secureKey))
    }

    @Test
    fun emptyLegacyPasswordIsRemovedWithoutTouchingSecure() {
        val plain = MemoryKeyValue(mapOf(legacyKey to ""))
        val secure = MemoryKeyValue(mapOf(secureKey to "existing"))

        assertTrue(WebDavConfigStore.migrate(plain, secure))

        assertNull(plain.get(legacyKey))
        assertEquals("existing", secure.get(secureKey))
    }

    @Test
    fun keepsPlainPasswordWhenSecureWriteFails() {
        val plain = MemoryKeyValue(mapOf(legacyKey to "s3cret"))
        val secure = MemoryKeyValue(failWrites = true)

        assertFalse(WebDavConfigStore.migrate(plain, secure))

        assertEquals("s3cret", plain.get(legacyKey))
        assertNull(secure.get(secureKey))
    }
}
