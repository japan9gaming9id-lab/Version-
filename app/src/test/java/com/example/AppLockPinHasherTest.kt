package com.example

import com.example.security.PinHasher
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLockPinHasherTest {

    @Test
    fun `pin hash and verify succeeds for exact pin and rejects wrong pin`() {
        val hashed = PinHasher.hashSecret("4829")
        assertTrue(hashed.saltBase64.isNotBlank())
        assertTrue(hashed.hashBase64.isNotBlank())

        assertTrue(PinHasher.verifySecret("4829", hashed.saltBase64, hashed.hashBase64))
        assertFalse(PinHasher.verifySecret("4820", hashed.saltBase64, hashed.hashBase64))
        assertFalse(PinHasher.verifySecret("", hashed.saltBase64, hashed.hashBase64))
        assertFalse(PinHasher.verifySecret("4829", "", hashed.hashBase64))
        assertFalse(PinHasher.verifySecret("4829", hashed.saltBase64, "invalid_base64!"))
    }

    @Test
    fun `hashing same pin twice produces distinct random salts and hashes`() {
        val first = PinHasher.hashSecret("123456")
        val second = PinHasher.hashSecret("123456")
        assertNotEquals(first.saltBase64, second.saltBase64)
        assertNotEquals(first.hashBase64, second.hashBase64)
        assertTrue(PinHasher.verifySecret("123456", first.saltBase64, first.hashBase64))
        assertTrue(PinHasher.verifySecret("123456", second.saltBase64, second.hashBase64))
    }

    @Test
    fun `security answer normalization is case and whitespace insensitive`() {
        val normalized = PinHasher.normalizeSecurityAnswer("  Jaipur  ")
        assertEquals("jaipur", normalized)
        val stored = PinHasher.hashSecret(normalized)
        assertTrue(
            PinHasher.verifySecret(
                PinHasher.normalizeSecurityAnswer("JAIPUR"),
                stored.saltBase64,
                stored.hashBase64
            )
        )
        assertFalse(
            PinHasher.verifySecret(
                PinHasher.normalizeSecurityAnswer("Delhi"),
                stored.saltBase64,
                stored.hashBase64
            )
        )
    }

    @Test
    fun `base64 roundtrip matches exact bytes`() {
        val samples = listOf(
            byteArrayOf(),
            byteArrayOf(1),
            byteArrayOf(1, 2),
            byteArrayOf(1, 2, 3),
            ByteArray(32) { it.toByte() }
        )
        samples.forEach { raw ->
            val encoded = PinHasher.encodeBase64(raw)
            val decoded = PinHasher.decodeBase64(encoded)
            assertArrayEquals(raw, decoded)
        }
    }
}
