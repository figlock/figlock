package com.figlock.android.auth

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** A reversible stand-in for the Keystore: it only proves the store seals before it writes and opens after it reads. */
private class XorSealer(
    private val key: Int = 0x5a,
) : SecretSealer {
    override fun seal(plain: ByteArray) = byteArrayOf(MAGIC) + plain.map { (it.toInt() xor key).toByte() }.toByteArray()

    override fun open(sealed: ByteArray): ByteArray? =
        if (sealed.firstOrNull() != MAGIC) null else sealed.drop(1).map { (it.toInt() xor key).toByte() }.toByteArray()

    private companion object {
        const val MAGIC: Byte = 0x7f
    }
}

class AuthStateStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private fun store(name: String = "google.auth") = AuthStateStore(File(folder.root, name), XorSealer())

    @Test
    fun roundTripsTheState() {
        val store = store()
        store.save("""{"refreshToken":"generated-value"}""")
        assertEquals("""{"refreshToken":"generated-value"}""", store.load())
    }

    @Test
    fun theFileOnDiskIsNotThePlainState() {
        store().save("generated-refresh-value")
        val onDisk = File(folder.root, "google.auth").readBytes()
        assertFalse(String(onDisk).contains("generated-refresh-value"))
    }

    @Test
    fun missingOrUnreadableMeansSignedOut() {
        assertNull(store().load())
        File(folder.root, "google.auth").writeBytes(byteArrayOf(1, 2, 3))
        assertNull(store().load())
    }

    @Test
    fun saveReplacesAndLeavesNoTempFile() {
        val store = store()
        store.save("one")
        store.save("two")
        assertEquals("two", store.load())
        assertArrayEquals(arrayOf("google.auth"), folder.root.list())
    }

    @Test
    fun clearSignsOut() {
        val store = store()
        store.save("one")
        store.clear()
        assertNull(store.load())
    }
}
