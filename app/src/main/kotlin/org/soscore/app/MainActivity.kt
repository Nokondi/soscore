package org.soscore.app

import android.content.Intent
import android.content.pm.PackageManager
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import org.soscore.app.editor.DocumentFile

/**
 * soscore's one activity. It runs as a single instance, so a file another app asks it to open (from Files, an email
 * or Drive) comes to the score already open, which asks first whether to save unsaved changes.
 */
class MainActivity : ComponentActivity() {
    /** A file another app asked soscore to open, until the app has taken it. */
    private var received by mutableStateOf<Received?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // When Android brings the app back after closing it, the file it was asked to open has been handled.
        if (savedInstanceState == null) receive(intent)
        setContent {
            SoscoreTheme { SoscoreApp(received = received, onReceive = { received = null }) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        receive(intent)
    }

    /**
     * Takes the file [intent] asks soscore to open, if it asks for one, while the permission it came with holds, and
     * keeps that permission if the app that sent it allows, so it can be reopened later. It can be saved back to if
     * the app gave permission to write it, for now or for good.
     */
    private fun receive(intent: Intent) {
        val uri = Received.uriOf(intent) ?: return
        val lasting = DocumentFile.keepPermission(contentResolver, uri)
        val write = Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val canWrite = checkCallingOrSelfUriPermission(uri, write) == PackageManager.PERMISSION_GRANTED
        received = Received(uri, canSave = lasting || canWrite, lasting = lasting)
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
                KeyboardShortcutInfo("Fit the score to the view", KeyEvent.KEYCODE_0, ctrl),
                KeyboardShortcutInfo(
                    "Switch between page and continuous view",
                    KeyEvent.KEYCODE_V,
                    ctrl or KeyEvent.META_SHIFT_ON,
                ),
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
