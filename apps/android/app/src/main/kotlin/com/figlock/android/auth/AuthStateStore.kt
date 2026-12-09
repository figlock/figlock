package com.figlock.android.auth

import java.io.File

/**
 * Where the Google sign-in state (it holds the refresh token) lives: one file in the app's no-backup folder, sealed
 * by [sealer]. Anything unreadable counts as signed out, so a wiped Keystore key or a damaged file asks the person to
 * sign in again and never crashes.
 */
class AuthStateStore(
    private val file: File,
    private val sealer: SecretSealer,
) {
    fun load(): String? =
        runCatching { file.readBytes() }
            .getOrNull()
            ?.let { sealer.open(it) }
            ?.toString(Charsets.UTF_8)

    fun save(json: String) {
        val temp = File(file.parentFile, file.name + ".tmp")
        temp.writeBytes(sealer.seal(json.toByteArray(Charsets.UTF_8)))
        check(temp.renameTo(file)) { "could not replace the sign-in file" }
    }

    fun clear() {
        file.delete()
    }
}
