package com.figlock.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.figlock.android.R
import com.figlock.android.theme.FLColorSet
import com.figlock.android.theme.FLRadius
import com.figlock.android.theme.FLSize
import com.figlock.android.theme.FLSpace
import com.figlock.android.theme.FLText
import com.figlock.android.theme.FLWeight
import com.figlock.android.theme.FigLock
import uniffi.figlock_ffi.formatInviteInput
import uniffi.figlock_ffi.formatKeyInput

/*
 * The building blocks of the Android screens, built to the Material 3 reference design in
 * design/prototypes/android (FIG-360): the iPhone app's theme, copy and logo on native Material 3 controls (pill
 * buttons, outlined fields with floating labels, filter chips, list cards, top app bars, navigation bar, FAB), all
 * from the shared design tokens. Dynamic color stays off.
 */

/** The FigLock app icon from `design/logo`, clipped to the icon's own corner radius. Never redraw it. */
@Composable
fun FigLockLogo(size: Dp = 72.dp) {
    Image(
        painter = painterResource(R.drawable.figlock_logo),
        contentDescription = null,
        modifier = Modifier.size(size).clip(RoundedCornerShape(size * 228f / 1024f)),
    )
}

/** The type of text the screens use: a size, a weight and the color from the FigLock tokens. */
@Composable
fun flText(
    size: androidx.compose.ui.unit.TextUnit = FLText.md,
    weight: FontWeight = FLWeight.regular,
    color: Color = FigLock.colors.text,
): TextStyle = TextStyle(fontSize = size, fontWeight = weight, color = color, lineHeight = size * 1.3f)

private enum class ActionKind { Primary, Secondary, Plain, Destructive }

/** A filled Material 3 button, a full width pill 52 dp tall. */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    fillWidth: Boolean = true,
    loading: String? = null,
    spinner: Boolean = true,
) = ActionButton(text, onClick, enabled, ActionKind.Primary, icon, fillWidth, loading, spinner)

/** A tonal Material 3 button: a pill filled with the quiet fill. */
@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    loading: String? = null,
) = ActionButton(text, onClick, enabled, ActionKind.Secondary, icon, loading = loading)

/** A Material 3 text button: link coloured text, no fill. */
@Composable
fun PlainButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
) = ActionButton(text, onClick, enabled, ActionKind.Plain, null)

@Composable
fun DangerButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
) = ActionButton(text, onClick, enabled, ActionKind.Destructive, null)

@Composable
private fun ActionButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean,
    kind: ActionKind,
    icon: ImageVector?,
    fillWidth: Boolean = true,
    loading: String? = null,
    spinner: Boolean = true,
) {
    val c = FigLock.colors
    val (fill, content) =
        when (kind) {
            ActionKind.Primary -> c.primary to c.textOnPrimary
            ActionKind.Secondary -> c.quietFill to c.text
            ActionKind.Plain -> Color.Transparent to c.textLink
            ActionKind.Destructive -> c.danger to c.textOnPrimary
        }
    val colors =
        ButtonDefaults.buttonColors(
            containerColor = fill,
            contentColor = content,
            disabledContainerColor = if (kind == ActionKind.Plain) Color.Transparent else fill.copy(alpha = 0.4f),
            disabledContentColor = content.copy(alpha = 0.6f),
        )
    // Material 3 buttons: a 52 dp tall pill, filled, tonal (secondary) or text only, with the system ripple.
    Button(
        onClick = onClick,
        enabled = enabled && loading == null,
        shape = CircleShape,
        colors = colors,
        elevation = null,
        contentPadding = PaddingValues(horizontal = FLSpace.s6, vertical = FLSpace.s3),
        modifier = (if (fillWidth) Modifier.fillMaxWidth() else Modifier).heightIn(min = BUTTON_HEIGHT),
    ) {
        if (loading != null) {
            if (spinner) CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = content)
            if (spinner) Spacer(Modifier.width(FLSpace.s2))
        } else if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(FLSpace.s2))
        }
        Text(
            loading ?: text,
            style = flText(FLText.md, FLWeight.medium, Color.Unspecified),
            textAlign = TextAlign.Center,
        )
    }
}

