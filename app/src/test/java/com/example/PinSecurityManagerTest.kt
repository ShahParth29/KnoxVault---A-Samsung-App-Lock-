package com.example

import com.example.core.security.PinSecurityManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PinSecurityManagerTest {

    @Test
    fun `rejects weak repeating and sequential PINs`() {
        assertFalse(PinSecurityManager.validatePinStrength("12345").isValid)
        assertFalse(PinSecurityManager.validatePinStrength("000000").isValid)
        assertFalse(PinSecurityManager.validatePinStrength("123456").isValid)
        assertFalse(PinSecurityManager.validatePinStrength("987654").isValid)
        assertFalse(PinSecurityManager.validatePinStrength("12ab56").isValid)
        assertTrue(PinSecurityManager.validatePinStrength("492817").isValid)
    }

    @Test
    fun `derives unique salted PBKDF2 hashes and verifies accurately`() {
        val hash1 = PinSecurityManager.derivePinHash("492817".toCharArray())
        val hash2 = PinSecurityManager.derivePinHash("492817".toCharArray())

        assertNotEquals("Each derivation must use a fresh random salt", hash1.saltBase64, hash2.saltBase64)
        assertNotEquals("Different salts must yield distinct hashes", hash1.hashBase64, hash2.hashBase64)

        val serialized = hash1.serialize()
        val parsed = PinSecurityManager.DerivedPinHash.deserialize(serialized)
        assertNotNull(parsed)
        assertTrue(PinSecurityManager.verifyPin("492817".toCharArray(), parsed!!))
        assertFalse(PinSecurityManager.verifyPin("492818".toCharArray(), parsed))
    }

    @Test
    fun `computes exponential lockout backoff after threshold failures`() {
        assertEquals(0L, PinSecurityManager.computeLockoutDurationMillis(4))
        assertEquals(30_000L, PinSecurityManager.computeLockoutDurationMillis(5))
        assertEquals(60_000L, PinSecurityManager.computeLockoutDurationMillis(6))
        assertEquals(120_000L, PinSecurityManager.computeLockoutDurationMillis(7))
    }
}
