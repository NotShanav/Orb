package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = JarvisGold,
    onPrimary = AmoledBlack,
    primaryContainer = Color(0xFF382200),
    onPrimaryContainer = Color(0xFFFFDFA0),
    secondary = JarvisAmber,
    onSecondary = AmoledBlack,
    secondaryContainer = Color(0xFF421700),
    onSecondaryContainer = Color(0xFFFFDBCF),
    tertiary = JarvisGoldBright,
    onTertiary = AmoledBlack,
    background = AmoledBlack,
    onBackground = TextPrimary,
    surface = AmoledBlack,
    onSurface = TextPrimary,
    surfaceVariant = DarkSurface,
    onSurfaceVariant = TextSecondary,
    surfaceContainer = DarkSurfaceContainer,
    surfaceContainerHigh = DarkSurfaceContainerHigh,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant
)

@Composable
fun OfflineOrbTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = DarkColorScheme,
        typography = Typography,
        content = content
    )
}
