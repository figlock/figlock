package com.figlock.android.vault

import com.figlock.android.auth.KeystoreSealer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import uniffi.figlock_ffi.minimumKdfSettings
import java.io.File

/**
 * The local vault on a real device: create, store, reopen, and what happens when something goes wrong. The cost is the
 * core's minimum so the tests are quick; the crypto is the real core and the keys are sealed by the real Keystore.
 */
class VaultRepositoryTest {
    @get:Rule val temp = TemporaryFolder()

    private val password = "generated-test-password"

    private fun keeper() = KeyKeeper(File(temp.root, "keys")) { KeystoreSealer("figlock-test-sealer", it) }

    private fun repository(
        keeper: KeyKeeper = keeper(),
        vault: File = File(temp.root, "vault"),
    ) = VaultRepository(vault, keeper, "Test phone", kdf = ::minimumKdfSettings)

    private fun createAndStore(repo: VaultRepository = repository()): PendingVault =
        repo.startCreation(password).also { repo.commit(it) }

    private fun allFileBytes(): List<ByteArray> =
        temp.root
            .walkTopDown()
            .filter {
                it.isFile
            }.map { it.readBytes() }
            .toList()

    @Test
    fun aFreshPhoneHasNoVault() {
        assertEquals(VaultStatus.NoVault, repository().status())
    }

    @Test
    fun aCreatedVaultIsStoredAndReopensFromDisk() {
        val pending = createAndStore()
        val reopened = repository() // a new instance, as after a process restart
        val ready = reopened.status() as VaultStatus.Ready
        assertTrue(ready.vaultId.isNotEmpty())
        val session = reopened.unlock(password)
        assertEquals(ready.vaultId, session.vaultId())
        assertTrue(session.items(false).items.isEmpty())
        assertTrue(pending.secretKeyText().startsWith("FL1-"))
    }

    @Test
    fun theStoredFilesFollowTheSharedLayout() {
        createAndStore()
        assertTrue(File(temp.root, "vault/vault.json").isFile)
        assertEquals(1, File(temp.root, "vault/devices").listFiles()?.size)
    }

    @Test
    fun aWrongPasswordIsRefused() {
        createAndStore()
        val failure = runCatching { repository().unlock("not-the-password") }.exceptionOrNull() as? UnlockException
        assertEquals(UnlockFailure.WrongCredentials, failure?.failure)
    }

    @Test
    fun theSecretKeyAndDeviceKeysAreNeverStoredInThePlain() {
        val secretKey = createAndStore().secretKeyText()
        allFileBytes().forEach { assertFalse(String(it, Charsets.ISO_8859_1).contains(secretKey)) }
        assertTrue(File(temp.root, "keys").listFiles()!!.size == 2)
    }

    @Test
    fun withoutAKeptSecretKeyTheTypedOneIsNeededAndThenKept() {
        val keeper = keeper()
        val secretKey = createAndStore(repository(keeper)).secretKeyText()
        val vaultId = (repository(keeper).status() as VaultStatus.Ready).vaultId
        keeper.forgetSecretKey(vaultId)
        assertNull(keeper.secretKey(vaultId))
        val refused = runCatching { repository(keeper).unlock(password) }.exceptionOrNull() as? UnlockException
        assertEquals(UnlockFailure.WrongCredentials, refused?.failure)
        repository(keeper).unlock(password, secretKey)
        assertEquals(secretKey, keeper.secretKey(vaultId))
    }

    @Test
    fun theSecretKeyPdfIsMadeFromTheKeptKeyAndIsNullOnceThePhoneForgetsIt() {
        val keeper = keeper()
        createAndStore(repository(keeper))
        val repo = repository(keeper)
        val pdf = repo.secretKeyKit("Google Drive", "2026-12-13")!!
        assertEquals("%PDF", pdf.copyOfRange(0, 4).toString(Charsets.US_ASCII))
        assertNull(
            "a bad date is refused rather than printed",
            runCatching {
                repo.secretKeyKit("Phone", "yesterday")
            }.getOrNull(),
        )
        keeper.forgetSecretKey((repo.status() as VaultStatus.Ready).vaultId)
        assertNull(repo.secretKeyKit("Google Drive", "2026-12-13"))
    }

    @Test
    fun aSecondVaultIsRefusedAndTheFirstIsUntouched() {
        val repo = repository()
        createAndStore(repo)
        val before = (repo.status() as VaultStatus.Ready).vaultId
        try {
            repo.commit(repo.startCreation("another-generated-password"))
            fail("a second vault was stored")
        } catch (_: IllegalStateException) {
        }
        assertEquals(before, (repo.status() as VaultStatus.Ready).vaultId)
        repo.unlock(password)
    }

    @Test
    fun aFailedStoreLeavesNoKeysAndNoVault() {
        val keeper = keeper()
        val blocked = File(temp.root, "vault").also { it.writeText("a file where the folder should be") }
        val repo = repository(keeper, blocked)
        val pending = repo.startCreation(password)
        assertTrue(runCatching { repo.commit(pending) }.isFailure)
        assertEquals(VaultStatus.NoVault, repository(keeper, blocked).status())
        assertTrue(File(temp.root, "keys").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun aCorruptExistingVaultFileSurvivesARefusedCommit() {
        val keeper = keeper()
        val repo = repository(keeper)
        val vaultJson = File(temp.root, "vault/vault.json").also { it.parentFile!!.mkdirs() }
        vaultJson.writeText("not a vault")
        File(temp.root, "vault/devices").mkdirs()
        File(temp.root, "vault/devices/keep.json").writeText("device")
        assertTrue(runCatching { repo.commit(repo.startCreation(password)) }.exceptionOrNull() is IllegalStateException)
        assertEquals("not a vault", vaultJson.readText())
        assertEquals("device", File(temp.root, "vault/devices/keep.json").readText())
        assertTrue(File(temp.root, "keys").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun removeClearsTheKeysEvenWhenTheVaultFileIsCorrupt() {
        val repo = repository()
        createAndStore(repo)
        File(temp.root, "vault/vault.json").writeText("not a vault")
        repo.remove()
        assertTrue(File(temp.root, "keys").listFiles().orEmpty().isEmpty())
        assertFalse(File(temp.root, "vault").exists())
    }

    @Test
    fun removeWipesTheVaultAndItsKeys() {
        val repo = repository()
        createAndStore(repo)
        repo.remove()
        assertEquals(VaultStatus.NoVault, repo.status())
        assertTrue(File(temp.root, "keys").listFiles().orEmpty().isEmpty())
    }

    @Test
    fun keysSealedForOneVaultDoNotOpenForAnother() {
        val keeper = keeper()
        val pending = createAndStore(repository(keeper))
        val vaultId = (repository(keeper).status() as VaultStatus.Ready).vaultId
        val keys = File(temp.root, "keys")
        File(keys, "secret-key-$vaultId.bin").copyTo(File(keys, "secret-key-other-vault.bin"))
        File(keys, "device-keys-$vaultId.bin").copyTo(File(keys, "device-keys-other-vault.bin"))
        assertNull(keeper.secretKey("other-vault"))
        assertNull(keeper.deviceKeys("other-vault"))
        assertNotNull(keeper.secretKey(vaultId))
        assertEquals(pending.secretKeyText(), keeper.secretKey(vaultId))
    }
}
