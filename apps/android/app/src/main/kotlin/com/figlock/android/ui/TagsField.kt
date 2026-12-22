package com.figlock.android.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.figlock.android.R
import com.figlock.android.theme.FLRadius
import com.figlock.android.theme.FLSpace
import com.figlock.android.theme.FLText
import com.figlock.android.theme.FLWeight
import com.figlock.android.theme.FigLock
import com.figlock.android.vault.ItemDraft

/**
 * The tags field of the item editor, as on the iPhone: each finished tag is a chip with a remove button, and the
 * text after the last comma, space or `#` is the one still being typed ([ItemDraft.finishedTags] and
 * [ItemDraft.pendingTag]). A separator, Done or leaving the field turns what was typed into a chip.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TagsField(
    draft: ItemDraft,
    onDraft: ((ItemDraft) -> ItemDraft) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = FigLock.colors
    val label = stringResource(R.string.form_tags)
    var focused by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(FLSpace.s1)) {
        Text(label, style = flText(FLText.sm, FLWeight.medium, c.textSecondary))
        FlowRow(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .border(
                        BorderStroke(if (focused) 2.dp else 1.dp, if (focused) c.primary else c.borderStrong),
                        RoundedCornerShape(FLRadius.xs),
                    ).clickable(interaction, indication = null) {}
                    .padding(horizontal = FLSpace.s3, vertical = FLSpace.s2),
            horizontalArrangement = Arrangement.spacedBy(FLSpace.s2),
            verticalArrangement = Arrangement.spacedBy(FLSpace.s2),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            draft.finishedTags.forEach { tag ->
                TagChip(tag, valid = ItemDraft.isValidTag(tag), onRemove = { onDraft { it.removeTag(tag) } })
            }
            BasicTextField(
                value = draft.pendingTag,
                onValueChange = { typed -> onDraft { it.typingTag(typed) } },
                modifier =
                    Modifier
                        .weight(1f, fill = true)
                        .widthIn(min = 100.dp)
                        .heightIn(min = 32.dp)
                        .onFocusChanged { state ->
                            if (focused && !state.isFocused) onDraft { it.finishPendingTag() }
                            focused = state.isFocused
                        }.semantics { contentDescription = label },
                singleLine = true,
                textStyle = fieldTextStyle(false),
                cursorBrush = SolidColor(c.primary),
                keyboardOptions =
                    KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Done,
                    ),
                keyboardActions = KeyboardActions(onDone = { onDraft { it.finishPendingTag() } }),
                decorationBox = { inner ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (draft.tags.isEmpty()) {
                            Text(
                                stringResource(R.string.form_tags_placeholder),
                                style = fieldTextStyle(false).copy(color = c.textTertiary),
                            )
                        } else if (draft.pendingTag.isEmpty()) {
                            Text(
                                stringResource(R.string.form_tags_add),
                                style = fieldTextStyle(false).copy(color = c.textTertiary),
                            )
                        }
                        inner()
                    }
                },
            )
        }
        Text(
            stringResource(R.string.form_tags_help),
            style = flText(FLText.sm, color = c.textSecondary),
            modifier = Modifier.padding(horizontal = FLSpace.s3),
        )
    }
}

/** A finished tag in the editor: its text and a remove button; a tag that cannot be saved is outlined in red. */
@Composable
private fun TagChip(
    tag: String,
    valid: Boolean,
    onRemove: () -> Unit,
) {
    val c = FigLock.colors
    val remove = stringResource(R.string.form_tag_remove, tag)
    Row(
        modifier =
            Modifier
                .heightIn(min = 32.dp)
                .background(c.surfaceSunken, RoundedCornerShape(FLRadius.xs))
                .then(if (valid) Modifier else Modifier.border(1.dp, c.danger, RoundedCornerShape(FLRadius.xs)))
                .padding(start = FLSpace.s3),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(tag, style = flText(FLText.sm, FLWeight.medium, if (valid) c.text else c.danger))
        Box(
            Modifier
                .size(32.dp)
                .clickable(role = Role.Button, onClick = onRemove)
                .semantics { contentDescription = remove },
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Filled.Close, contentDescription = null, tint = c.textSecondary, modifier = Modifier.size(14.dp))
        }
    }
}

/** The tags of an item as read-only chips that wrap onto new lines. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TagChips(
    tags: List<String>,
    modifier: Modifier = Modifier,
) {
    val c = FigLock.colors
    FlowRow(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(FLSpace.s2),
        verticalArrangement = Arrangement.spacedBy(FLSpace.s2),
    ) {
        tags.forEach { tag ->
            Box(
                modifier =
                    Modifier
                        .defaultMinSize(minHeight = 32.dp)
                        .background(c.surfaceSunken, RoundedCornerShape(FLRadius.xs))
                        .padding(horizontal = FLSpace.s3, vertical = FLSpace.s1)
                        .semantics { contentDescription = tag },
                contentAlignment = Alignment.Center,
            ) {
                Text(tag, style = flText(FLText.sm, FLWeight.medium, c.text))
            }
        }
    }
}
