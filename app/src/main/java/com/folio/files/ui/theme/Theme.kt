package com.folio.files.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.folio.files.data.AppFontConfig
import com.folio.files.data.AppFontPreset
import com.folio.files.data.AppThemeMode
import com.folio.files.data.AppThemeStyle
import com.folio.files.data.CustomFontManager

@Immutable
data class FolioPalette(
    val canvas: Color,
    val surfaceElevated: Color,
    val surfaceSubtle: Color,
    val hairline: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accent: Color,
    val accentSoft: Color,
    val danger: Color,
    val success: Color,
    val warning: Color
)

// --- Default Palettes ---
val LightFolioPalette = FolioPalette(
    canvas = Color(0xFFF6F7F9),
    surfaceElevated = Color(0xFFFFFFFF),
    surfaceSubtle = Color(0xFFEEF1F6),
    hairline = Color(0xFFE6E9F0),
    textPrimary = Color(0xFF0F172A),
    textSecondary = Color(0xFF475569),
    textMuted = Color(0xFF94A3B8),
    accent = Color(0xFF2563EB),
    accentSoft = Color(0xFFDBEAFE),
    danger = Color(0xFFDC2626),
    success = Color(0xFF059669),
    warning = Color(0xFFD97706)
)

val DarkFolioPalette = FolioPalette(
    canvas = Color(0xFF0F1116),
    surfaceElevated = Color(0xFF171B22),
    surfaceSubtle = Color(0xFF1F242E),
    hairline = Color(0xFF262C38),
    textPrimary = Color(0xFFF1F5F9),
    textSecondary = Color(0xFF94A3B8),
    textMuted = Color(0xFF64748B),
    accent = Color(0xFF60A5FA),
    accentSoft = Color(0xFF1E3A5F),
    danger = Color(0xFFF87171),
    success = Color(0xFF34D399),
    warning = Color(0xFFFBBF24)
)

val OledFolioPalette = FolioPalette(
    canvas = Color(0xFF000000),
    surfaceElevated = Color(0xFF0E1015),
    surfaceSubtle = Color(0xFF161A22),
    hairline = Color(0xFF1E232D),
    textPrimary = Color(0xFFF8FAFC),
    textSecondary = Color(0xFF94A3B8),
    textMuted = Color(0xFF64748B),
    accent = Color(0xFF60A5FA),
    accentSoft = Color(0xFF172D4B),
    danger = Color(0xFFF87171),
    success = Color(0xFF34D399),
    warning = Color(0xFFFBBF24)
)

// --- 🎄 Christmas (Light / Dark / OLED) ---
val ChristmasLightPalette = FolioPalette(
    canvas = Color(0xFFFBF6F4),
    surfaceElevated = Color(0xFFFFFFFF),
    surfaceSubtle = Color(0xFFF4EAE7),
    hairline = Color(0xFFEADCD7),
    textPrimary = Color(0xFF1D2A22),
    textSecondary = Color(0xFF4F5D54),
    textMuted = Color(0xFF8C9790),
    accent = Color(0xFFC41E3A),
    accentSoft = Color(0xFFFCE4E8),
    danger = Color(0xFFB91C1C),
    success = Color(0xFF15803D),
    warning = Color(0xFFCA8A04)
)

val ChristmasDarkPalette = FolioPalette(
    canvas = Color(0xFF101713),
    surfaceElevated = Color(0xFF18221C),
    surfaceSubtle = Color(0xFF212F27),
    hairline = Color(0xFF2C3E34),
    textPrimary = Color(0xFFF9F4F0),
    textSecondary = Color(0xFFB4C3B8),
    textMuted = Color(0xFF7B8E80),
    accent = Color(0xFFF43F5E),
    accentSoft = Color(0xFF471824),
    danger = Color(0xFFFB7185),
    success = Color(0xFF4ADE80),
    warning = Color(0xFFFACC15)
)

