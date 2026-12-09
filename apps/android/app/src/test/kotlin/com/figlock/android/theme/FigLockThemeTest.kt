package com.figlock.android.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class FigLockThemeTest {
    @Test
    fun lightSchemeFollowsTheTokens() {
        val scheme = materialColorScheme(darkTheme = false)
        assertEquals(Color(0xFF3B5AFE), scheme.primary) // --color-primary
        assertEquals(FLColors.light.bg, scheme.background)
        assertEquals(FLColors.light.danger, scheme.error)
        assertEquals(FLColors.light.agent, scheme.tertiary)
    }

    @Test
    fun darkSchemeIsATrueBlackCanvasWithTheDarkPrimary() {
        val scheme = materialColorScheme(darkTheme = true)
        assertEquals(Color(0xFF000000), scheme.background)
        assertEquals(Color(0xFF9FB0FF), scheme.primary)
        assertNotEquals(materialColorScheme(false).primary, scheme.primary)
    }

    @Test
    fun androidTouchTargetIs48dpAndSpacingIsOnTheFourGrid() {
        assertEquals(48f, FLSize.touchTarget.value, 0f)
        assertEquals(16f, FLSpace.s4.value, 0f)
    }
}
