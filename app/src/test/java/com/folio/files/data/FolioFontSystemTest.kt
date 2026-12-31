package com.folio.files.data

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.folio.files.ui.theme.buildFolioTypography
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FolioFontSystemTest {

    @Test
    fun supportedFontExtensionsRecognizedCaseInsensitively() {
        assertTrue(CustomFontManager.isSupportedFontFileName("LXGWWenKai-Regular.ttf"))
        assertTrue(CustomFontManager.isSupportedFontFileName("NotoSerifSC.OTF"))
        assertTrue(CustomFontManager.isSupportedFontFileName("PingFang.ttc"))
        assertFalse(CustomFontManager.isSupportedFontFileName("document.pdf"))
        assertFalse(CustomFontManager.isSupportedFontFileName("font_without_ext"))
        assertFalse(CustomFontManager.isSupportedFontFileName("archive.ttf.zip"))
    }

    @Test
    fun formatFontDisplayNameCleansSeparatorsAndPreservesUnicode() {
        assertEquals(
            "LXGW WenKai Regular",
            CustomFontManager.formatFontDisplayName("LXGW_WenKai-Regular.ttf")
        )
        assertEquals(
            "霞鹜文楷 常规体",
            CustomFontManager.formatFontDisplayName("霞鹜文楷_常规体.otf")
        )
        assertEquals(
            "JetBrains Mono",
            CustomFontManager.formatFontDisplayName("JetBrains--Mono__  .ttf")
        )
    }

    @Test
    fun builtInPresetsResolveExpectedFamiliesAndWeights() {
        assertEquals(FontFamily.Default, CustomFontManager.resolveBuiltInFamily(AppFontPreset.SYSTEM))
        assertEquals(FontFamily.SansSerif, CustomFontManager.resolveBuiltInFamily(AppFontPreset.HUMANIST_SANS))
        assertEquals(FontFamily.Serif, CustomFontManager.resolveBuiltInFamily(AppFontPreset.EDITORIAL_SERIF))
        assertEquals(FontFamily.Monospace, CustomFontManager.resolveBuiltInFamily(AppFontPreset.CODE_MONO))
        assertEquals(FontFamily.SansSerif, CustomFontManager.resolveBuiltInFamily(AppFontPreset.AIRY_LIGHT))

        assertEquals(FontWeight.Light, CustomFontManager.resolveBodyWeight(AppFontPreset.AIRY_LIGHT))
        assertEquals(FontWeight.Medium, CustomFontManager.resolveTitleWeight(AppFontPreset.AIRY_LIGHT))
        assertEquals(FontWeight.Normal, CustomFontManager.resolveBodyWeight(AppFontPreset.SYSTEM))
        assertEquals(FontWeight.SemiBold, CustomFontManager.resolveTitleWeight(AppFontPreset.SYSTEM))
    }

    @Test
    fun typographyScalesMonotonicallyAcrossFontScalePresets() {
        val compact = buildFolioTypography(
            AppFontConfig(preset = AppFontPreset.SYSTEM, fontScale = AppFontScale.COMPACT),
            FontFamily.Default
        )
        val standard = buildFolioTypography(
            AppFontConfig(preset = AppFontPreset.SYSTEM, fontScale = AppFontScale.STANDARD),
            FontFamily.Default
        )
        val comfortable = buildFolioTypography(
            AppFontConfig(preset = AppFontPreset.SYSTEM, fontScale = AppFontScale.COMFORTABLE),
            FontFamily.Default
        )
        val large = buildFolioTypography(
            AppFontConfig(preset = AppFontPreset.SYSTEM, fontScale = AppFontScale.LARGE),
            FontFamily.Default
        )

        assertTrue(compact.bodyMedium.fontSize.value < standard.bodyMedium.fontSize.value)
        assertTrue(standard.bodyMedium.fontSize.value < comfortable.bodyMedium.fontSize.value)
        assertTrue(comfortable.bodyMedium.fontSize.value < large.bodyMedium.fontSize.value)

        assertTrue(compact.titleLarge.lineHeight.value < large.titleLarge.lineHeight.value)
        assertTrue(compact.labelSmall.fontSize.value < large.labelSmall.fontSize.value)
    }

    @Test
    fun airyLightPresetAppliesAiryTrackingAndCustomFontFamilyPropagates() {
        val serifTypo = buildFolioTypography(
            AppFontConfig(preset = AppFontPreset.EDITORIAL_SERIF, fontScale = AppFontScale.STANDARD),
            FontFamily.Serif
        )
        val airyTypo = buildFolioTypography(
            AppFontConfig(preset = AppFontPreset.AIRY_LIGHT, fontScale = AppFontScale.STANDARD),
            FontFamily.SansSerif
        )

        assertEquals(FontFamily.Serif, serifTypo.titleMedium.fontFamily)
        assertEquals(FontFamily.Serif, serifTypo.bodyLarge.fontFamily)
        assertEquals(FontWeight.Light, airyTypo.bodyMedium.fontWeight)
        assertTrue(airyTypo.bodyMedium.letterSpacing.value > serifTypo.bodyMedium.letterSpacing.value)
    }
}