val ChristmasOledPalette = FolioPalette(
    canvas = Color(0xFF000000),
    surfaceElevated = Color(0xFF0E1410),
    surfaceSubtle = Color(0xFF17211B),
    hairline = Color(0xFF223027),
    textPrimary = Color(0xFFFAF6F2),
    textSecondary = Color(0xFFAAB9AE),
    textMuted = Color(0xFF728577),
    accent = Color(0xFFFF4D6D),
    accentSoft = Color(0xFF3E121D),
    danger = Color(0xFFFB7185),
    success = Color(0xFF4ADE80),
    warning = Color(0xFFFACC15)
)

// --- 🌸 Spring (Light / Dark / OLED) ---
val SpringLightPalette = FolioPalette(
    canvas = Color(0xFFFDF6F8),
    surfaceElevated = Color(0xFFFFFFFF),
    surfaceSubtle = Color(0xFFF8EBF0),
    hairline = Color(0xFFF0DCE5),
    textPrimary = Color(0xFF281922),
    textSecondary = Color(0xFF684D5D),
    textMuted = Color(0xFFA38898),
    accent = Color(0xFFDB4B7E),
    accentSoft = Color(0xFFFCE2EC),
    danger = Color(0xFFE11D48),
    success = Color(0xFF1E9E63),
    warning = Color(0xFFD97706)
)

val SpringDarkPalette = FolioPalette(
    canvas = Color(0xFF161015),
    surfaceElevated = Color(0xFF20171F),
    surfaceSubtle = Color(0xFF2A1F29),
    hairline = Color(0xFF3A2B38),
    textPrimary = Color(0xFFFBF2F6),
    textSecondary = Color(0xFFCBB2C1),
    textMuted = Color(0xFF917486),
    accent = Color(0xFFF472B6),
    accentSoft = Color(0xFF4A1D35),
    danger = Color(0xFFFB7185),
    success = Color(0xFF4ADE80),
    warning = Color(0xFFFBBF24)
)

val SpringOledPalette = FolioPalette(
    canvas = Color(0xFF000000),
    surfaceElevated = Color(0xFF130D12),
    surfaceSubtle = Color(0xFF1E141C),
    hairline = Color(0xFF2E1F2B),
    textPrimary = Color(0xFFFDF4F8),
    textSecondary = Color(0xFFC4AAB9),
    textMuted = Color(0xFF886B7D),
    accent = Color(0xFFF472B6),
    accentSoft = Color(0xFF42172E),
    danger = Color(0xFFFB7185),
    success = Color(0xFF4ADE80),
    warning = Color(0xFFFBBF24)
)

// --- 🌊 Summer (Light / Dark / OLED) ---
val SummerLightPalette = FolioPalette(
    canvas = Color(0xFFF0F9FE),
    surfaceElevated = Color(0xFFFFFFFF),
    surfaceSubtle = Color(0xFFE2F3FC),
    hairline = Color(0xFFD2EAF8),
    textPrimary = Color(0xFF0C2233),
    textSecondary = Color(0xFF3E627C),
    textMuted = Color(0xFF7FA1B8),
    accent = Color(0xFF0284C7),
    accentSoft = Color(0xFFD6F0FD),
    danger = Color(0xFFDC2626),
    success = Color(0xFF0D9488),
    warning = Color(0xFFEA580C)
)

val SummerDarkPalette = FolioPalette(
    canvas = Color(0xFF0B1620),
    surfaceElevated = Color(0xFF112130),
    surfaceSubtle = Color(0xFF192D40),
    hairline = Color(0xFF243C54),
    textPrimary = Color(0xFFECF8FF),
    textSecondary = Color(0xFF9AC2DC),
    textMuted = Color(0xFF638AA4),
    accent = Color(0xFF38BDF8),
    accentSoft = Color(0xFF113954),
    danger = Color(0xFFF87171),
    success = Color(0xFF2DD4BF),
    warning = Color(0xFFFB923C)
)