private val BUTTON_HEIGHT = 52.dp

/** The back arrow at the start of a Material top app bar: a plain 48 dp icon button, no circle. */
@Composable
fun BackButton(
    onClick: () -> Unit,
    label: String = stringResource(R.string.action_back),
) {
    IconButton(onClick = onClick, modifier = Modifier.semantics { contentDescription = label }) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = FigLock.colors.text)
    }
}

/** A 48 dp Material icon button, no circle. */
@Composable
fun RoundIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    tint: Color = FigLock.colors.primary,
) {
    Box(
        modifier =
            Modifier
                .size(FLSize.touchTarget)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint)
    }
}

/** Colors of an outlined Material 3 text field in the FigLock palette. */
@Composable
internal fun fieldColors() =
    FigLock.colors.let { c ->
        OutlinedTextFieldDefaults.colors(
            focusedTextColor = c.text,
            unfocusedTextColor = c.text,
            disabledTextColor = c.textTertiary,
            errorTextColor = c.text,
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            errorContainerColor = Color.Transparent,
            cursorColor = c.primary,
            errorCursorColor = c.danger,
            focusedBorderColor = c.primary,
            unfocusedBorderColor = c.borderStrong,
            errorBorderColor = c.danger,
            focusedLabelColor = c.primary,
            unfocusedLabelColor = c.textSecondary,
            errorLabelColor = c.danger,
            focusedSupportingTextColor = c.textSecondary,
            unfocusedSupportingTextColor = c.textSecondary,
            errorSupportingTextColor = c.danger,
            focusedTrailingIconColor = c.textSecondary,
            unfocusedTrailingIconColor = c.textSecondary,
        )
    }

/**
 * A Material 3 outlined text field: the [label] floats onto the border, [hint] is the supporting text, and the
 * buttons ([trailing]) sit inside the field at its end.
 */
@Composable
fun LabeledField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    hint: String? = null,
    placeholder: String? = null,
    mono: Boolean = false,
    singleLine: Boolean = true,
    enabled: Boolean = true,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    formatKey: Boolean = false,
    formatCode: Boolean = false,
    formatTail: Boolean = false,
    onFilled: (() -> Unit)? = null,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    if (formatKey || formatCode || formatTail) {
        KeyTextField(
            when {
                formatTail -> ::formatTailField
                formatCode -> ::formatCodeField
                else -> ::formatKeyField
            },
            label,
            value,
            onValueChange,
            modifier,
            hint,
            placeholder,
            singleLine,
            enabled,
            keyboardOptions,
            trailing,
            if (formatTail) onFilled else null,
        )
        return
    }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier.fillMaxWidth().semantics { contentDescription = label },
        enabled = enabled,
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 3,
        textStyle = fieldTextStyle(mono),
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } },
        supportingText = hint?.let { { Text(it, style = flText(FLText.sm, color = FigLock.colors.textSecondary)) } },
        trailingIcon = trailing?.let { content -> { Row(content = content) } },
        keyboardOptions = keyboardOptions,
        visualTransformation = visualTransformation,
        shape = RoundedCornerShape(FLRadius.xs),
        colors = fieldColors(),
    )
}

/** The unlock screen's field: the same outlined field, the placeholder text becomes its floating label. */
@Composable
fun FilledField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    mono: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    formatKey: Boolean = false,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) = LabeledField(
    label = placeholder,
    value = value,
    onValueChange = onValueChange,
    modifier = modifier,
    mono = mono,
    keyboardOptions = keyboardOptions,
    visualTransformation = visualTransformation,
    formatKey = formatKey,
    trailing = trailing,
)

/**
 * The field for a Secret Key or Recovery Key: the dashes go in after every four characters as the key is typed
 * or pasted, and the caret stays beside the character it was beside. The Rust core owns the rules
 * (`formatKeyInput`), so Android formats like the iPhone, the iPad and the desktop app (FIG-323).
 */
