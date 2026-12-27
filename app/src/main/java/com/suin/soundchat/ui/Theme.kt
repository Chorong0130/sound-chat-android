package com.suin.soundchat.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val Background = Color(0xFF05080A)
val Surface = Color(0xFF0B1114)
val SurfaceVariant = Color(0xFF10202A)
val Outline = Color(0xFF1B3B46)
val Cyan = Color(0xFF23CCFF)
val Mint = Color(0xFF59FFF5)
val NeonGreen = Color(0xFF44FF98)
val TextPrimary = Color(0xFFE6FBFF)
val TextMuted = Color(0xFF6E9AA3)
val Warn = Color(0xFFFFB84D)
val Danger = Color(0xFFFF5C6C)

private val SoundChatColorScheme = darkColorScheme(
    primary = Cyan,
    onPrimary = Background,
    primaryContainer = SurfaceVariant,
    onPrimaryContainer = Cyan,
    secondary = NeonGreen,
    onSecondary = Background,
    secondaryContainer = SurfaceVariant,
    onSecondaryContainer = NeonGreen,
    tertiary = Mint,
    onTertiary = Background,
    background = Background,
    onBackground = TextPrimary,
    surface = Surface,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceVariant,
    onSurfaceVariant = TextMuted,
    surfaceTint = Color.Transparent,
    outline = Outline,
    outlineVariant = Outline,
    error = Danger,
    onError = Background,
    errorContainer = SurfaceVariant,
    onErrorContainer = Danger
)

private val SoundChatTypography = Typography(
    headlineSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 32.sp
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 28.sp
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 24.sp
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.Medium,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 16.sp,
        lineHeight = 24.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 14.sp,
        lineHeight = 21.sp
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontSize = 12.sp,
        lineHeight = 18.sp
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 18.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontSize = 11.sp,
        lineHeight = 16.sp,
        letterSpacing = 0.5.sp
    )
)

@Composable
fun SoundChatTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = SoundChatColorScheme,
        typography = SoundChatTypography,
        content = content
    )
}
