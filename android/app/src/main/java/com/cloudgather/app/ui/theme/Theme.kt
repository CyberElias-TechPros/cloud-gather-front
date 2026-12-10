package com.cloudgather.app.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** CloudGather brand palette, shared with the web app. */
private val Indigo = Color(0xFF5058D9)
private val IndigoLight = Color(0xFFBEC2FF)
private val Teal = Color(0xFF137B68)
private val Slate = Color(0xFF526579)

internal val LightScheme = lightColorScheme(
    primary = Indigo,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE1E0FF),
    onPrimaryContainer = Color(0xFF0C0A6B),
    secondary = Slate,
    secondaryContainer = Color(0xFFD7E3F8),
    onSecondaryContainer = Color(0xFF0F1D2A),
    tertiary = Teal,
    tertiaryContainer = Color(0xFF9DF3DC),
    onTertiaryContainer = Color(0xFF00201A),
    background = Color(0xFFF8F9FF),
    surface = Color(0xFFF8F9FF),
    surfaceVariant = Color(0xFFE4E1EC),
    surfaceContainer = Color(0xFFF1F2FA),
    surfaceContainerHigh = Color(0xFFEBECF5),
    outline = Color(0xFF78767D),
    outlineVariant = Color(0xFFC9C6CF),
    error = Color(0xFFBA1A1A),
    errorContainer = Color(0xFFFFDAD6),
)

internal val DarkScheme = darkColorScheme(
    primary = IndigoLight,
    onPrimary = Color(0xFF1B1972),
    primaryContainer = Color(0xFF3538A6),
    onPrimaryContainer = Color(0xFFE1E0FF),
    secondary = Color(0xFFBAC8DC),
    secondaryContainer = Color(0xFF33424F),
    onSecondaryContainer = Color(0xFFD7E3F8),
    tertiary = Color(0xFF83D5BF),
    tertiaryContainer = Color(0xFF005045),
    onTertiaryContainer = Color(0xFF9DF3DC),
    background = Color(0xFF10121A),
    surface = Color(0xFF10121A),
    surfaceVariant = Color(0xFF47464F),
    surfaceContainer = Color(0xFF181A22),
    surfaceContainerHigh = Color(0xFF22242D),
    outline = Color(0xFF928F99),
    outlineVariant = Color(0xFF47464F),
    error = Color(0xFFFFB4AB),
    errorContainer = Color(0xFF93000A),
)

/** Slightly tighter type scale than the Material defaults — better for dense file lists. */
private val AppTypography = Typography(
    headlineLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 36.sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 26.sp, lineHeight = 32.sp),
    headlineSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 28.sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 22.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 20.sp),
)

/** Appearance preference persisted by Settings: "system" | "light" | "dark". */
@Composable
fun CloudGatherTheme(theme: String = "system", dynamicColor: Boolean = false, content: @Composable () -> Unit) {
    val dark = when (theme) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
    val scheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        dark -> DarkScheme
        else -> LightScheme
    }
    MaterialTheme(colorScheme = scheme, typography = AppTypography, content = content)
}