@Composable
private fun KeyTextField(
    format: (TextFieldValue) -> TextFieldValue,
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier,
    hint: String?,
    placeholder: String?,
    singleLine: Boolean,
    enabled: Boolean,
    keyboardOptions: KeyboardOptions,
    trailing: (@Composable RowScope.() -> Unit)?,
    onFilled: (() -> Unit)? = null,
) {
    var field by remember { mutableStateOf(TextFieldValue(value, TextRange(value.length))) }
    // An outside change (the form is cleared, a key is filled in) replaces what is shown.
    if (field.text != value) field = TextFieldValue(value, TextRange(value.length))
    OutlinedTextField(
        value = field,
        onValueChange = { typed ->
            val formatted = format(typed)
            val wasFilled = tailIsFilled(field.text)
            field = formatted
            if (formatted.text != value) onValueChange(formatted.text)
            // Typing or pasting the last character moves on by itself, once; editing a full field does not.
            if (onFilled != null && !wasFilled && tailIsFilled(formatted.text)) onFilled()
        },
        modifier = modifier.fillMaxWidth().semantics { contentDescription = label },
        enabled = enabled,
        singleLine = singleLine,
        minLines = if (singleLine) 1 else 3,
        textStyle = fieldTextStyle(true),
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } },
        supportingText = hint?.let { { Text(it, style = flText(FLText.sm, color = FigLock.colors.textSecondary)) } },
        trailingIcon = trailing?.let { content -> { Row(content = content) } },
        keyboardOptions =
            if (onFilled != null) keyboardOptions.copy(imeAction = ImeAction.Done) else keyboardOptions,
        keyboardActions =
            if (onFilled != null) {
                KeyboardActions(onDone = { if (tailIsFilled(field.text)) onFilled() })
            } else {
                KeyboardActions.Default
            },
        shape = RoundedCornerShape(FLRadius.xs),
        colors = fieldColors(),
    )
}

/** The last two groups of a key: eight characters, shown as `XXXX-XXXX`. */
internal const val TAIL_LENGTH = 8

private fun tailIsFilled(text: String): Boolean = text.count { it.isLetterOrDigit() } >= TAIL_LENGTH

/** [typed] as the last two groups of a key: upper case, a dash after four characters, no more than eight characters. */
internal fun formatTailField(typed: TextFieldValue): TextFieldValue {
    val text = typed.text
    val caret = typed.selection.end.coerceIn(0, text.length)
    val kept = StringBuilder()
    var keptCaret = 0
    text.forEachIndexed { index, c ->
        if (c.isLetterOrDigit() && kept.length < TAIL_LENGTH) {
            kept.append(c.uppercaseChar())
            if (index < caret) keptCaret = kept.length
        }
    }
    val shown = if (kept.length > 4) kept.substring(0, 4) + "-" + kept.substring(4) else kept.toString()
    val at = if (keptCaret > 4) keptCaret + 1 else keptCaret
    return TextFieldValue(shown, TextRange(at.coerceAtMost(shown.length)))
}

/** [typed] as the Rust core wants it shown: dashes added, upper case, the caret kept beside its character. */
internal fun formatKeyField(typed: TextFieldValue): TextFieldValue {
    val text = typed.text
    val caret = typed.selection.end.coerceIn(0, text.length)
    val out = formatKeyInput(text, text.codePointCount(0, caret).toUInt())
    val shown = out.text
    val at = shown.offsetByCodePoints(0, out.caret.toInt().coerceAtMost(shown.codePointCount(0, shown.length)))
    return TextFieldValue(shown, TextRange(at))
}

/** [typed] as a pairing code: dashes between groups of four, upper case, the caret kept beside its character. */
internal fun formatCodeField(typed: TextFieldValue): TextFieldValue {
    val text = typed.text
    val caret = typed.selection.end.coerceIn(0, text.length)
    val out = formatInviteInput(text, text.codePointCount(0, caret).toUInt())
    val shown = out.text
    val at = shown.offsetByCodePoints(0, out.caret.toInt().coerceAtMost(shown.codePointCount(0, shown.length)))
    return TextFieldValue(shown, TextRange(at))
}

@Composable
internal fun fieldTextStyle(mono: Boolean): TextStyle =
    flText(FLText.md, FLWeight.regular, FigLock.colors.text).let {
        if (mono) it.copy(fontFamily = FontFamily.Monospace) else it
    }

