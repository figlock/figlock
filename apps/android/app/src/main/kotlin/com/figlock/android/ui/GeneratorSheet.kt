package com.figlock.android.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.figlock.android.R
import com.figlock.android.theme.FigLock
import com.figlock.android.vault.ClipboardCopier
import com.figlock.android.vault.GeneratorMode
import com.figlock.android.vault.GeneratorSeparator
import com.figlock.android.vault.GeneratorSettings
import com.figlock.android.vault.Rating

private const val COPY_KEY = "generator"

/**
 * The password generator as a bottom sheet. [onUse] fills the password field; without it the sheet only copies. The
 * value comes from the Rust generator and is dropped when the sheet closes.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GeneratorSheet(
    copier: ClipboardCopier,
    onDismiss: () -> Unit,
    onUse: ((String) -> Unit)? = null,
) {
    var settings by remember { mutableStateOf(GeneratorSettings()) }
    var value by remember { mutableStateOf(settings.generate().orEmpty()) }

    fun update(next: GeneratorSettings) {
        settings = next
        value = next.generate().orEmpty()
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier =
                Modifier
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.generator_title), style = MaterialTheme.typography.headlineSmall)
            Preview(settings, value, copier, onRegenerate = { update(settings) }, onUse = onUse, onDismiss = onDismiss)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = settings.mode == GeneratorMode.Password,
                    onClick = { update(settings.copy(mode = GeneratorMode.Password)) },
                    label = { Text(stringResource(R.string.generator_password)) },
                )
                FilterChip(
                    selected = settings.mode == GeneratorMode.Passphrase,
                    onClick = { update(settings.copy(mode = GeneratorMode.Passphrase)) },
                    label = { Text(stringResource(R.string.generator_passphrase)) },
                )
            }
            when (settings.mode) {
                GeneratorMode.Password -> PasswordOptions(settings, ::update)
                GeneratorMode.Passphrase -> PassphraseOptions(settings, ::update)
            }
        }
    }
}

@Composable
private fun Preview(
    settings: GeneratorSettings,
    value: String,
    copier: ClipboardCopier,
    onRegenerate: () -> Unit,
    onUse: ((String) -> Unit)?,
    onDismiss: () -> Unit,
) {
    val kind =
        stringResource(
            if (settings.mode == GeneratorMode.Password) R.string.generator_password else R.string.generator_passphrase,
        ).lowercase()
    if (value.isEmpty()) {
        Text(
            stringResource(R.string.generator_choose_class),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        val description = stringResource(R.string.generator_value_description, kind)
        Text(
            value,
            style = MaterialTheme.typography.titleMedium,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.semantics { contentDescription = description },
        )
        GeneratorSettings.rating(value)?.let { StrengthLabel(it) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = onRegenerate, enabled = value.isNotEmpty()) {
            Text(stringResource(R.string.generator_regenerate))
        }
        OutlinedButton(onClick = { copier.copy(value, COPY_KEY) }, enabled = value.isNotEmpty()) {
            Text(stringResource(if (copier.copiedKey == COPY_KEY) R.string.generator_copied else R.string.detail_copy))
        }
    }
    if (onUse != null) {
        PrimaryButton(
            stringResource(R.string.generator_use, kind),
            onClick = {
                onUse(value)
                onDismiss()
            },
            enabled = value.isNotEmpty(),
        )
    }
}

@Composable
private fun PasswordOptions(
    settings: GeneratorSettings,
    update: (GeneratorSettings) -> Unit,
) {
    LengthSlider(
        label = stringResource(R.string.generator_length, settings.length),
        value = settings.length,
        range = GeneratorSettings.LENGTH_RANGE,
        onChange = { update(settings.copy(length = it)) },
    )
    OptionSwitch(stringResource(R.string.generator_lower), settings.lower) { update(settings.copy(lower = it)) }
    OptionSwitch(stringResource(R.string.generator_upper), settings.upper) { update(settings.copy(upper = it)) }
    OptionSwitch(stringResource(R.string.generator_digits), settings.digits) { update(settings.copy(digits = it)) }
    OptionSwitch(stringResource(R.string.generator_symbols), settings.symbols) { update(settings.copy(symbols = it)) }
    OptionSwitch(stringResource(R.string.generator_lookalikes), settings.avoidLookalikes) {
        update(settings.copy(avoidLookalikes = it))
    }
}

@Composable
private fun PassphraseOptions(
    settings: GeneratorSettings,
    update: (GeneratorSettings) -> Unit,
) {
    LengthSlider(
        label = stringResource(R.string.generator_words, settings.words),
        value = settings.words,
        range = GeneratorSettings.WORDS_RANGE,
        onChange = { update(settings.copy(words = it)) },
    )
    Text(stringResource(R.string.generator_separator), style = MaterialTheme.typography.titleSmall)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GeneratorSeparator.entries.forEach { separator ->
            FilterChip(
                selected = settings.separator == separator,
                onClick = { update(settings.copy(separator = separator)) },
                label = { Text(stringResource(separatorLabel(separator))) },
            )
        }
    }
    OptionSwitch(stringResource(R.string.generator_capitalize), settings.capitalize) {
        update(settings.copy(capitalize = it))
    }
    OptionSwitch(stringResource(R.string.generator_add_number), settings.addNumber) {
        update(settings.copy(addNumber = it))
    }
}

private fun separatorLabel(separator: GeneratorSeparator): Int =
    when (separator) {
        GeneratorSeparator.Hyphen -> R.string.generator_sep_hyphen
        GeneratorSeparator.Dot -> R.string.generator_sep_dot
        GeneratorSeparator.Space -> R.string.generator_sep_space
        GeneratorSeparator.None -> R.string.generator_sep_none
    }

@Composable
private fun LengthSlider(
    label: String,
    value: Int,
    range: IntRange,
    onChange: (Int) -> Unit,
) {
    Column {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.toInt().coerceIn(range)) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            steps = range.last - range.first - 1,
            modifier = Modifier.semantics { contentDescription = label },
        )
    }
}

@Composable
private fun OptionSwitch(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .selectable(selected = checked, role = Role.Switch, onClick = { onChange(!checked) }),
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** "Weak", "Fair" or "Strong"; the word carries the meaning, the color only backs it. */
@Composable
fun StrengthLabel(rating: Rating) {
    val (text, color) =
        when (rating) {
            Rating.Weak -> R.string.strength_weak to FigLock.colors.danger
            Rating.Fair -> R.string.strength_fair to FigLock.colors.warning
            Rating.Strong -> R.string.strength_strong to FigLock.colors.success
        }
    Text(stringResource(text), style = MaterialTheme.typography.labelLarge, color = color)
}
