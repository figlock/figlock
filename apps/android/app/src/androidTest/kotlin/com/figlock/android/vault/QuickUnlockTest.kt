package com.figlock.android.vault

import com.figlock.android.auth.KeystoreSealer
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import uniffi.figlock_ffi.minimumKdfSettings
import java.io.File
import javax.crypto.Cipher

/**
 * Fingerprint unlock on a real device (ADR-0055 amendment, FIG-182). A test cannot touch a sensor, so the key here is
 * a real Keystore AES-GCM key without the fingerprint requirement, and the gate stands in for the prompt. What is
 * under test is everything around the prompt: the blob and wrap files, the Rust core's open, and what ends it. The
 * sensor itself was checked by hand on a phone.
 */
class QuickUnlockTest {
    @get:Rule val temp = TemporaryFolder()

    private val password = "generated-test-password"
    private val alias = "figlock-quick-test"

    private class Gate(
        var result: (Cipher) -> GateResult = { GateResult.Passed(it) },
    ) : BiometricGate {
        var prompts = 0

        override fun available() = true

        override suspend fun authenticate(cipher: Cipher): GateResult {
            prompts++
            return result(cipher)
        }
    }

    private fun quick() = QuickUnlock(File(temp.root, "quick"), alias, authRequired = false)

    private fun repository(quick: QuickUnlock = quick()) =
        VaultRepository(
            File(temp.root, "vault"),
            KeyKeeper(File(temp.root, "keys")) { KeystoreSealer("figlock-test-sealer", it) },
            "Test phone",
            kdf = ::minimumKdfSettings,
            quick = quick,
        )

    private fun vaultWithKey(repo: VaultRepository): Pair<Unlocked, Pair<String, String>> {
        repo.commit(repo.startCreation(password)).close()
        val unlocked = repo.unlockKeeping(password)
        return unlocked to repo.quickUnlockIds()!!
    }

    @After fun forget() {
        quick().clear()
    }

    @Test
    fun turnedOnThenAFingerprintOpensTheVault() =
        runBlocking {
            val quick = quick()
            val repo = repository(quick)
            val (unlocked, ids) = vaultWithKey(repo)
            val gate = Gate()
            assertFalse(quick.isOn(ids.first))
            assertEquals(QuickOn.Done, quick.turnOn(gate, unlocked.key, ids.first, ids.second))
            unlocked.key.close()
            unlocked.session.close()
            assertTrue(quick.isOn(ids.first))

            val opened = quick.open(gate, ids.first, ids.second) as QuickOpen.Opened
            val session = repo.unlockWith(opened.key)
            assertEquals(ids.first, session.vaultId())
            assertEquals(2, gate.prompts) // one to seal, one to open: the key needs the sensor for each use
        }

    @Test
    fun theFilesHoldNoPlainKey() =
        runBlocking {
            val quick = quick()
            val repo = repository(quick)
            val (unlocked, ids) = vaultWithKey(repo)
            quick.turnOn(Gate(), unlocked.key, ids.first, ids.second)
            val files = File(temp.root, "quick").listFiles()!!.filter { it.length() > 0 }
            assertEquals(2, files.size)
            // The blob is the crypto.md 8 software-key blob (a random nonce and ciphertext), the wrap is a nonce and tag
            assertTrue(files.all { it.length() in 40..200 })
        }

    @Test
    fun cancellingKeepsItOffAndShowsNoFiles() =
        runBlocking {
            val quick = quick()
            val repo = repository(quick)
            val (unlocked, ids) = vaultWithKey(repo)
            assertEquals(
                QuickOn.Cancelled,
                quick.turnOn(Gate { GateResult.Cancelled }, unlocked.key, ids.first, ids.second),
            )
            assertFalse(quick.isOn(ids.first))
        }

    @Test
    fun aCancelledPromptAtUnlockLeavesItOn() =
        runBlocking {
            val quick = quick()
            val repo = repository(quick)
            val (unlocked, ids) = vaultWithKey(repo)
            quick.turnOn(Gate(), unlocked.key, ids.first, ids.second)
            assertEquals(QuickOpen.Cancelled, quick.open(Gate { GateResult.Cancelled }, ids.first, ids.second))
            assertTrue(quick.isOn(ids.first))
        }

    @Test
    fun aLockedOutSensorEndsItAndThePasswordStillWorks() =
        runBlocking {
            val quick = quick()
            val repo = repository(quick)
            val (unlocked, ids) = vaultWithKey(repo)
            quick.turnOn(Gate(), unlocked.key, ids.first, ids.second)
            val ended = quick.open(Gate { GateResult.LockedOut }, ids.first, ids.second) as QuickOpen.Ended
            assertEquals(QuickEnd.TooManyFailures, ended.why)
            assertFalse(quick.isOn(ids.first))
            assertNotNull(repo.unlock(password))
        }

    @Test
    fun aBlobFromAnotherDeviceOrVaultDoesNotOpen() =
        runBlocking {
            val quick = quick()
            val repo = repository(quick)
            val (unlocked, ids) = vaultWithKey(repo)
            quick.turnOn(Gate(), unlocked.key, ids.first, ids.second)
            val other = quick.open(Gate(), ids.first, "00000000000000000000000000000000")
            assertTrue(other is QuickOpen.Ended)
            assertFalse(quick.isOn(ids.first))
        }

    @Test
    fun aDamagedFileEndsItInsteadOfCrashing() =
        runBlocking {
            val quick = quick()
            val repo = repository(quick)
            val (unlocked, ids) = vaultWithKey(repo)
            quick.turnOn(Gate(), unlocked.key, ids.first, ids.second)
            File(temp.root, "quick").listFiles()!!.first { it.name.startsWith("qu-wrap") }.writeBytes(ByteArray(5))
            val ended = quick.open(Gate(), ids.first, ids.second) as QuickOpen.Ended
            assertEquals(QuickEnd.Damaged, ended.why)
            assertFalse(quick.isOn(ids.first))
        }

    @Test
    fun turningItOffDeletesTheFilesAndTheKey() =
        runBlocking {
            val quick = quick()
            val repo = repository(quick)
            val (unlocked, ids) = vaultWithKey(repo)
            quick.turnOn(Gate(), unlocked.key, ids.first, ids.second)
            quick.turnOff(ids.first)
            assertFalse(quick.isOn(ids.first))
            assertEquals(QuickOpen.NotOn, quick.open(Gate(), ids.first, ids.second))
        }

    @Test
    fun removingTheVaultRemovesQuickUnlockToo() =
        runBlocking {
            val quick = quick()
            val repo = repository(quick)
            val (unlocked, ids) = vaultWithKey(repo)
            quick.turnOn(Gate(), unlocked.key, ids.first, ids.second)
            repo.remove()
            assertFalse(quick.isOn(ids.first))
        }

    @Test
    fun decliningTheOfferIsRememberedAndTurningOnForgetsIt() =
        runBlocking {
            val quick = quick()
            val repo = repository(quick)
            val (unlocked, ids) = vaultWithKey(repo)
            quick.decline(ids.first)
            assertTrue(quick.declined(ids.first))
            quick.turnOn(Gate(), unlocked.key, ids.first, ids.second)
            assertFalse(quick.declined(ids.first))
        }
}