/** The quiet fill of secondary buttons and filled fields (the system's tertiary fill). */
val FLColorSet.quietFill: Color
    get() = if (bg.luminance() < 0.5f) Color(0x3D767680) else Color(0x1F767680)

/** A message in a tinted banner. */
@Composable
fun Notice(
    text: String,
    isError: Boolean,
    modifier: Modifier = Modifier,
) {
    val c = FigLock.colors
    Row(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(FLRadius.sm))
                .background(if (isError) c.dangerSubtle else c.primarySubtle)
                .padding(FLSpace.s3)
                .semantics { contentDescription = text },
        horizontalArrangement = Arrangement.spacedBy(FLSpace.s3),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(
            if (isError) Icons.Filled.Warning else Icons.Filled.Info,
            contentDescription = null,
            tint = if (isError) c.danger else c.primary,
            modifier = Modifier.size(20.dp),
        )
        Text(text, style = flText(FLText.base, color = c.text), modifier = Modifier.weight(1f))
    }
}

/** The square icon tile of a row: [size] dp, a soft primary fill and a primary glyph. */
@Composable
fun IconTile(
    icon: ImageVector,
    size: Dp = 40.dp,
    corner: Dp = FLRadius.sm,
    glyph: Dp = size * 0.5f,
) {
    Box(
        modifier = Modifier.size(size).clip(RoundedCornerShape(corner)).background(FigLock.colors.primarySubtle),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = FigLock.colors.primary, modifier = Modifier.size(glyph))
    }
}

/** A list card: rows on the surface with large rounded corners and a hairline border. */
@Composable
fun GroupCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier =
            modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(FLRadius.lg))
                .background(FigLock.colors.surface)
                .border(1.dp, FigLock.colors.border, RoundedCornerShape(FLRadius.lg)),
        content = content,
    )
}

/** The line between two rows of a card, starting where the text starts. */
@Composable
fun RowDivider(startIndent: Dp = 0.dp) {
    Box(
        modifier =
            Modifier
                .fillMaxWidth()
                .padding(start = startIndent)
                .height(1.dp)
                .background(FigLock.colors.border),
    )
}

/** A list subheader above a card (Material 3 list subheader): medium weight, quiet color. */
@Composable
fun SectionTitle(text: String) {
    Text(
        text,
        style = flText(FLText.base, FLWeight.semibold, FigLock.colors.textSecondary),
        modifier =
            Modifier
                .padding(start = FLSpace.s4, top = FLSpace.s5, bottom = FLSpace.s2)
                .semantics { heading() },
    )
}

/** One Material 3 filter chip in the FigLock palette: the chosen one is tonal with a check. */
@Composable
fun FigFilterChip(
    title: String,
    chosen: Boolean,
    onClick: () -> Unit,
) {
    val c = FigLock.colors
    FilterChip(
        selected = chosen,
        onClick = onClick,
        label = { Text(title, maxLines = 1, style = flText(FLText.base, FLWeight.medium, c.text)) },
        leadingIcon =
            if (chosen) {
                { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp)) }
            } else {
                null
            },
        shape = RoundedCornerShape(FLRadius.sm),
        colors =
            FilterChipDefaults.filterChipColors(
                containerColor = Color.Transparent,
                selectedContainerColor = c.primarySubtle,
                selectedLabelColor = c.text,
                selectedLeadingIconColor = c.primary,
            ),
        border =
            FilterChipDefaults.filterChipBorder(
                enabled = true,
                selected = chosen,
                borderColor = c.borderStrong,
                selectedBorderColor = Color.Transparent,
            ),
    )
}

/** The filter chips under the search bar, one row that scrolls sideways. */
@Composable
fun FilterRail(
    chips: List<Pair<String, Boolean>>,
    onSelect: (Int) -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = FLSpace.s4, vertical = FLSpace.s1),
        horizontalArrangement = Arrangement.spacedBy(FLSpace.s2),
    ) {
        chips.forEachIndexed { index, (title, chosen) -> FigFilterChip(title, chosen) { onSelect(index) } }
    }
}

/** The page padding of forms (16 dp). */
val PagePadding = PaddingValues(FLSpace.s4)
