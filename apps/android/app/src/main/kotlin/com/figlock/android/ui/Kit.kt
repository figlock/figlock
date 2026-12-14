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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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

/*
 * The building blocks that make the Android screens look like the iPhone app (apps/ios/App): the same layout, spacing,
 * capsule buttons, filled fields, tiles and grouped cards, all from the shared design tokens. Only the system parts
 * (status bar, keyboard, back gesture, dialogs, menus) stay Android's own.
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

/** The type of text the iPhone screens use: a size, a weight and the color, nothing from Material's own scale. */
@Composable
fun flText(
    size: androidx.compose.ui.unit.TextUnit = FLText.md,
    weight: FontWeight = FLWeight.regular,
    color: Color = FigLock.colors.text,
): TextStyle = TextStyle(fontSize = size, fontWeight = weight, color = color, lineHeight = size * 1.3f)

private enum class ActionKind { Primary, Secondary, Plain, Destructive }

/** A full width capsule, 48 dp tall: the iPhone's `PrimaryActionStyle`. */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) = ActionButton(text, onClick, enabled, ActionKind.Primary, icon)

/** The iPhone's `SecondaryActionStyle`: a capsule filled with the quiet fill. */
@Composable
fun SecondaryButton(
    text: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    icon: ImageVector? = null,
) = ActionButton(text, onClick, enabled, ActionKind.Secondary, icon)

/** The iPhone's `PlainActionStyle`: link coloured text, no fill. */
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
) {
    val c = FigLock.colors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val (fill, content) =
        when (kind) {
            ActionKind.Primary -> c.primary to c.textOnPrimary
            ActionKind.Secondary -> c.quietFill to c.text
            ActionKind.Plain -> Color.Transparent to c.textLink
            ActionKind.Destructive -> c.danger to c.textOnPrimary
        }
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = FLSize.touchTarget)
                .scale(if (pressed && enabled) 0.97f else 1f)
                .alpha(if (enabled) 1f else 0.4f)
                .clip(CircleShape)
                .background(fill)
                .clickable(
                    interactionSource = source,
                    indication = null,
                    enabled = enabled,
                    role = Role.Button,
                    onClick = onClick,
                ).padding(horizontal = FLSpace.s4, vertical = FLSpace.s3),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = content, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(FLSpace.s2))
        }
        Text(
            text,
            style = flText(FLText.md, FLWeight.semibold, content),
            textAlign = TextAlign.Center,
        )
    }
}

/** The round outlined back button the iPhone shows at the top left of a pushed screen. */
@Composable
fun BackButton(
    onClick: () -> Unit,
    label: String = stringResource(R.string.action_back),
) {
    Box(
        modifier =
            Modifier
                .size(FLSize.touchTarget)
                .clip(CircleShape)
                .background(FigLock.colors.surface)
                .border(1.dp, FigLock.colors.border, CircleShape)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null, tint = FigLock.colors.text)
    }
}

/** A round icon button (the circle of the iPhone's toolbar). */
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

/**
 * A text box as the iPhone draws it: a [label] above, the box on the surface with a hairline border, 48 dp tall, the
 * buttons ([trailing]) inside it, and an optional hint under it.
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
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(FLSpace.s1)) {
        Text(label, style = flText(FLText.sm, FLWeight.medium, FigLock.colors.textSecondary))
        FieldBox(
            value,
            onValueChange,
            label,
            placeholder,
            mono,
            singleLine,
            enabled,
            keyboardOptions,
            visualTransformation,
            filled = false,
            trailing = trailing,
        )
        if (hint != null) Text(hint, style = flText(FLText.sm, color = FigLock.colors.textTertiary))
    }
}

/** The filled field of the unlock screen: no label, the placeholder inside, 52 dp tall, the quiet fill. */
@Composable
fun FilledField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    mono: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    Box(modifier = modifier.fillMaxWidth()) {
        FieldBox(
            value,
            onValueChange,
            placeholder,
            placeholder,
            mono,
            singleLine = true,
            enabled = true,
            keyboardOptions = keyboardOptions,
            visualTransformation = visualTransformation,
            filled = true,
            trailing = trailing,
        )
    }
}

