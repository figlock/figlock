package com.figlock.android.auth

import android.content.Intent
import uniffi.figlock_ffi.BlobStoreFfi
import uniffi.figlock_ffi.DriveStore
import uniffi.figlock_ffi.SyncStateStore
import java.io.File

/**
 * Google Drive as a place for the vault, as far as the screens need it: sign in, then the store and the sync state of
 * this phone's copy. The screens and the model talk to this, so tests can stand a folder in for Drive.
 */
interface DriveAccess {
    /** False in a build without a Google client id: there is nothing to sign in to. */
    val configured: Boolean
    val signedIn: Boolean

    /** The intent that opens Google's consent page. Start it for a result and pass that to [complete]. */
    fun authorizationIntent(): Intent

    fun complete(
        result: Intent?,
        onDone: (SignInFailure?) -> Unit,
    )

    /** The Drive store. Its calls wait on the network, so use it from a background thread. */
    fun remote(): BlobStoreFfi

    /** What this phone remembers about syncing with Drive. */
    fun syncState(): SyncStateStore

    fun signOut()

    /** Drop what this phone remembers of the Drive copy (its file index and sync state), after the vault was removed. */
    fun forgetSyncState() {}

    /** The Google account this phone is signed in with, as last learned from Drive; null when not known. */
    val accountEmail: String? get() = null

    /** Ask Drive again which account this is. Waits on the network: call it from a background thread. */
    fun refreshAccountEmail(): String? = accountEmail
}

/** The real Drive: the Google session for tokens, and the files that keep Drive's file index and the sync state. */
class GoogleDrive(
    private val session: GoogleSession,
    private val clientId: String,
    private val indexFile: File,
    private val stateFile: File,
) : DriveAccess {
    override val configured: Boolean get() = clientId.isNotEmpty()
    override val signedIn: Boolean get() = session.signedIn

    override fun authorizationIntent(): Intent = session.authorizationIntent()

    override fun complete(
        result: Intent?,
        onDone: (SignInFailure?) -> Unit,
    ) = session.complete(result, onDone)

    override fun remote(): BlobStoreFfi = DriveStore(session, indexFile.path)

    override fun syncState(): SyncStateStore =
        com.figlock.android.vault
            .FileSyncState(stateFile)

    override fun signOut() = session.signOut()

    override fun forgetSyncState() {
        indexFile.delete()
        stateFile.delete()
    }

    override val accountEmail: String? get() = session.accountEmail

    override fun refreshAccountEmail(): String? = session.refreshAccountEmail()
}
