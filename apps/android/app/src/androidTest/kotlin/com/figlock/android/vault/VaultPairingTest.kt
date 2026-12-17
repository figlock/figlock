package com.figlock.android.vault

import com.figlock.android.auth.KeystoreSealer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import uniffi.figlock_ffi.BlobStoreFfi
import uniffi.figlock_ffi.VaultSession
import uniffi.figlock_ffi.minimumKdfSettings
import java.io.File

/** Joining a vault with an invite code: the trusted phone approves, the new phone gets the vault and the key. */
class VaultPairingTest {
    @get:Rule val temp = TemporaryFolder()

    private val password = "generated-test-password"

    private fun repository(name: String) =
        VaultRepository(
            File(temp.root, "$name/vault"),
            KeyKeeper(File(temp.root, "$name/keys")) { KeystoreSealer("figlock-test-sealer", it) },
            "Phone $name",
            kdf = ::minimumKdfSettings,
        )

    private fun state(name: String) = FileSyncState(File(temp.root, "$name/state.properties"))

    private class Trusted(
        val repo: VaultRepository,
        val session: VaultSession,
        val secretKey: String,
    )

    private fun trusted(): Trusted {
        val repo = repository("first")
        val pending = repo.startCreation("generated-test-password")
        val secretKey = pending.secretKeyText()
        val session = repo.commit(pending)
        repo.editor(session) {}.create(ItemDraft.new(ItemKind.Note).copy(title = "Shared Note").withValue("body", "x"))
        return Trusted(repo, session, secretKey)
    }

    /** What the trusted phone does: offer an invite now, and approve the request that arrives. */
    private fun offer(
        trusted: Trusted,
        remote: BlobStoreFfi,
    ): Pair<String, () -> String> {
        val start = trusted.session.createInvite(System.currentTimeMillis().toULong())
        remote.putNew(start.inv.path, start.inv.bytes)
        val approve = {
            val request = remote.get(start.handle.requestPath())
            val shown = start.handle.openRequest(request, System.currentTimeMillis().toULong())!!
            val files = start.handle.approve(trusted.session, trusted.secretKey, System.currentTimeMillis().toULong())
            remote.putReplace(files.record.path, files.record.bytes)
            remote.putNew(files.response.path, files.response.bytes)
            files.remove.forEach(remote::delete)
            shown.fingerprint
        }
        return start.code to approve
    }

    @Test
    fun aNewPhoneJoinsWithTheCodeAfterTheTrustedPhoneApproves() {
        val trusted = trusted()
        val remote = trusted.repo.openStore()
        val (code, approve) = offer(trusted, remote)
        val second = repository("second")
        val pairing = second.beginPairing(code, remote, state("second"))
        assertFalse("not answered yet", pairing.answered())
        val shownOnTrusted = approve()
        assertEquals("both devices show the same words", shownOnTrusted, pairing.fingerprint)
        assertTrue(pairing.answered())
        pairing.finish(password)
        assertTrue(second.keepsSecretKey())
        val session = second.unlock(password)
        VaultLog(second.openStore()).apply(session, mutableMapOf())
        assertEquals(listOf("Shared Note"), session.items(false).items.map { VaultItem.of(it).title })
    }

    @Test
    fun aWrongPasswordDoesNotJoinAndLeavesNothing() {
        val trusted = trusted()
        val remote = trusted.repo.openStore()
        val (code, approve) = offer(trusted, remote)
        val second = repository("second")
        val pairing = second.beginPairing(code, remote, state("second"))
        approve()
        try {
            pairing.finish("not the vault password")
            fail("a wrong password must not join")
        } catch (failure: OpenException) {
            assertEquals(OpenFailure.WrongPassword, failure.failure)
        }
        assertTrue(second.status() is VaultStatus.NoVault)
        assertFalse(second.keepsSecretKey())
    }

    @Test
    fun aCodeThatIsWrongOrForAnotherVaultIsInvalid() {
        val trusted = trusted()
        val remote = trusted.repo.openStore()
        offer(trusted, remote)
        val second = repository("second")
        for (code in listOf("ABCD-EFGH-JKMN-PQRS-TVWX", "not a code")) {
            try {
                second.beginPairing(code, remote, state("second"))
                fail("$code must be refused")
            } catch (failure: OpenException) {
                assertEquals(OpenFailure.InvalidCode, failure.failure)
            }
        }
    }

    @Test
    fun aCodeCanBeUsedOnlyOnce() {
        val trusted = trusted()
        val remote = trusted.repo.openStore()
        val (code, _) = offer(trusted, remote)
        repository("second").beginPairing(code, remote, state("second"))
        try {
            repository("third").beginPairing(code, remote, state("third"))
            fail("the invite was already answered")
        } catch (failure: OpenException) {
            assertEquals(OpenFailure.AlreadyAnswered, failure.failure)
        }
    }
}
