package com.figlock.android.vault

import com.figlock.android.auth.SecretSealer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** A reversible stand-in for the Keystore: it only proves the store seals before it writes and opens after it reads. */
private class XorSealer : SecretSealer {
    override fun seal(plain: ByteArray) =
        byteArrayOf(MAGIC) + plain.map { (it.toInt() xor 0x5a).toByte() }.toByteArray()

    override fun open(sealed: ByteArray): ByteArray? =
        if (sealed.firstOrNull() != MAGIC) null else sealed.drop(1).map { (it.toInt() xor 0x5a).toByte() }.toByteArray()

    private companion object {
        const val MAGIC: Byte = 0x7f
    }
}

class ThrottleStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private fun store() = ThrottleStore(File(folder.root, "throttle.bin"), XorSealer())

    @Test
    fun theCountSurvivesARestart() {
        val saved = PasswordThrottle(failures = 4, pausedUntilMs = 123_456L)
        store().save(saved)
        assertEquals(saved, store().load())
    }

    @Test
    fun nothingSavedMeansNoWrongGuesses() {
        assertEquals(PasswordThrottle(), store().load())
    }

    @Test
    fun aDamagedFileMeansNoWrongGuessesInsteadOfALockout() {
        File(folder.root, "throttle.bin").writeBytes(byteArrayOf(1, 2, 3, 4))
        assertEquals(PasswordThrottle(), store().load())
    }

    @Test
    fun theFileOnDiskIsNotPlainText() {
        store().save(PasswordThrottle(failures = 5, pausedUntilMs = 99_999L))
        assertFalse(File(folder.root, "throttle.bin").readText().contains("99999"))
    }

    @Test
    fun aClearedCountRemovesTheFile() {
        store().save(PasswordThrottle(failures = 1))
        assertTrue(File(folder.root, "throttle.bin").exists())
        store().save(PasswordThrottle())
        assertFalse(File(folder.root, "throttle.bin").exists())
    }

    @Test
    fun aFileThatCannotBeWrittenReturnsFalseInsteadOfThrowing() {
        val blocker = folder.newFile("blocker")
        val store = ThrottleStore(File(blocker, "throttle.bin"), XorSealer())
        assertFalse(store.save(PasswordThrottle(failures = 2)))
    }

    @Test
    fun aSealerThatFailsDoesNotMakeSaveThrow() {
        val failing =
            object : SecretSealer {
                override fun seal(plain: ByteArray): ByteArray = throw IllegalStateException("keystore gone")

                override fun open(sealed: ByteArray): ByteArray? = null
            }
        val store = ThrottleStore(File(folder.root, "throttle.bin"), failing)
        assertFalse(store.save(PasswordThrottle(failures = 2)))
        assertFalse(File(folder.root, "throttle.bin").exists())
    }

    @Test
    fun aSuccessfulSaveReturnsTrue() {
        assertTrue(store().save(PasswordThrottle(failures = 2)))
    }
}
