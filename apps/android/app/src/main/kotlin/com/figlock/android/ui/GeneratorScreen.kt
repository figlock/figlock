package com.figlock.android.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.figlock.android.R
import com.figlock.android.theme.FLSpace
import com.figlock.android.theme.FLText
import com.figlock.android.theme.FLWeight
import com.figlock.android.theme.FigLock
import com.figlock.android.vault.ClipboardCopier
import com.figlock.android.vault.GeneratorMode
import com.figlock.android.vault.GeneratorSeparator
import com.figlock.android.vault.GeneratorSettings
import com.figlock.android.vault.Rating
import kotlinx.coroutines.delay

private const val COPY_KEY = "generator"

/** How long "Copied" shows on the Copy button after a tap. */
private const val COPIED_FEEDBACK_MS = 2_000L

/**
 * The password generator as a full screen over whatever opened it. [onUse] fills the password field; without it the
 * screen only copies. The value comes from the Rust generator and is dropped when the screen closes.
 */
@Composable
fun GeneratorScreen(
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
    BackHandler(onBack = onDismiss)
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.systemBarsPadding()) {
            SmallTopBar(
                title = stringResource(R.string.generator_title),
                onBack = onDismiss,
                backLabel = stringResource(R.string.action_back),
            )
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(FLSpace.s4),
                verticalArrangement = Arrangement.spacedBy(FLSpace.s4),
            ) {
                Preview(
                    settings,
                    value,
                    copier,
                    onRegenerate = { update(settings) },
                    onUse = onUse,
                    onDismiss = onDismiss,
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    GeneratorMode.entries.forEachIndexed { index, mode ->
                        SegmentedButton(
                            selected = settings.mode == mode,
                            onClick = { update(settings.copy(mode = mode)) },
                            shape = SegmentedButtonDefaults.itemShape(index, GeneratorMode.entries.size),
                            colors =
                                SegmentedButtonDefaults.colors(
                                    activeContainerColor = FigLock.colors.primarySubtle,
                                    activeContentColor = FigLock.colors.text,
                                ),
                        ) {
                            Text(
                                stringResource(
                                    if (mode == GeneratorMode.Password) {
                                        R.string.generator_password
                                    } else {
                                        R.string.generator_passphrase
                                    },
                                ),
                            )
                        }
                    }
                }
                when (settings.mode) {
                    GeneratorMode.Password -> PasswordOptions(settings, ::update)
                    GeneratorMode.Passphrase -> PassphraseOptions(settings, ::update)
                }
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
    GroupCard(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(FLSpace.s4),
            verticalArrangement = Arrangement.spacedBy(FLSpace.s3),
        ) {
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
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onRegenerate, enabled = value.isNotEmpty(), modifier = Modifier.weight(1f)) {
                    Text(stringResource(R.string.generator_regenerate))
                }
                // The resting label is Copy; "Copied" only shows for a moment after the tap.
                var justCopied by remember(value) { mutableStateOf(false) }
                LaunchedEffect(justCopied) {
                    if (justCopied) {
                        delay(COPIED_FEEDBACK_MS)
                        justCopied = false
                    }
                }
                OutlinedButton(
                    onClick = {
                        copier.copy(value, COPY_KEY)
                        justCopied = true
                    },
                    enabled = value.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(if (justCopied) R.string.generator_copied else R.string.detail_copy))
                }
            }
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
    LengthStepper(
        label = stringResource(R.string.generator_length_label),
        value = settings.length,
        range = GeneratorSettings.LENGTH_RANGE,
        decreaseLabel = stringResource(R.string.generator_length_less),
        increaseLabel = stringResource(R.string.generator_length_more),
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
    LengthStepper(
        label = stringResource(R.string.generator_words_label),
        value = settings.words,
        range = GeneratorSettings.WORDS_RANGE,
        decreaseLabel = stringResource(R.string.generator_words_less),
        increaseLabel = stringResource(R.string.generator_words_more),
        onChange = { update(settings.copy(words = it)) },
    )
    Text(stringResource(R.string.generator_separator), style = MaterialTheme.typography.titleSmall)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GeneratorSeparator.entries.forEach { separator ->
            FigFilterChip(
                stringResource(separatorLabel(separator)),
                settings.separator == separator,
            ) { update(settings.copy(separator = separator)) }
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

/** A +/- stepper for a count (length, words): the label with the value, then a minus and a plus button. */
@Composable
private fun LengthStepper(
    label: String,
    value: Int,
    range: IntRange,
    decreaseLabel: String,
    increaseLabel: String,
    onChange: (Int) -> Unit,
) {
    val c = FigLock.colors
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).semantics { contentDescription = label },
    ) {
        Text(label, style = flText(FLText.md), modifier = Modifier.weight(1f))
        FilledTonalIconButton(
            onClick = { onChange((value - 1).coerceIn(range)) },
            enabled = value > range.first,
            colors =
                IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = c.primarySubtle,
                    contentColor = c.primary,
                ),
            modifier = Modifier.semantics { contentDescription = decreaseLabel },
        ) {
            Icon(Icons.Filled.Remove, contentDescription = null)
        }
        Text(
            value.toString(),
            style = flText(FLText.lg, FLWeight.semibold),
            textAlign = TextAlign.Center,
            modifier = Modifier.width(48.dp),
        )
        FilledTonalIconButton(
            onClick = { onChange((value + 1).coerceIn(range)) },
            enabled = value < range.last,
            colors =
                IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = c.primarySubtle,
                    contentColor = c.primary,
                ),
            modifier = Modifier.semantics { contentDescription = increaseLabel },
        ) {
            Icon(Icons.Filled.Add, contentDescription = null)
        }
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
        Text(label, style = flText(FLText.md), modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = null,
            colors =
                SwitchDefaults.colors(
                    checkedTrackColor = FigLock.colors.primary,
                    checkedThumbColor = FigLock.colors.textOnPrimary,
                ),
        )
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