@Composable
private fun FieldBox(
    value: String,
    onValueChange: (String) -> Unit,
    description: String,
    placeholder: String?,
    mono: Boolean,
    singleLine: Boolean,
    enabled: Boolean,
    keyboardOptions: KeyboardOptions,
    visualTransformation: VisualTransformation,
    filled: Boolean,
    trailing: (@Composable RowScope.() -> Unit)?,
) {
    val style = fieldTextStyle(mono)
    FieldChrome(filled, trailing) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = singleLine,
            minLines = if (singleLine) 1 else 3,
            textStyle = style,
            cursorBrush = SolidColor(FigLock.colors.primary),
            keyboardOptions = keyboardOptions,
            visualTransformation = visualTransformation,
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = description },
        )
        if (value.isEmpty() && placeholder != null && filled) {
            Text(placeholder, style = style.copy(color = FigLock.colors.textTertiary))
        }
    }
}

@Composable
internal fun fieldTextStyle(mono: Boolean): TextStyle =
    flText(FLText.md, FLWeight.regular, FigLock.colors.text).let {
        if (mono) it.copy(fontFamily = FontFamily.Monospace) else it
    }

/** The box of a field: the surface with a hairline border, or the quiet fill; [trailing] buttons sit inside it. */
@Composable
internal fun FieldChrome(
    filled: Boolean,
    trailing: (@Composable RowScope.() -> Unit)?,
    content: @Composable BoxScope.() -> Unit,
) {
    val c = FigLock.colors
    val shape = RoundedCornerShape(if (filled) FLRadius.md else FLRadius.sm)
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .heightIn(min = if (filled) 52.dp else FLSize.touchTarget)
                .clip(shape)
                .background(if (filled) c.quietFill else c.surface)
                .then(if (filled) Modifier else Modifier.border(BorderStroke(1.dp, c.border), shape))
                .padding(start = FLSpace.s3, end = if (trailing != null) FLSpace.s1 else FLSpace.s3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.weight(1f).padding(vertical = FLSpace.s3), content = content)
        if (trailing != null) trailing()
    }
}

/** The quiet fill of secondary buttons and filled fields (the system's tertiary fill). */
val FLColorSet.quietFill: Color
    get() = if (bg.luminance() < 0.5f) Color(0x3D767680) else Color(0x1F767680)

/** A message in a tinted box: the iPhone's `Notice`. */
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

/** A grouped card: rows on the surface with large rounded corners, the iPhone's inset grouped section. */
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
                .background(FigLock.colors.surface),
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

/** A section title above a card, as on the iPhone's Settings. */
@Composable
fun SectionTitle(text: String) {
    Text(
        text,
        style = flText(FLText.xl, FLWeight.semibold),
        modifier =
            Modifier
                .padding(start = FLSpace.s4, top = FLSpace.s6, bottom = FLSpace.s3)
                .semantics { heading() },
    )
}

/** The large chips under the search field: the selected one is filled with the primary color. */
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
        chips.forEachIndexed { index, (title, chosen) ->
            Box(
                modifier =
                    Modifier
                        .heightIn(min = FLSize.touchTarget)
                        .clip(RoundedCornerShape(FLRadius.lg))
                        .background(if (chosen) FigLock.colors.primary else FigLock.colors.surface)
                        .clickable(role = Role.Tab) { onSelect(index) }
                        .padding(horizontal = FLSpace.s4),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    title,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                    style =
                        flText(
                            FLText.md,
                            FLWeight.semibold,
                            if (chosen) FigLock.colors.textOnPrimary else FigLock.colors.text,
                        ),
                )
            }
        }
    }
}

/** The page padding of the iPhone's forms (16 dp), as the `Screen` view applies it. */
val PagePadding = PaddingValues(FLSpace.s4)
