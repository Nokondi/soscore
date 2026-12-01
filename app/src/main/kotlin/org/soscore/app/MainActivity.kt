package org.soscore.app

import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.KeyboardShortcutInfo
import android.view.Menu
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import org.soscore.app.editor.EditorScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SoscoreTheme { EditorScreen() }
        }
    }

    /** Lists the app's shortcuts in the system keyboard shortcuts screen (Meta + /). */
    override fun onProvideKeyboardShortcuts(data: MutableList<KeyboardShortcutGroup>, menu: Menu?, deviceId: Int) {
        super.onProvideKeyboardShortcuts(data, menu, deviceId)
        val ctrl = KeyEvent.META_CTRL_ON
        data += KeyboardShortcutGroup(
            "Score",
            listOf(
                KeyboardShortcutInfo("Open a MusicXML file", KeyEvent.KEYCODE_O, ctrl),
                KeyboardShortcutInfo("Switch between Add and Edit mode", KeyEvent.KEYCODE_E, ctrl),
                KeyboardShortcutInfo("Select next symbol", KeyEvent.KEYCODE_DPAD_RIGHT, 0),
                KeyboardShortcutInfo("Select previous symbol", KeyEvent.KEYCODE_DPAD_LEFT, 0),
                KeyboardShortcutInfo("Select first symbol", KeyEvent.KEYCODE_MOVE_HOME, 0),
                KeyboardShortcutInfo("Select last symbol", KeyEvent.KEYCODE_MOVE_END, 0),
                KeyboardShortcutInfo("Clear selection", KeyEvent.KEYCODE_ESCAPE, 0),
                KeyboardShortcutInfo("Zoom in", KeyEvent.KEYCODE_EQUALS, ctrl),
                KeyboardShortcutInfo("Zoom out", KeyEvent.KEYCODE_MINUS, ctrl),
                KeyboardShortcutInfo("Fit page width", KeyEvent.KEYCODE_0, ctrl),
            ),
        )
    }
}

@Composable
fun SoscoreTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val colors = when {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        dark -> darkColorScheme()

        else -> lightColorScheme()
    }
    MaterialTheme(colorScheme = colors, content = content)
}
