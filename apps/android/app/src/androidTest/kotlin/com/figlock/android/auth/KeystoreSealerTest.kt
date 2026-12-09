package com.figlock.android.auth

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Runs against the real Android Keystore on the emulator or phone. */
class KeystoreSealerTest {
    private val plain = "generated-refresh-value".toByteArray()

    private fun sealer(purpose: String = "test") = KeystoreSealer("figlock-test-sealer", purpose)

    @Test
    fun roundTrips() {
        val sealed = sealer().seal(plain)
        assertFalse(String(sealed).contains("generated-refresh-value"))
        assertArrayEquals(plain, sealer().open(sealed))
    }

    @Test
    fun everySealIsDifferent() {
        val sealer = sealer()
        assertFalse(sealer.seal(plain).contentEquals(sealer.seal(plain)))
    }

    @Test
    fun aTamperedBlobDoesNotOpen() {
        val sealed = sealer().seal(plain)
        sealed[sealed.size - 1] = (sealed.last().toInt() xor 1).toByte()
        assertNull(sealer().open(sealed))
        assertNull(sealer().open(ByteArray(5)))
    }

    @Test
    fun aBlobSealedForAnotherPurposeDoesNotOpen() {
        val sealed = sealer("refresh-token").seal(plain)
        assertNull(sealer("device-keys").open(sealed))
        assertNotNull(sealer("refresh-token").open(sealed))
    }
}
