package com.figlock.android.vault

import com.figlock.android.auth.KeystoreSealer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import uniffi.figlock_ffi.BlobEntry
import uniffi.figlock_ffi.BlobStoreFfi
import uniffi.figlock_ffi.StoreFailure
import uniffi.figlock_ffi.VaultSession
import uniffi.figlock_ffi.minimumKdfSettings
import java.io.File

/** FIG-403: this phone as the trusted device, adding another one with an invite code (`pairing-recovery.md` 3.2). */
class DeviceInviteTest {
    @get:Rule val temp = TemporaryFolder()

    private val password = "generated-test-password"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After
    fun stop() = scope.cancel()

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
        val pending = repo.startCreation(password)
        val secretKey = pending.secretKeyText()
        val session = repo.commit(pending)
        repo.editor(session) {}.create(ItemDraft.new(ItemKind.Note).copy(title = "Shared Note").withValue("body", "x"))
        return Trusted(repo, session, secretKey)
    }

    /** A store that refuses the answer file the first [times] times, as a dropped connection would. */
    private class FlakyStore(
        private val real: BlobStoreFfi,
        var failAnswers: Int,
    ) : BlobStoreFfi {
        override fun get(path: String): ByteArray = real.get(path)

        override fun putNew(
            path: String,
            bytes: ByteArray,
        ) {
            if (path.endsWith(".resp") && failAnswers > 0) {
                failAnswers--
                throw StoreFailure.Unavailable()
            }
            real.putNew(path, bytes)
        }

        override fun putReplace(
            path: String,
            bytes: ByteArray,
        ) = real.putReplace(path, bytes)

        override fun list(prefix: String): List<BlobEntry> = real.list(prefix)

        override fun delete(path: String) = real.delete(path)
    }

    private fun inbox(store: BlobStoreFfi) = store.list("inbox/").map { it.path }

    @Test
    fun aNewPhoneJoinsAfterThisPhoneApprovesItsRequest() {
        val t = trusted()
        val remote = t.repo.openStore()
        val invite = DeviceInvite.open(t.session, remote, t.repo.openStore())
        assertTrue(
            "a square QR picture",
            invite.qrRows.isNotEmpty() && invite.qrRows.all { it.length == invite.qrRows.size },
        )
        assertNull("no request yet", invite.checkForRequest())
        val second = repository("second")
        val pairing = second.beginPairing(invite.code, remote, state("second"))
        val ask = invite.checkForRequest()
        assertNotNull(ask)
        assertEquals("both devices show the same words", pairing.fingerprint, ask!!.fingerprint)
        invite.approve(t.secretKey)
        assertTrue(pairing.answered())
        assertEquals(
            "only the answer is left in the inbox",
            listOf(".resp"),
            inbox(remote).map {
                ".${it.substringAfterLast(".")}"
            },
        )
        pairing.finish(password)
        val session = second.unlock(password)
        VaultLog(second.openStore()).apply(session, mutableMapOf())
        assertEquals(listOf("Shared Note"), session.items(false).items.map { VaultItem.of(it).title })
    }

    @Test
    fun aMalformedSecretKeyKeepsTheInviteOpenForAnotherTry() {
        val t = trusted()
        val remote = t.repo.openStore()
        val invite = DeviceInvite.open(t.session, remote)
        repository("second").beginPairing(invite.code, remote, state("second"))
        assertNotNull(invite.checkForRequest())
        try {
            invite.approve("FL1-nope")
            fail("a malformed Secret Key must not approve")
        } catch (e: InviteException) {
            assertEquals(InviteFailure.SecretKeyNeeded, e.failure)
        }
        invite.approve(t.secretKey)
        assertEquals(
            "only the answer is left in the inbox",
            listOf(".resp"),
            inbox(remote).map {
                ".${it.substringAfterLast(".")}"
            },
        )
    }

    @Test
    fun anAnswerThatDidNotUploadIsRetriedWithoutApprovingTwice() {
        val t = trusted()
        val flaky = FlakyStore(t.repo.openStore(), failAnswers = 1)
        val invite = DeviceInvite.open(t.session, flaky)
        val second = repository("second")
        val pairing = second.beginPairing(invite.code, flaky, state("second"))
        assertNotNull(invite.checkForRequest())
        try {
            invite.approve(t.secretKey)
            fail("the answer did not upload")
        } catch (e: InviteException) {
            assertEquals(InviteFailure.UploadPending, e.failure)
        }
        assertFalse("not answered yet", pairing.answered())
        invite.approve("")
        assertTrue(pairing.answered())
        pairing.finish(password)
    }

    @Test
    fun endingTheInviteTakesItsFilesOutOfTheInbox() {
        val t = trusted()
        val remote = t.repo.openStore()
        var released = 0
        val invite = DeviceInvite.open(t.session, remote, release = { released++ })
        assertEquals(1, inbox(remote).size)
        invite.end()
        invite.end()
        assertEquals(emptyList<String>(), inbox(remote))
        assertEquals("released once", 1, released)
    }

    @Test
    fun anInviteThatRanOutSaysSo() {
        val t = trusted()
        val remote = t.repo.openStore()
        var now = System.currentTimeMillis()
        val invite = DeviceInvite.open(t.session, remote, clock = { now })
        assertNull(invite.checkForRequest())
        now = invite.expiresAtMs + 1
        try {
            invite.checkForRequest()
            fail("an expired invite has no request to read")
        } catch (e: InviteException) {
            assertEquals(InviteFailure.Expired, e.failure)
        }
    }

    private fun model(
        t: Trusted,
        remote: BlobStoreFfi?,
        presence: PresenceCheck?,
        keep: Boolean = true,
        added: () -> Unit = {},
    ) = AddDeviceModel(
        scope = scope,
        session = t.session,
        openRemote = { remote },
        local = { t.repo.openStore() },
        keptSecretKey = { t.secretKey.takeIf { keep } },
        presence = { presence },
        pollMs = 50,
        onAdded = added,
    )

    private fun waitFor(
        what: String,
        condition: () -> Boolean,
    ) = runBlocking {
        withTimeout(20_000) { while (!condition()) kotlinx.coroutines.delay(25) }
    }.also { assertTrue(what, condition()) }

    @Test
    fun theSheetNeedsSyncToBeOn() =
        runBlocking {
            val t = trusted()
            val model = model(t, remote = null, presence = { true })
            model.start()
            assertEquals(AddPhase.Failed(AddFailure.NeedsSync), model.phase)
        }

    @Test
    fun theSheetShowsTheCodeThenAsksThenAddsAfterThePersonConfirms() =
        runBlocking {
            val t = trusted()
            val remote = t.repo.openStore()
            var asked = 0
            var added = 0
            val model = model(t, remote, presence = { asked++ > 0 }, added = { added++ })
            model.start()
            assertEquals(AddPhase.Showing, model.phase)
            val pairing = repository("second").beginPairing(model.invite!!.code, remote, state("second"))
            waitFor("a request") { model.phase is AddPhase.Asking }
            assertEquals(pairing.fingerprint, (model.phase as AddPhase.Asking).ask.fingerprint)
            model.approve()
            assertEquals("the first prompt is refused", AddDeviceModel.ApprovalError.NotYou, model.approvalError)
            assertTrue(model.phase is AddPhase.Asking)
            model.approve()
            assertTrue(model.phase is AddPhase.Added)
            assertEquals(1, added)
            assertTrue(pairing.answered())
        }

    @Test
    fun aTypedSecretKeyIsNeededWhenThisPhoneKeepsNone() =
        runBlocking {
            val t = trusted()
            val remote = t.repo.openStore()
            val model = model(t, remote, presence = { true }, keep = false)
            model.start()
            repository("second").beginPairing(model.invite!!.code, remote, state("second"))
            waitFor("a request") { model.phase is AddPhase.Asking }
            assertTrue(model.needsSecretKey)
            model.approve()
            assertEquals(AddDeviceModel.ApprovalError.SecretKeyNeeded, model.approvalError)
            model.typedSecretKey = t.secretKey.lowercase()
            model.approve()
            assertTrue(model.phase is AddPhase.Added)
        }

    @Test
    fun decliningTakesTheInviteOutOfTheInbox() =
        runBlocking {
            val t = trusted()
            val remote = t.repo.openStore()
            val model = model(t, remote, presence = { true })
            model.start()
            assertEquals(1, inbox(remote).size)
            model.decline()
            waitFor("an empty inbox") { inbox(remote).isEmpty() }
        }
}
