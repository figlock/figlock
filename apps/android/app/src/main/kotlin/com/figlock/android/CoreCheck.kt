package com.figlock.android

import uniffi.figlock_ffi.generatePassword

/**
 * The app's one call into the Rust core in the skeleton. It exists so the release build keeps a production path
 * through the UniFFI bindings and JNA that the instrumented smoke test can exercise (a test that called the
 * generated bindings directly would make R8 keep them and prove nothing). The vault screens replace it.
 */
object CoreCheck {
    /** A fresh random password from the core, or null when the core cannot be called. */
    fun password(length: Int = 24): String? =
        runCatching { generatePassword(length.toUInt(), true, true, true, true, true) }.getOrNull()
}
