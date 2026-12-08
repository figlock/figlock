package com.figlock.android.theme

import android.provider.Settings
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily

/**
 * The FigLock Material 3 theme (FIG-181). Every value comes from the tokens in Tokens.generated.kt, which
 * design/gen-kotlin-theme.py writes from design/tokens.css; this file only maps token names onto Material roles.
 * Dynamic color is off on purpose: agent teal and the status colors stay fixed ("teal means an agent") and the
 * contrast numbers in design/DESIGN.md keep holding.
 */
@Composable
fun FigLockTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    val colors = if (darkTheme) FLColors.dark else FLColors.light
    CompositionLocalProvider(LocalFLColors provides colors) {
        MaterialTheme(
            colorScheme = materialColorScheme(darkTheme),
            typography = FigLockTypography,
            shapes = FigLockShapes,
            content = content,
        )
    }
}

/** The token colors Material has no role for (agent, success, warning and their subtle fills, focus). */
val LocalFLColors = staticCompositionLocalOf { FLColors.light }

object FigLock {
    val colors: FLColorSet
        @Composable
        @ReadOnlyComposable
        get() = LocalFLColors.current
}

fun materialColorScheme(darkTheme: Boolean): ColorScheme {
    val c = if (darkTheme) FLColors.dark else FLColors.light
    val other = if (darkTheme) FLColors.light else FLColors.dark
    val base = if (darkTheme) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = c.primary,
        onPrimary = c.textOnPrimary,
        primaryContainer = c.primarySubtle,
        onPrimaryContainer = c.text,
        inversePrimary = other.primary,
        secondary = c.textSecondary,
        onSecondary = c.surface,
        secondaryContainer = c.surfaceSunken,
        onSecondaryContainer = c.text,
        tertiary = c.agent,
        onTertiary = c.surface,
        tertiaryContainer = c.agentSubtle,
        onTertiaryContainer = c.agent,
        background = c.bg,
        onBackground = c.text,
        surface = c.surface,
        onSurface = c.text,
        surfaceVariant = c.surfaceSunken,
        onSurfaceVariant = c.textSecondary,
        surfaceTint = c.primary,
        inverseSurface = c.text,
        inverseOnSurface = c.bg,
        error = c.danger,
        onError = c.textOnPrimary,
        errorContainer = c.dangerSubtle,
        onErrorContainer = c.danger,
        outline = c.borderStrong,
        outlineVariant = c.border,
        scrim = c.overlay,
        surfaceBright = c.surface,
        surfaceDim = c.bg,
        surfaceContainerLowest = c.surface,
        surfaceContainerLow = c.surface,
        surfaceContainer = c.surface,
        surfaceContainerHigh = c.surfaceRaised,
        surfaceContainerHighest = c.surfaceRaised,
    )
}

private fun style(
    size: androidx.compose.ui.unit.TextUnit,
    weight: androidx.compose.ui.text.font.FontWeight,
    leading: Float,
) = TextStyle(
    fontFamily = FontFamily.Default,
    fontSize = size,
    fontWeight = weight,
    lineHeight = size * leading,
    letterSpacing = size * 0f,
)

val FigLockTypography =
    Typography(
        displaySmall = style(FLText.xl4, FLWeight.bold, FLLeading.tight),
        headlineLarge = style(FLText.xl3, FLWeight.bold, FLLeading.tight),
        headlineMedium = style(FLText.xl2, FLWeight.semibold, FLLeading.tight),
        headlineSmall = style(FLText.xl, FLWeight.semibold, FLLeading.snug),
        titleLarge = style(FLText.xl, FLWeight.semibold, FLLeading.snug),
        titleMedium = style(FLText.md, FLWeight.semibold, FLLeading.snug),
        titleSmall = style(FLText.base, FLWeight.semibold, FLLeading.snug),
        bodyLarge = style(FLText.md, FLWeight.regular, FLLeading.normal),
        bodyMedium = style(FLText.base, FLWeight.regular, FLLeading.normal),
        bodySmall = style(FLText.sm, FLWeight.regular, FLLeading.normal),
        labelLarge = style(FLText.base, FLWeight.medium, FLLeading.snug),
        labelMedium = style(FLText.sm, FLWeight.medium, FLLeading.snug),
        labelSmall = style(FLText.xs, FLWeight.medium, FLLeading.snug),
    )

val FigLockShapes =
    Shapes(
        extraSmall = RoundedCornerShape(FLRadius.xs),
        small = RoundedCornerShape(FLRadius.sm),
        medium = RoundedCornerShape(FLRadius.md),
        large = RoundedCornerShape(FLRadius.lg),
        extraLarge = RoundedCornerShape(FLRadius.xl),
    )

/** A token duration in ms, or 0 when the person turned animations off (reduced motion). */
@Composable
fun flDuration(ms: Int): Int {
    val resolver = LocalContext.current.contentResolver
    val scale = remember { Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }
    return if (scale == 0f) 0 else ms
}