val SummerOledPalette = FolioPalette(
    canvas = Color(0xFF000000),
    surfaceElevated = Color(0xFF0A141D),
    surfaceSubtle = Color(0xFF11202E),
    hairline = Color(0xFF1B3042),
    textPrimary = Color(0xFFF0FAFF),
    textSecondary = Color(0xFF93BAD4),
    textMuted = Color(0xFF5D829B),
    accent = Color(0xFF38BDF8),
    accentSoft = Color(0xFF0E324B),
    danger = Color(0xFFF87171),
    success = Color(0xFF2DD4BF),
    warning = Color(0xFFFB923C)
)

// --- 🍁 Autumn (Light / Dark / OLED) ---
val AutumnLightPalette = FolioPalette(
    canvas = Color(0xFFFBF5EC),
    surfaceElevated = Color(0xFFFFFDF9),
    surfaceSubtle = Color(0xFFF4E8D8),
    hairline = Color(0xFFE9D8C3),
    textPrimary = Color(0xFF2A1B12),
    textSecondary = Color(0xFF6D513E),
    textMuted = Color(0xFFA48974),
    accent = Color(0xFFC2410C),
    accentSoft = Color(0xFFFDE6D2),
    danger = Color(0xFFB91C1C),
    success = Color(0xFF4D7C0F),
    warning = Color(0xFFB45309)
)

val AutumnDarkPalette = FolioPalette(
    canvas = Color(0xFF17120E),
    surfaceElevated = Color(0xFF221A14),
    surfaceSubtle = Color(0xFF2D221B),
    hairline = Color(0xFF3D2F26),
    textPrimary = Color(0xFFFAF2EA),
    textSecondary = Color(0xFFC8B09C),
    textMuted = Color(0xFF8F7765),
    accent = Color(0xFFFB923C),
    accentSoft = Color(0xFF4A2511),
    danger = Color(0xFFF87171),
    success = Color(0xFFA3E635),
    warning = Color(0xFFFBBF24)
)

val AutumnOledPalette = FolioPalette(
    canvas = Color(0xFF000000),
    surfaceElevated = Color(0xFF140F0B),
    surfaceSubtle = Color(0xFF1F1711),
    hairline = Color(0xFF30241C),
    textPrimary = Color(0xFFFCF5EE),
    textSecondary = Color(0xFFC2A995),
    textMuted = Color(0xFF866F5D),
    accent = Color(0xFFFB923C),
    accentSoft = Color(0xFF421F0C),
    danger = Color(0xFFF87171),
    success = Color(0xFFA3E635),
    warning = Color(0xFFFBBF24)
)

// --- ❄️ Winter (Light / Dark / OLED) ---
val WinterLightPalette = FolioPalette(
    canvas = Color(0xFFF3F7FC),
    surfaceElevated = Color(0xFFFFFFFF),
    surfaceSubtle = Color(0xFFE6EFF8),
    hairline = Color(0xFFD7E4F2),
    textPrimary = Color(0xFF102033),
    textSecondary = Color(0xFF4A637D),
    textMuted = Color(0xFF89A1BA),
    accent = Color(0xFF0369A1),
    accentSoft = Color(0xFFDCF0FC),
    danger = Color(0xFFDC2626),
    success = Color(0xFF0D9488),
    warning = Color(0xFFD97706)
)

val WinterDarkPalette = FolioPalette(
    canvas = Color(0xFF0B1320),
    surfaceElevated = Color(0xFF132033),
    surfaceSubtle = Color(0xFF1B2D45),
    hairline = Color(0xFF253B59),
    textPrimary = Color(0xFFEEF6FF),
    textSecondary = Color(0xFF9EB7D4),
    textMuted = Color(0xFF6883A3),
    accent = Color(0xFF7DD3FC),
    accentSoft = Color(0xFF163A5A),
    danger = Color(0xFFF87171),
    success = Color(0xFF34D399),
    warning = Color(0xFFFCD34D)
)

