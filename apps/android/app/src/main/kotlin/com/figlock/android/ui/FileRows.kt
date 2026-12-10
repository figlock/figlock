package com.figlock.android.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.figlock.android.R
import com.figlock.android.vault.SecretReveal
import com.figlock.android.vault.VaultItem
import java.util.Base64

/**
 * The files of a document on the detail screen. A file is never shown: Save to device asks the person where to put
 * it, decrypts it once, and writes it there. The copy that lands on the device is outside FigLock, which the note
 * after saving says.
 */
@Composable
fun FileRows(
    item: VaultItem,
    reveal: SecretReveal,
) {
    val files = item.files
    if (files.isEmpty()) return
    val resolver = LocalContext.current.contentResolver
    var pending by remember { mutableStateOf<VaultItem.AttachedFile?>(null) }
    var result by remember { mutableStateOf<Int?>(null) }
    val saver =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
            val file = pending
            pending = null
            if (uri == null || file == null) return@rememberLauncherForActivityResult
            val bytes =
                reveal.valueForCopy(file.dataField)?.let {
                    try {
                        Base64.getDecoder().decode(it)
                    } catch (_: IllegalArgumentException) {
                        null
                    }
                }
            result =
                try {
                    val stream = if (bytes == null) null else resolver.openOutputStream(uri, "wt")
                    if (bytes == null || stream == null) {
                        R.string.detail_file_save_failed
                    } else {
                        stream.use { it.write(bytes) }
                        R.string.detail_file_saved
                    }
                } catch (_: java.io.IOException) {
                    R.string.detail_file_save_failed
                } catch (_: SecurityException) {
                    R.string.detail_file_save_failed
                }
        }
    Text(
        stringResource(R.string.detail_files),
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier.padding(start = 24.dp, top = 16.dp),
    )
    files.forEach { file ->
        val action = stringResource(R.string.detail_save_file) + ": " + file.name
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp),
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(file.name, style = MaterialTheme.typography.bodyLarge)
                if (file.mime.isNotEmpty()) {
                    Text(
                        file.mime,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            TextButton(
                onClick = {
                    result = null
                    pending = file
                    saver.launch(file.name.ifEmpty { "file" })
                },
                modifier = Modifier.semantics { contentDescription = action },
            ) { Text(stringResource(R.string.detail_save_file)) }
        }
    }
    result?.let {
        Text(
            stringResource(it),
            style = MaterialTheme.typography.bodyMedium,
            color =
                if (it == R.string.detail_file_saved) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.error
                },
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
        )
    }
}
