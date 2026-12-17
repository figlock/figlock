package com.figlock.android.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.figlock.android.theme.FLSpace
import com.figlock.android.theme.FLText
import com.figlock.android.theme.FLWeight
import com.figlock.android.theme.FigLock
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val ACTION_WIDTH = 96.dp
private const val FLING_SPEED = 700f

/**
 * A list row that slides left to show one action on the right, the way a swipe row works on the iPhone: the action
 * is the primary color, it needs a tap (no full swipe runs it), and a swipe to the right goes nowhere. The row opens
 * only when it has an action; TalkBack gets the same action in the row's actions menu.
 */
@Composable
fun SwipeActionRow(
    actionLabel: String?,
    onAction: () -> Unit,
    content: @Composable () -> Unit,
) {
    if (actionLabel == null) {
        content()
        return
    }
    val c = FigLock.colors
    val scope = rememberCoroutineScope()
    val width = with(LocalDensity.current) { ACTION_WIDTH.toPx() }
    val offset = remember { Animatable(0f) }

    fun settle(open: Boolean) {
        scope.launch { offset.animateTo(if (open) -width else 0f, tween(durationMillis = 180)) }
    }
    Box {
        Column(
            modifier = Modifier.matchParentSize().align(Alignment.CenterEnd),
            horizontalAlignment = Alignment.End,
        ) {
            Column(
                modifier =
                    Modifier
                        .width(ACTION_WIDTH)
                        .fillMaxHeight()
                        .background(c.primary)
                        .clickable(role = Role.Button) {
                            onAction()
                            settle(false)
                        },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(Icons.Filled.ContentCopy, contentDescription = null, tint = c.textOnPrimary)
                Text(
                    actionLabel,
                    style = flText(FLText.sm, FLWeight.medium, c.textOnPrimary),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = FLSpace.s1),
                )
            }
        }
        Box(
            modifier =
                Modifier
                    .offset { IntOffset(offset.value.roundToInt(), 0) }
                    .background(c.surface)
                    .draggable(
                        orientation = Orientation.Horizontal,
                        state =
                            rememberDraggableState { delta ->
                                scope.launch { offset.snapTo((offset.value + delta).coerceIn(-width, 0f)) }
                            },
                        onDragStopped = { velocity ->
                            settle(velocity < -FLING_SPEED || (velocity <= FLING_SPEED && offset.value < -width / 2))
                        },
                    ).semantics {
                        customActions = listOf(CustomAccessibilityAction(actionLabel) { onAction().let { true } })
                    },
        ) {
            content()
        }
    }
}