val WinterOledPalette = FolioPalette(
    canvas = Color(0xFF000000),
    surfaceElevated = Color(0xFF0A111C),
    surfaceSubtle = Color(0xFF121E30),
    hairline = Color(0xFF1C2D45),
    textPrimary = Color(0xFFF2F8FF),
    textSecondary = Color(0xFF97B1CF),
    textMuted = Color(0xFF617C9B),
    accent = Color(0xFF7DD3FC),
    accentSoft = Color(0xFF12324E),
    danger = Color(0xFFF87171),
    success = Color(0xFF34D399),
    warning = Color(0xFFFCD34D)
)

fun resolveFolioPalette(
    style: AppThemeStyle,
    useDark: Boolean,
    isOled: Boolean
): FolioPalette = when (style) {
    AppThemeStyle.DEFAULT -> when {
        !useDark -> LightFolioPalette
        isOled -> OledFolioPalette
        else -> DarkFolioPalette
    }
    AppThemeStyle.CHRISTMAS -> when {
        !useDark -> ChristmasLightPalette
        isOled -> ChristmasOledPalette
        else -> ChristmasDarkPalette
    }
    AppThemeStyle.SPRING -> when {
        !useDark -> SpringLightPalette
        isOled -> SpringOledPalette
        else -> SpringDarkPalette
    }
    AppThemeStyle.SUMMER -> when {
        !useDark -> SummerLightPalette
        isOled -> SummerOledPalette
        else -> SummerDarkPalette
    }
    AppThemeStyle.AUTUMN -> when {
        !useDark -> AutumnLightPalette
        isOled -> AutumnOledPalette
        else -> AutumnDarkPalette
    }
    AppThemeStyle.WINTER -> when {
        !useDark -> WinterLightPalette
        isOled -> WinterOledPalette
        else -> WinterDarkPalette
    }
}

val LocalFolioPalette = staticCompositionLocalOf { LightFolioPalette }
val LocalFolioThemeStyle = staticCompositionLocalOf { AppThemeStyle.DEFAULT }
val LocalFolioFontConfig = staticCompositionLocalOf { AppFontConfig() }

object FolioThemeTokens {
    val palette: FolioPalette
        @Composable get() = LocalFolioPalette.current
    val style: AppThemeStyle
        @Composable get() = LocalFolioThemeStyle.current
    val fontConfig: AppFontConfig
        @Composable get() = LocalFolioFontConfig.current
}

