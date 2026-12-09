package com.figlock.android

import uniffi.figlock_ffi.AccessTokens
import uniffi.figlock_ffi.BlobStoreFfi
import uniffi.figlock_ffi.DriveStore
import uniffi.figlock_ffi.StoreFailure

/**
 * Proves the whole chain for the sign-in spike: the Rust Drive store asks Kotlin for a token, Kotlin refreshes it, and
 * Google accepts it for the app data folder. Replaced by the real sync in FIG-184.
 */
object DriveCheck {
    /** Forces a token refresh and lists the app data folder through Rust. Call from a background thread. */
    fun run(tokens: AccessTokens): String =
        try {
            tokens.invalidate()
            val blobs = (DriveStore(tokens, null) as BlobStoreFfi).list("")
            "Drive accepted the refreshed token: ${blobs.size} file(s) in the app data folder."
        } catch (failure: StoreFailure) {
            "Drive check failed: ${failure.javaClass.simpleName}."
        }
}
