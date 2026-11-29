package com.jujidaw.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color

/**
 * Derives a Material 3 dark [ColorScheme] from any [SootColors] instance so custom
 * theme overrides propagate consistently to both custom Soot controls and M3 primitives.
 */
internal fun sootDarkColorScheme(colors: SootColors): ColorScheme =
    darkColorScheme(
        primary = colors.amber,
        onPrimary = colors.onAmber,
        primaryContainer = colors.soot2,
        onPrimaryContainer = colors.amber,
        inversePrimary = colors.amber,
        secondary = colors.signalTeal,
        onSecondary = colors.onSignalTeal,
        secondaryContainer = colors.soot1,
        onSecondaryContainer = colors.signalTeal,
        tertiary = colors.amber,
        onTertiary = colors.onAmber,
        tertiaryContainer = colors.soot1,
        onTertiaryContainer = colors.amber,
        background = colors.soot0,
        onBackground = colors.textPrimary,
        surface = colors.soot1,
        onSurface = colors.textPrimary,
        surfaceVariant = colors.soot2,
        onSurfaceVariant = colors.textSecondary,
        surfaceTint = colors.soot2,
        inverseSurface = colors.textPrimary,
        inverseOnSurface = colors.soot0,
        surfaceContainerLowest = colors.soot0,
        surfaceContainerLow = SurfaceContainerLow,
        surfaceContainer = colors.soot2,
        surfaceContainerHigh = SurfaceContainerHigh,
        surfaceContainerHighest = colors.soot3,
        outline = colors.hairline,
        outlineVariant = colors.hairlineSubtle,
        error = colors.stateRecord,
        onError = colors.onStateRecord,
        errorContainer = colors.stateRecord.copy(alpha = 0.22f),
        onErrorContainer = colors.textPrimary,
        scrim = Color(0xB3000000),
    )

@Composable
fun JujiDawTheme(
    colors: SootColors = DefaultSootColors,
    content: @Composable () -> Unit,
) {
    val colorScheme = remember(colors) { sootDarkColorScheme(colors) }
    CompositionLocalProvider(LocalSootColors provides colors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = SynthTypography,
            content = content,
        )
    }
}
