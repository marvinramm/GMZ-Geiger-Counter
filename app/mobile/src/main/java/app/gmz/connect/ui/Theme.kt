// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm
package app.gmz.connect.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.gmz.connect.protocol.Level

private val Light = lightColorScheme(
    primary = Color(0xFF4F46E5),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE2E0FF),
    onPrimaryContainer = Color(0xFF17115E),
    secondary = Color(0xFF5C5A78),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE5E2FA),
    onSecondaryContainer = Color(0xFF1A1834),
    tertiary = Color(0xFF9B2BB3),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFBDDFF),
    onTertiaryContainer = Color(0xFF36003F),
    background = Color(0xFFFBFAFF),
    onBackground = Color(0xFF1B1B21),
    surface = Color(0xFFFBFAFF),
    onSurface = Color(0xFF1B1B21),
    surfaceVariant = Color(0xFFE5E3F0),
    onSurfaceVariant = Color(0xFF494756),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF5F3FC),
    surfaceContainer = Color(0xFFF0EEF9),
    surfaceContainerHigh = Color(0xFFEAE8F4),
    surfaceContainerHighest = Color(0xFFE4E2EF),
    outline = Color(0xFF797687),
    outlineVariant = Color(0xFFCBC8D8),
)

private val Dark = darkColorScheme(
    primary = Color(0xFFC2C1FF),
    onPrimary = Color(0xFF221A85),
    primaryContainer = Color(0xFF3A32B8),
    onPrimaryContainer = Color(0xFFE4E1FF),
    secondary = Color(0xFFC7C4E3),
    onSecondary = Color(0xFF2F2D48),
    secondaryContainer = Color(0xFF45435F),
    onSecondaryContainer = Color(0xFFE4E0FF),
    tertiary = Color(0xFFF0AFFF),
    onTertiary = Color(0xFF560066),
    tertiaryContainer = Color(0xFF791291),
    onTertiaryContainer = Color(0xFFFCD7FF),
    background = Color(0xFF121219),
    onBackground = Color(0xFFE5E2EB),
    surface = Color(0xFF121219),
    onSurface = Color(0xFFE5E2EB),
    surfaceVariant = Color(0xFF474554),
    onSurfaceVariant = Color(0xFFC9C5D6),
    surfaceContainerLowest = Color(0xFF0D0D13),
    surfaceContainerLow = Color(0xFF1A1A22),
    surfaceContainer = Color(0xFF1F1F28),
    surfaceContainerHigh = Color(0xFF292933),
    surfaceContainerHighest = Color(0xFF34343F),
    outline = Color(0xFF93909F),
    outlineVariant = Color(0xFF474554),
)

/** Colours of the five radiation levels. They always come with a word or an icon, never alone. */
@Immutable
class LevelColors(val isDark: Boolean, private val main: List<Color>, private val container: List<Color>, private val text: List<Color>) {
    fun main(level: Level) = main[level.ordinal]
    fun container(level: Level) = container[level.ordinal]

    /** Text on [container]. */
    fun text(level: Level) = text[level.ordinal]
}

private val LightLevels = LevelColors(
    isDark = false,
    main = listOf(Color(0xFF14975F), Color(0xFFD29200), Color(0xFFE8650A), Color(0xFFDC2B3C), Color(0xFFB4138C)),
    container = listOf(Color(0xFFD3F3E2), Color(0xFFFFECC2), Color(0xFFFFE0CC), Color(0xFFFFDADB), Color(0xFFFFD8F1)),
    text = listOf(Color(0xFF00452A), Color(0xFF523800), Color(0xFF6A2B00), Color(0xFF7A0013), Color(0xFF66004E)),
)

private val DarkLevels = LevelColors(
    isDark = true,
    main = listOf(Color(0xFF4FD494), Color(0xFFF7C64B), Color(0xFFFF9A55), Color(0xFFFF6B73), Color(0xFFFF74D2)),
    container = listOf(Color(0xFF0E3A27), Color(0xFF463407), Color(0xFF54290C), Color(0xFF5E141D), Color(0xFF571045)),
    text = listOf(Color(0xFFB4F3D2), Color(0xFFFFE3A3), Color(0xFFFFD5B8), Color(0xFFFFD4D6), Color(0xFFFFD1EF)),
)

val LocalLevels = staticCompositionLocalOf { LightLevels }

/** Digits of equal width, so changing values don't jump. */
private const val TABULAR = "tnum"

fun TextStyle.digits() = copy(fontFeatureSettings = TABULAR)

private val Type = Typography().run {
    copy(
        displayLarge = displayLarge.copy(fontSize = 68.sp, lineHeight = 72.sp, fontWeight = FontWeight.Medium, letterSpacing = (-2.5).sp).digits(),
        displayMedium = displayMedium.copy(fontWeight = FontWeight.Medium, letterSpacing = (-1.2).sp).digits(),
        displaySmall = displaySmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.8).sp),
        headlineMedium = headlineMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp),
        headlineSmall = headlineSmall.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.3).sp),
        titleLarge = titleLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
        bodyLarge = bodyLarge.copy(letterSpacing = 0.1.sp),
        bodyMedium = bodyMedium.copy(letterSpacing = 0.1.sp),
        bodySmall = bodySmall.copy(letterSpacing = 0.15.sp),
    )
}

private val Rounded = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/** Material You colours from the wallpaper, with the indigo of the logo as an alternative. */
@Composable
fun GmzTheme(dynamicColor: Boolean = true, content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> Dark
        else -> Light
    }
    CompositionLocalProvider(LocalLevels provides if (dark) DarkLevels else LightLevels, LocalContentColor provides scheme.onSurface) {
        MaterialTheme(colorScheme = scheme, typography = Type, shapes = Rounded, content = content)
    }
}
