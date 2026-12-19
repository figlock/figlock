package com.figlock.android.ui

import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.figlock.android.BuildConfig
import com.figlock.android.R
import com.figlock.android.theme.FLRadius
import com.figlock.android.theme.FLSpace
import com.figlock.android.theme.FLText
import com.figlock.android.theme.FLWeight
import com.figlock.android.theme.FigLock

/**
 * Blocks screenshots, screen recording and the Overview card while a screen that shows secrets is up. A capture build
 * (`-Pfiglock.capture=true`, FIG-410, marketing recordings with a demo vault, never a release) leaves the window open.
 */
@Composable
fun SecureWindow(enabled: Boolean = true) {
    val window = LocalActivity.current?.window
    val protect = enabled && !BuildConfig.CAPTURE_BUILD
    DisposableEffect(window, protect) {
        if (protect) window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { if (protect) window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
    }
}

/**
 * One page: a back arrow (a top app bar's navigation icon) at the top left when there is somewhere to go
 * back to, then the step, the title, the subtitle and the content, left aligned on a 16 dp page, scrolling above the
 * keyboard.
 */
@Composable
fun PageScaffold(
    title: String,
    subtitle: String? = null,
    step: String? = null,
    onBack: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(modifier = Modifier.fillMaxSize().systemBarsPadding().imePadding()) {
            if (onBack != null) {
                Box(modifier = Modifier.padding(start = FLSpace.s1, top = FLSpace.s1)) { BackButton(onBack) }
            }
            Column(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(FLSpace.s4),
                verticalArrangement = Arrangement.spacedBy(FLSpace.s4),
            ) {
                if (step != null) Text(step, style = flText(FLText.sm, FLWeight.medium, FigLock.colors.textTertiary))
                Text(
                    title,
                    style = flText(FLText.xl2, FLWeight.bold),
                    modifier = Modifier.semantics { heading() },
                )
                if (subtitle != null) Text(subtitle, style = flText(FLText.md, color = FigLock.colors.textSecondary))
                content()
            }
        }
    }
}

/**
 * The first screen and the resting unlock screen: the logo, the title and one line in the middle, the actions at the
 * foot.
 */
@Composable
fun CenteredScaffold(
    title: String,
    subtitle: String,
    middle: @Composable ColumnScope.() -> Unit = {},
    actions: @Composable ColumnScope.() -> Unit,
) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier =
                Modifier
                    .fillMaxSize()
                    .systemBarsPadding()
                    .imePadding()
                    .padding(horizontal = FLSpace.s4)
                    .padding(bottom = FLSpace.s4),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(1f))
            FigLockLogo(88.dp)
            Spacer(Modifier.height(FLSpace.s4))
            Text(
                title,
                style = flText(FLText.xl3, FLWeight.bold),
                textAlign = TextAlign.Center,
                modifier = Modifier.semantics { heading() },
            )
            Spacer(Modifier.height(FLSpace.s4))
            Text(
                subtitle,
                style = flText(FLText.md, color = FigLock.colors.textSecondary),
                textAlign = TextAlign.Center,
            )
            middle()
            Spacer(Modifier.weight(1f))
            Column(verticalArrangement = Arrangement.spacedBy(FLSpace.s3), content = actions)
        }
    }
}

/** A Material 3 small top app bar: the back arrow, the title in the app bar's type, [actions] at the end. */
@Composable
fun SmallTopBar(
    title: String,
    onBack: () -> Unit,
    backLabel: String,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = FLSpace.s1),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BackButton(onBack, backLabel)
        Text(
            title,
            style = flText(FLText.xl, FLWeight.medium),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(horizontal = FLSpace.s2).semantics { heading() },
        )
        actions()
    }
}

/** A password field with its own eye button. Secure fields refuse copy and cut, so the text stays put. */
@Composable
fun PasswordField(
    label: String,
    state: TextFieldState,
    modifier: Modifier = Modifier,
    revealable: Boolean = true,
    supporting: String? = null,
    extraAction: (@Composable () -> Unit)? = null,
    @Suppress("UNUSED_PARAMETER") filled: Boolean = false,
) {
    var shown by remember { mutableStateOf(false) }
    val c = FigLock.colors
    OutlinedSecureTextField(
        state = state,
        modifier = modifier.fillMaxWidth().semantics { contentDescription = label },
        textStyle = fieldTextStyle(false),
        label = { Text(label) },
        supportingText = supporting?.let { { Text(it, style = flText(FLText.sm, color = c.textSecondary)) } },
        trailingIcon =
            if (revealable || extraAction != null) {
                {
                    Row {
                        extraAction?.invoke()
                        if (revealable) {
                            val description =
                                stringResource(if (shown) R.string.action_hide else R.string.action_show)
                            RoundIconButton(
                                icon = if (shown) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                label = description,
                                onClick = { shown = !shown },
                                tint = c.textSecondary,
                            )
                        }
                    }
                }
            } else {
                null
            },
        textObfuscationMode = if (shown) TextObfuscationMode.Visible else TextObfuscationMode.RevealLastTyped,
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
        shape = RoundedCornerShape(FLRadius.xs),
        colors = fieldColors(),
    )
}

/** Says [text] as an error notice. The role is a live region, so TalkBack reads it when it appears. */
@Composable
fun ErrorText(text: String) {
    Notice(text, isError = true)
}

@Composable
fun BusyRow(label: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
        Text(label, style = flText(FLText.base, color = FigLock.colors.textSecondary))
    }
}
