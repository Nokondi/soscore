package org.soscore.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * soscore's theme: light or dark as the system is set, in soscore's own blues, the logo's sky and sea ([Blue]). Only
 * the app's controls follow it: the score's paper stays white, as printed music, and the score's colors are fixed for
 * it (`ScoreColors`).
 */
@Composable
fun SoscoreTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = soscoreColors(isSystemInDarkTheme()), content = content)
}

/** soscore's blues, lightest (50) to darkest (900). 50 is the logo's sky and 700 its rope. */
object Blue {
    val B50 = Color(0xFFEEF7FC)
    val B100 = Color(0xFFCBE7F6)
    val B200 = Color(0xFFA8D7F0)
    val B300 = Color(0xFF85C7EA)
    val B400 = Color(0xFF62B7E4)
    val B500 = Color(0xFF3FA7DE)
    val B600 = Color(0xFF2394D1)
    val B700 = Color(0xFF1E7CAE)
    val B800 = Color(0xFF176087)
    val B900 = Color(0xFF124A69)
}

// The neutrals around the blues: text, outlines and dark mode's surfaces, each tinted towards them.
private val INK = Color(0xFF0E1D26)
private val INK_VARIANT = Color(0xFF3B4D59)
private val OUTLINE_LIGHT = Color(0xFF687C89)
private val OUTLINE_VARIANT_LIGHT = Color(0xFFBFD3DF)
private val NIGHT = Color(0xFF0B1820)
private val NIGHT_LOWEST = Color(0xFF071117)
private val NIGHT_LOW = Color(0xFF0F212C)
private val NIGHT_CONTAINER = Color(0xFF132733)
private val NIGHT_HIGH = Color(0xFF1A303E)
private val NIGHT_HIGHEST = Color(0xFF213949)
private val PALE = Color(0xFFE2EEF5)
private val PALE_VARIANT = Color(0xFFB5C7D2)
private val OUTLINE_DARK = Color(0xFF82949F)
private val OUTLINE_VARIANT_DARK = Color(0xFF3B4D59)

private val LIGHT = lightColorScheme(
    primary = Blue.B800,
    onPrimary = Color.White,
    primaryContainer = Blue.B100,
    onPrimaryContainer = Blue.B900,
    inversePrimary = Blue.B300,
    secondary = Blue.B700,
    onSecondary = Color.White,
    secondaryContainer = Blue.B200,
    onSecondaryContainer = Blue.B900,
    tertiary = Blue.B900,
    onTertiary = Color.White,
    tertiaryContainer = Blue.B100,
    onTertiaryContainer = Blue.B900,
    background = Blue.B50,
    onBackground = INK,
    surface = Blue.B50,
    onSurface = INK,
    surfaceVariant = Blue.B100,
    onSurfaceVariant = INK_VARIANT,
    surfaceTint = Blue.B800,
    inverseSurface = NIGHT_HIGH,
    inverseOnSurface = PALE,
    outline = OUTLINE_LIGHT,
    outlineVariant = OUTLINE_VARIANT_LIGHT,
    surfaceBright = Blue.B50,
    surfaceDim = Blue.B100,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF5FAFD),
    surfaceContainer = Blue.B50,
    surfaceContainerHigh = Color(0xFFE2F1F9),
    surfaceContainerHighest = Blue.B100,
)

private val DARK = darkColorScheme(
    primary = Blue.B300,
    onPrimary = Blue.B900,
    primaryContainer = Blue.B800,
    onPrimaryContainer = Blue.B100,
    inversePrimary = Blue.B800,
    secondary = Blue.B200,
    onSecondary = Blue.B900,
    secondaryContainer = Blue.B800,
    onSecondaryContainer = Blue.B100,
    tertiary = Blue.B100,
    onTertiary = Blue.B900,
    tertiaryContainer = Blue.B900,
    onTertiaryContainer = Blue.B100,
    background = NIGHT,
    onBackground = PALE,
    surface = NIGHT,
    onSurface = PALE,
    surfaceVariant = NIGHT_HIGHEST,
    onSurfaceVariant = PALE_VARIANT,
    surfaceTint = Blue.B300,
    inverseSurface = PALE,
    inverseOnSurface = INK,
    outline = OUTLINE_DARK,
    outlineVariant = OUTLINE_VARIANT_DARK,
    surfaceBright = NIGHT_HIGHEST,
    surfaceDim = NIGHT,
    surfaceContainerLowest = NIGHT_LOWEST,
    surfaceContainerLow = NIGHT_LOW,
    surfaceContainer = NIGHT_CONTAINER,
    surfaceContainerHigh = NIGHT_HIGH,
    surfaceContainerHighest = NIGHT_HIGHEST,
)

/** The colors of [SoscoreTheme], [dark] or light. */
fun soscoreColors(dark: Boolean): ColorScheme = if (dark) DARK else LIGHT
