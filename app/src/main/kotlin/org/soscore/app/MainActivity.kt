package org.soscore.app

import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Bundle
import android.view.KeyEvent
import android.view.KeyboardShortcutGroup
import android.view.KeyboardShortcutInfo
import android.view.Menu
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
        // The volume keys set the music's volume, the score's when it plays.
        volumeControlStream = AudioManager.STREAM_MUSIC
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
     * keeps that permission if the app that sent it allows, so it can be reopened later: to read it, if only that. It
     * can be saved back to if the app gave permission to write it, for now or for good.
     */
    private fun receive(intent: Intent) {
        val uri = Received.uriOf(intent) ?: return
        val kept = DocumentFile.keepPermission(contentResolver, uri)
        val write = Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val canWrite = checkCallingOrSelfUriPermission(uri, write) == PackageManager.PERMISSION_GRANTED
        received = Received(uri, canSave = kept.write || canWrite, lasting = kept.read)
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
                KeyboardShortcutInfo(
                    "Play from the selection or the cursor, or stop playing",
                    KeyEvent.KEYCODE_SPACE,
                    0,
                ),
                KeyboardShortcutInfo("Play from the start", KeyEvent.KEYCODE_SPACE, KeyEvent.META_SHIFT_ON),
                KeyboardShortcutInfo("Make a triplet, or remove it", KeyEvent.KEYCODE_3, ctrl),
                KeyboardShortcutInfo("Slur to the next note, or extend the slur", KeyEvent.KEYCODE_S, 0),
                KeyboardShortcutInfo("Shorten the slur", KeyEvent.KEYCODE_S, KeyEvent.META_SHIFT_ON),
                KeyboardShortcutInfo("Add or remove a staccato", KeyEvent.KEYCODE_P, KeyEvent.META_SHIFT_ON),
                KeyboardShortcutInfo("Add or remove an accent", KeyEvent.KEYCODE_V, KeyEvent.META_SHIFT_ON),
                KeyboardShortcutInfo("Add or remove a fermata", KeyEvent.KEYCODE_H, KeyEvent.META_SHIFT_ON),
                KeyboardShortcutInfo("Crescendo hairpin", KeyEvent.KEYCODE_COMMA, KeyEvent.META_SHIFT_ON),
                KeyboardShortcutInfo("Diminuendo hairpin", KeyEvent.KEYCODE_PERIOD, KeyEvent.META_SHIFT_ON),
                KeyboardShortcutInfo(
                    "Articulations and fermatas",
                    KeyEvent.KEYCODE_A,
                    ctrl or KeyEvent.META_SHIFT_ON,
                ),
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
