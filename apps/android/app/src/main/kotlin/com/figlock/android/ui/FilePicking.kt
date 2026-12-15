package com.figlock.android.ui

import android.content.ContentResolver
import android.net.Uri
import android.provider.OpenableColumns
import com.figlock.android.vault.DraftFile
import com.figlock.android.vault.ItemDraft
import java.io.ByteArrayOutputStream

/**
 * Read the file the person picked. At most one byte more than the limit is read, so a huge file never fills memory;
 * the draft then refuses it as too large. Null when the file cannot be read.
 */
internal fun readPicked(
    resolver: ContentResolver,
    uri: Uri,
    id: String,
): DraftFile? =
    try {
        val name =
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            } ?: uri.lastPathSegment.orEmpty()
        val limit = ItemDraft.MAX_FILE_BYTES + 1
        val out = ByteArrayOutputStream()
        resolver.openInputStream(uri)?.use { input ->
            val buffer = ByteArray(16 * 1024)
            while (out.size() < limit) {
                val n = input.read(buffer, 0, minOf(buffer.size, limit - out.size()))
                if (n < 0) break
                out.write(buffer, 0, n)
            }
        } ?: return null
        DraftFile(id, name.ifEmpty { "file" }, resolver.getType(uri) ?: "application/octet-stream", out.toByteArray())
    } catch (_: java.io.IOException) {
        null
    } catch (_: SecurityException) {
        null
    }

/** At most [limit] bytes of the picked file, or null when it cannot be read. One more byte than the limit is never read. */
internal fun readPickedBytes(
    resolver: ContentResolver,
    uri: Uri,
    limit: Int,
): ByteArray? =
    try {
        val out = ByteArrayOutputStream()
        resolver.openInputStream(uri)?.use { input ->
            val buffer = ByteArray(16 * 1024)
            while (out.size() < limit) {
                val n = input.read(buffer, 0, minOf(buffer.size, limit - out.size()))
                if (n < 0) break
                out.write(buffer, 0, n)
            }
        } ?: return null
        out.toByteArray()
    } catch (_: java.io.IOException) {
        null
    } catch (_: SecurityException) {
        null
    }

/** Write [bytes] to the document the person chose, replacing what it held. True when everything was written. */
internal fun writePicked(
    resolver: ContentResolver,
    uri: Uri,
    bytes: ByteArray,
): Boolean =
    try {
        resolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } != null
    } catch (_: java.io.IOException) {
        false
    } catch (_: SecurityException) {
        false
    }
