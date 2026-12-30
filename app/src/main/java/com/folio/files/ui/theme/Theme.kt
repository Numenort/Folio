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
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.folio.files.data.AppThemeMode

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

val LocalFolioPalette = staticCompositionLocalOf { LightFolioPalette }

object FolioThemeTokens {
    val palette: FolioPalette
        @Composable get() = LocalFolioPalette.current
}

private val FolioTypography = Typography(
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
        letterSpacing = (-0.1).sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 21.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 19.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp
    )
)

@Composable
fun FolioTheme(
    themeMode: AppThemeMode,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        AppThemeMode.SYSTEM -> systemDark
        AppThemeMode.LIGHT -> false
        AppThemeMode.DARK, AppThemeMode.OLED_BLACK -> true
    }

    val palette = when (themeMode) {
        AppThemeMode.LIGHT -> LightFolioPalette
        AppThemeMode.DARK -> DarkFolioPalette
        AppThemeMode.OLED_BLACK -> OledFolioPalette
        AppThemeMode.SYSTEM -> if (systemDark) DarkFolioPalette else LightFolioPalette
    }

    val colorScheme = if (useDark) {
        darkColorScheme(
            primary = palette.accent,
            onPrimary = Color(0xFF0A1628),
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

    CompositionLocalProvider(LocalFolioPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = FolioTypography,
            content = content
        )
    }
}
