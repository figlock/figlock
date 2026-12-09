package com.figlock.android.vault

import com.figlock.android.auth.SecretSealer
import java.io.File

/**
 * Keeps the [PasswordThrottle] in one sealed file in the no-backup folder. A missing or damaged file means no wrong
 * guesses yet, so a wiped Keystore key never locks the owner out of their own phone.
 */
class ThrottleStore(
    private val file: File,
    private val sealer: SecretSealer,
) {
    fun load(): PasswordThrottle {
        val text =
            runCatching { file.readBytes() }.getOrNull()?.let { sealer.open(it) }?.toString(Charsets.UTF_8)
                ?: return PasswordThrottle()
        val parts = text.split(SEPARATOR)
        val failures = parts.getOrNull(0)?.toIntOrNull() ?: return PasswordThrottle()
        val pausedUntil = parts.getOrNull(1)?.toLongOrNull()?.takeIf { it > 0 }
        return PasswordThrottle(failures.coerceAtLeast(0), pausedUntil)
    }

    fun save(throttle: PasswordThrottle) {
        if (throttle == PasswordThrottle()) {
            file.delete()
            return
        }
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, file.name + ".tmp")
        val text = "${throttle.failures}$SEPARATOR${throttle.pausedUntilMs ?: 0}"
        temp.writeBytes(sealer.seal(text.toByteArray(Charsets.UTF_8)))
        check(temp.renameTo(file)) { "could not replace the throttle file" }
    }

    private companion object {
        const val SEPARATOR = ":"
    }
}
