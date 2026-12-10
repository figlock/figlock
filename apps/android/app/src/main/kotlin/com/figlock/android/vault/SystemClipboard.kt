package com.figlock.android.vault

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.PersistableBundle

/** The device clipboard. A copy carries `EXTRA_IS_SENSITIVE`, so the system keeps it out of the paste preview. */
class SystemClipboard(
    context: Context,
) : ClipboardPort {
    private val manager = context.getSystemService(ClipboardManager::class.java)
    private var ourTimestamp = 0L

    override fun set(
        text: String,
        tag: String,
    ) {
        val clip = ClipData.newPlainText(tag, text)
        clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
        ourTimestamp = clip.description.timestamp
        manager.setPrimaryClip(clip)
    }

    override fun clear() {
        manager.clearPrimaryClip()
    }

    override fun owner(tag: String): ClipOwner {
        val description = runCatching { manager.primaryClipDescription }.getOrNull() ?: return ClipOwner.Unknown
        val ours = description.label?.toString() == tag && description.timestamp == ourTimestamp
        return if (ours) ClipOwner.Ours else ClipOwner.SomeoneElse
    }
}
