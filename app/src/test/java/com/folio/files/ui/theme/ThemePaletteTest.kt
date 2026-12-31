package com.folio.files.ui.theme

import androidx.compose.ui.graphics.Color
import com.folio.files.data.AppThemeStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ThemePaletteTest {

    @Test
    fun allSixThemeStylesSupportLightDarkAndPureBlackOledDistinctly() {
        for (style in AppThemeStyle.entries) {
            val light = resolveFolioPalette(style, useDark = false, isOled = false)
            val dark = resolveFolioPalette(style, useDark = true, isOled = false)
            val oled = resolveFolioPalette(style, useDark = true, isOled = true)

            assertEquals("OLED canvas for $style must be pure black", Color.Black, oled.canvas)
            assertNotEquals("Light & Dark canvas for $style must differ", light.canvas, dark.canvas)
            assertNotEquals("Dark & OLED canvas for $style must differ", dark.canvas, oled.canvas)
            assertNotEquals("Primary text must contrast against canvas for $style (light)", light.canvas, light.textPrimary)
            assertNotEquals("Primary text must contrast against canvas for $style (dark)", dark.canvas, dark.textPrimary)
            assertNotEquals("Primary text must contrast against canvas for $style (oled)", oled.canvas, oled.textPrimary)
        }
    }

    @Test
    fun seasonalThemesHaveDistinctAccentIdentities() {
        val accents = AppThemeStyle.entries.map {
            resolveFolioPalette(it, useDark = false, isOled = false).accent
        }.toSet()
        assertEquals(AppThemeStyle.entries.size, accents.size)
    }
}