fun buildFolioTypography(
    fontConfig: AppFontConfig,
    resolvedFamily: FontFamily
): Typography {
    val s = fontConfig.fontScale.scale
    val preset = fontConfig.preset
    val bodyW = CustomFontManager.resolveBodyWeight(preset)
    val titleW = CustomFontManager.resolveTitleWeight(preset)
    val trackingBoost = when (preset) {
        AppFontPreset.AIRY_LIGHT -> 0.25f
        AppFontPreset.EDITORIAL_SERIF -> 0.1f
        AppFontPreset.HUMANIST_SANS -> -0.1f
        else -> 0f
    }
    return Typography(
        headlineSmall = TextStyle(
            fontFamily = resolvedFamily,
            fontWeight = FontWeight.Bold,
            fontSize = (22f * s).sp,
            lineHeight = (29f * s).sp,
            letterSpacing = (-0.25f + trackingBoost).sp
        ),
        titleLarge = TextStyle(
            fontFamily = resolvedFamily,
            fontWeight = titleW,
            fontSize = (20f * s).sp,
            lineHeight = (26f * s).sp,
            letterSpacing = (-0.2f + trackingBoost).sp
        ),
        titleMedium = TextStyle(
            fontFamily = resolvedFamily,
            fontWeight = titleW,
            fontSize = (16f * s).sp,
            lineHeight = (22f * s).sp,
            letterSpacing = (-0.1f + trackingBoost).sp
        ),
        titleSmall = TextStyle(
            fontFamily = resolvedFamily,
            fontWeight = titleW,
            fontSize = (14.5f * s).sp,
            lineHeight = (20f * s).sp,
            letterSpacing = trackingBoost.sp
        ),
        bodyLarge = TextStyle(
            fontFamily = resolvedFamily,
            fontWeight = bodyW,
            fontSize = (15f * s).sp,
            lineHeight = (22f * s).sp,
            letterSpacing = trackingBoost.sp
        ),
        bodyMedium = TextStyle(
            fontFamily = resolvedFamily,
            fontWeight = bodyW,
            fontSize = (14f * s).sp,
            lineHeight = (20f * s).sp,
            letterSpacing = trackingBoost.sp
        ),
        bodySmall = TextStyle(
            fontFamily = resolvedFamily,
            fontWeight = bodyW,
            fontSize = (12.2f * s).sp,
            lineHeight = (17f * s).sp,
            letterSpacing = trackingBoost.sp
        ),
        labelLarge = TextStyle(
            fontFamily = resolvedFamily,
            fontWeight = FontWeight.SemiBold,
            fontSize = (13.5f * s).sp,
            lineHeight = (18f * s).sp,
            letterSpacing = trackingBoost.sp
        ),
        labelMedium = TextStyle(
            fontFamily = resolvedFamily,
            fontWeight = FontWeight.Medium,
            fontSize = (12f * s).sp,
            lineHeight = (16f * s).sp,
            letterSpacing = trackingBoost.sp
        ),
        labelSmall = TextStyle(
            fontFamily = resolvedFamily,
            fontWeight = FontWeight.Medium,
            fontSize = (11f * s).sp,
            lineHeight = (14.5f * s).sp,
            letterSpacing = trackingBoost.sp
        )
    )
}

@Composable
fun FolioTheme(
    themeMode: AppThemeMode,
    themeStyle: AppThemeStyle = AppThemeStyle.DEFAULT,
    fontConfig: AppFontConfig = AppFontConfig(),
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        AppThemeMode.SYSTEM -> systemDark
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK, AppThemeMode.OLED_BLACK -> true
    }
    val isOled = themeMode == AppThemeMode.OLED_BLACK
    val palette = resolveFolioPalette(themeStyle, useDark, isOled)

    val resolvedFontFamily = remember(fontConfig.preset, fontConfig.customFontPath) {
        if (fontConfig.preset == AppFontPreset.CUSTOM) {
            CustomFontManager.loadFontFamily(fontConfig.customFontPath)
                ?: CustomFontManager.resolveBuiltInFamily(AppFontPreset.SYSTEM)
        } else {
            CustomFontManager.resolveBuiltInFamily(fontConfig.preset)
        }
    }
    val typography = remember(fontConfig, resolvedFontFamily) {
        buildFolioTypography(fontConfig, resolvedFontFamily)
    }

    val colorScheme = if (useDark) {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = Color(0xFF0A121E),
            primaryContainer = palette.accentSoft,
            onPrimaryContainer = palette.textPrimary,
            background = palette.canvas,
            onBackground = palette.textPrimary,
            surface = palette.surfaceElevated,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceSubtle,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.hairline,
            outlineVariant = palette.hairline,
            error = palette.danger
        )
    } else {
        lightColorScheme(
            primary = palette.accent,
            onPrimary = Color.White,
            primaryContainer = palette.accentSoft,
            onPrimaryContainer = palette.accent,
            background = palette.canvas,
            onBackground = palette.textPrimary,
            surface = palette.surfaceElevated,
            onSurface = palette.textPrimary,
            surfaceVariant = palette.surfaceSubtle,
            onSurfaceVariant = palette.textSecondary,
            outline = palette.hairline,
            outlineVariant = palette.hairline,
            error = palette.danger
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !useDark
                controller.isAppearanceLightNavigationBars = !useDark
            }
        }
    }

    CompositionLocalProvider(
        LocalFolioPalette provides palette,
        LocalFolioThemeStyle provides themeStyle,
        LocalFolioFontConfig provides fontConfig
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            content = content
        )
    }
}
