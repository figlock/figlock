package com.figlock.android

import android.content.Intent
import com.figlock.android.auth.DriveAccess
import com.figlock.android.auth.SignInFailure
import com.figlock.android.vault.FileSyncState
import uniffi.figlock_ffi.BlobEntry
import uniffi.figlock_ffi.BlobStoreFfi
import uniffi.figlock_ffi.FolderStore
import uniffi.figlock_ffi.StoreFailure
import uniffi.figlock_ffi.SyncStateStore
import java.io.File

/** A folder standing in for Google Drive in tests: real Rust folder store, a state file, a sign-in flag. */
class FolderDrive(
    private val folder: File,
    private val stateFile: File,
    override var signedIn: Boolean = true,
    /** When set, every call to the store fails like this, as an unreachable or refusing Drive would. */
    var failWith: StoreFailure? = null,
    /** The account Drive says this is, as the real Drive's `about` call would. */
    override var accountEmail: String? = null,
) : DriveAccess {
    override val configured = true

    override fun authorizationIntent() = Intent()

    override fun complete(
        result: Intent?,
        onDone: (SignInFailure?) -> Unit,
    ) {
        signedIn = true
        onDone(null)
    }

    override fun remote(): BlobStoreFfi {
        val real = FolderStore.open(folder.also { it.mkdirs() }.path)
        val failure = failWith ?: return real
        return object : BlobStoreFfi {
            override fun get(path: String): ByteArray = throw failure

            override fun putNew(
                path: String,
                bytes: ByteArray,
            ) = throw failure

            override fun putReplace(
                path: String,
                bytes: ByteArray,
            ) = throw failure

            override fun list(prefix: String): List<BlobEntry> = throw failure

            override fun delete(path: String) = throw failure
        }
    }

    override fun syncState(): SyncStateStore = FileSyncState(stateFile)

    override fun signOut() {
        signedIn = false
    }
}
