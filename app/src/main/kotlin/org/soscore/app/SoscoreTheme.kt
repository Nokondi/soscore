package org.soscore.app

import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

/**
 * soscore's theme: light or dark as the system is set, in the colors Android takes from the wallpaper (Android 12
 * and later), or Material's own. Only the app's controls follow it: the score's paper stays white, as printed music,
 * and the score's colors are fixed for it (`ScoreColors`).
 */
@Composable
fun SoscoreTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = soscoreColors(LocalContext.current, isSystemInDarkTheme()), content = content)
}

/** The colors of [SoscoreTheme], [dark] or light. */
fun soscoreColors(context: Context, dark: Boolean): ColorScheme = when {
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) {
        dynamicDarkColorScheme(context)
    } else {
        dynamicLightColorScheme(context)
    }

    dark -> darkColorScheme()

    else -> lightColorScheme()
}
