package com.figlock.android.ffi

import com.sun.jna.CallbackThreadInitializer
import com.sun.jna.Native
import uniffi.figlock_ffi.uniffiCallbackInterfaceAccessTokens
import uniffi.figlock_ffi.uniffiCallbackInterfaceBlobStoreFfi
import uniffi.figlock_ffi.uniffiCallbackInterfaceSyncClock
import uniffi.figlock_ffi.uniffiCallbackInterfaceSyncStateStore

/**
 * Keep Rust's threads attached to the JVM while they call back into Kotlin.
 *
 * By default JNA detaches a thread as soon as a callback returns. Drive makes that fatal: the sync engine calls the
 * Kotlin store on a Rust thread, the store calls Rust's `DriveStore`, and that calls Kotlin again for an access token.
 * When the inner callback returned, JNA detached the thread while the outer Kotlin frames were still on its stack and
 * ART aborted ("attempting to detach while still running code"). With detach off the thread stays attached until it
 * exits, which ART handles itself.
 */
internal fun keepCallbackThreadsAttached() {
    val keep = CallbackThreadInitializer(true, false, "figlock-rust")
    listOf(
        uniffiCallbackInterfaceAccessTokens.accessToken,
        uniffiCallbackInterfaceAccessTokens.invalidate,
        uniffiCallbackInterfaceBlobStoreFfi.get,
        uniffiCallbackInterfaceBlobStoreFfi.putNew,
        uniffiCallbackInterfaceBlobStoreFfi.putReplace,
        uniffiCallbackInterfaceBlobStoreFfi.list,
        uniffiCallbackInterfaceBlobStoreFfi.delete,
        uniffiCallbackInterfaceSyncClock.nowMs,
        uniffiCallbackInterfaceSyncStateStore.syncedBefore,
        uniffiCallbackInterfaceSyncStateStore.lastSyncMs,
        uniffiCallbackInterfaceSyncStateStore.signInRefused,
        uniffiCallbackInterfaceSyncStateStore.markSynced,
        uniffiCallbackInterfaceSyncStateStore.markSignInRefused,
        uniffiCallbackInterfaceSyncStateStore.clearSignInRefused,
        uniffiCallbackInterfaceSyncStateStore.forget,
    ).forEach { Native.setCallbackThreadInitializer(it, keep) }
}
