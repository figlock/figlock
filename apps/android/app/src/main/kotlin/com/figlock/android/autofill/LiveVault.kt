package com.figlock.android.autofill

import com.figlock.android.vault.VaultBrowser

/**
 * The vault the app has open right now, if any, for the autofill service to read (ADR-0055 decision 7: the service runs
 * in the app's process and shares its session). Null while the vault is locked. The service never keeps what it reads.
 */
class LiveVault {
    @Volatile
    var browser: VaultBrowser? = null
}
