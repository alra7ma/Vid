package com.vidiohatak.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vidiohatak.domain.ColorPaletteId
import com.vidiohatak.domain.ThemeMode
import com.vidiohatak.domain.UserPreferences
import com.vidiohatak.ui.R

val CairoFontFamily = FontFamily(
    Font(R.font.cairo, FontWeight.Normal),
    Font(R.font.cairo, FontWeight.SemiBold),
    Font(R.font.cairo, FontWeight.Bold)
)

val TajawalFontFamily = FontFamily(
    Font(R.font.tajawal, FontWeight.Normal),
    Font(R.font.tajawal, FontWeight.Medium),
    Font(R.font.tajawal, FontWeight.Bold)
)

val VidiohatakTypography = Typography(
    displayLarge = TextStyle(fontFamily = CairoFontFamily, fontWeight = FontWeight.Bold, fontSize = 36.sp, lineHeight = 44.sp),
    headlineMedium = TextStyle(fontFamily = CairoFontFamily, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 32.sp),
    titleLarge = TextStyle(fontFamily = CairoFontFamily, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontFamily = CairoFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 24.sp),
    bodyLarge = TextStyle(fontFamily = TajawalFontFamily, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontFamily = TajawalFontFamily, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = TajawalFontFamily, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 18.sp),
    labelLarge = TextStyle(fontFamily = CairoFontFamily, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontFamily = TajawalFontFamily, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp)
)

val VidiohatakShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

private fun paletteColorScheme(paletteId: ColorPaletteId, isDark: Boolean): ColorScheme {
    return when (paletteId) {
        ColorPaletteId.OBSIDIAN_CYAN -> if (isDark) {
            darkColorScheme(
                primary = Color(0xFF00D2FF),
                onPrimary = Color(0xFF04222B),
                primaryContainer = Color(0xFF0B3545),
                onPrimaryContainer = Color(0xFFB3F0FF),
                secondary = Color(0xFFFFB703),
                onSecondary = Color(0xFF2B1C00),
                secondaryContainer = Color(0xFF3E2C06),
                onSecondaryContainer = Color(0xFFFFE4A3),
                tertiary = Color(0xFF38BDF8),
                background = Color(0xFF0A101B),
                onBackground = Color(0xFFEAF2FA),
                surface = Color(0xFF0F172A),
                onSurface = Color(0xFFEAF2FA),
                surfaceVariant = Color(0xFF17233A),
                onSurfaceVariant = Color(0xFFB3C3DC),
                outline = Color(0xFF2B3E5E),
                error = Color(0xFFFF6B6B)
            )
        } else {
            lightColorScheme(
                primary = Color(0xFF0077B6),
                onPrimary = Color.White,
                primaryContainer = Color(0xFFD3F1FF),
                onPrimaryContainer = Color(0xFF00263B),
                secondary = Color(0xFFD97706),
                onSecondary = Color.White,
                secondaryContainer = Color(0xFFFEF0C7),
                onSecondaryContainer = Color(0xFF3F2000),
                background = Color(0xFFF4F8FC),
                onBackground = Color(0xFF0F172A),
                surface = Color(0xFFFFFFFF),
                onSurface = Color(0xFF0F172A),
                surfaceVariant = Color(0xFFE6EEF8),
                onSurfaceVariant = Color(0xFF3E5068),
                outline = Color(0xFFBDCCE0)
            )
        }

        ColorPaletteId.ROYAL_EMERALD -> if (isDark) {
            darkColorScheme(
                primary = Color(0xFF10B981),
                onPrimary = Color(0xFF022C1E),
                primaryContainer = Color(0xFF094231),
                onPrimaryContainer = Color(0xFFA7F3D0),
                secondary = Color(0xFFF59E0B),
                onSecondary = Color(0xFF2D1900),
                background = Color(0xFF081411),
                surface = Color(0xFF0E1F1A),
                surfaceVariant = Color(0xFF162F28),
                onSurface = Color(0xFFE9F7F2),
                onSurfaceVariant = Color(0xFFA8C9BE)
            )
        } else {
            lightColorScheme(
                primary = Color(0xFF059669),
                onPrimary = Color.White,
                primaryContainer = Color(0xFFD1FAE5),
                secondary = Color(0xFFD97706),
                background = Color(0xFFF3FAF7),
                surface = Color.White,
                surfaceVariant = Color(0xFFE1F2EC)
            )
        }

        ColorPaletteId.SUNSET_AMBER -> if (isDark) {
            darkColorScheme(
                primary = Color(0xFFF59E0B),
                onPrimary = Color(0xFF2A1700),
                primaryContainer = Color(0xFF472905),
                onPrimaryContainer = Color(0xFFFDE68A),
                secondary = Color(0xFFFB7185),
                background = Color(0xFF15100D),
                surface = Color(0xFF1E1713),
                surfaceVariant = Color(0xFF2E221B),
                onSurface = Color(0xFFFAF3EE),
                onSurfaceVariant = Color(0xFFD5BFB2)
            )
        } else {
            lightColorScheme(
                primary = Color(0xFFB45309),
                onPrimary = Color.White,
                primaryContainer = Color(0xFFFEF3C7),
                secondary = Color(0xFFE11D48),
                background = Color(0xFFFCF8F4),
                surface = Color.White,
                surfaceVariant = Color(0xFFF5EAE0)
            )
        }

        ColorPaletteId.CRIMSON_ROSE -> if (isDark) {
            darkColorScheme(
                primary = Color(0xFFF43F5E),
                onPrimary = Color.White,
                primaryContainer = Color(0xFF4B1222),
                onPrimaryContainer = Color(0xFFFFCCD6),
                secondary = Color(0xFFA78BFA),
                background = Color(0xFF140D13),
                surface = Color(0xFF1F131D),
                surfaceVariant = Color(0xFF2F1E2C),
                onSurface = Color(0xFFFAEFF6),
                onSurfaceVariant = Color(0xFFD3B9C9)
            )
        } else {
            lightColorScheme(
                primary = Color(0xFFBE123C),
                onPrimary = Color.White,
                primaryContainer = Color(0xFFFFE4E6),
                secondary = Color(0xFF7C3AED),
                background = Color(0xFFFDF6F8),
                surface = Color.White,
                surfaceVariant = Color(0xFFF6E6EB)
            )
        }

        ColorPaletteId.DYNAMIC -> paletteColorScheme(ColorPaletteId.OBSIDIAN_CYAN, isDark)
    }
}

@Composable
fun VidiohatakTheme(
    preferences: UserPreferences,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (preferences.themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }

    val context = LocalContext.current
    val colorScheme = if (preferences.paletteId == ColorPaletteId.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        if (useDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else {
        paletteColorScheme(preferences.paletteId, useDark)
    }

    val currentDensity = LocalDensity.current
    val scaledDensity = Density(
        density = currentDensity.density,
        fontScale = (currentDensity.fontScale * preferences.fontScale).coerceIn(0.8f, 1.8f)
    )

    CompositionLocalProvider(
        LocalLayoutDirection provides LayoutDirection.Rtl,
        LocalDensity provides scaledDensity
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = VidiohatakTypography,
            shapes = VidiohatakShapes,
            content = content
        )
    }
}
