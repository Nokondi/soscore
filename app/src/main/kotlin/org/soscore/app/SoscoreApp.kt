package org.soscore.app

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.soscore.app.editor.DocumentPick
import org.soscore.app.editor.EditorScreen
import org.soscore.app.editor.EditorViewModel
import org.soscore.app.editor.RecentRecorder
import org.soscore.app.editor.rememberOpenFile
import org.soscore.app.files.DocumentStore
import org.soscore.app.files.OpenResult
import org.soscore.app.library.LibraryActions
import org.soscore.app.library.LibraryScreen
import org.soscore.app.library.RecentFile
import org.soscore.app.library.RecentFiles
import org.soscore.app.newscore.NewScoreDialog
import org.soscore.app.playback.AndroidMidiPlayer

/** soscore's two screens. */
private enum class Screen { LIBRARY, EDITOR }

/**
 * soscore: the Library, then the editor, and Back from the editor to the Library. It starts on the Library, or in the
 * editor if there's a draft of unsaved changes to recover. When Android brings it back after closing it, it comes
 * back to the screen it was on, reopening the file that was open. A file another app asks it to open, [received],
 * opens in the editor; [onReceive] says it's been taken.
 */
// The editor is given the app's own view model, the one that opens files, starts scores and recovers drafts, not one of
// its own: the screen-level composables share it, rather than hoisting all its state.
@Suppress("ViewModelForwarding", "ktlint:compose:vm-forwarding-check")
@Composable
fun SoscoreApp(
    modifier: Modifier = Modifier,
    received: Received? = null,
    onReceive: () -> Unit = {},
    viewModel: EditorViewModel = viewModel(),
) {
    val context = LocalContext.current
    val store = remember(context) { DocumentStore(File(context.filesDir, "documents")) }
    val recents = remember(context) { RecentFiles.of(context) }
    // Null until it's known whether there's a draft to recover; then kept when Android closes and reopens the app.
    var screen by rememberSaveable { mutableStateOf<Screen?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) {
        val resolver = context.contentResolver
        val returning = screen == Screen.EDITOR
        val draft = withContext(Dispatchers.IO) { store.draft() != null }
        viewModel.drafts.attach(
            store,
            reopen = { DocumentPick(resolver, Uri.parse(it)) },
            recents = RecentRecorder(recents::record),
            reopenLast = returning,
        )
        viewModel.playback.attach(AndroidMidiPlayer(context))
        if (screen == null) screen = if (draft) Screen.EDITOR else Screen.LIBRARY
    }
    // A file from another app opens in the editor, asking first whether to save unsaved changes.
    val taken by rememberUpdatedState(onReceive)
    LaunchedEffect(received) {
        val file = received ?: return@LaunchedEffect
        viewModel.documents.receive(DocumentPick(context.contentResolver, file.uri, file.canSave, file.lasting))
        screen = Screen.EDITOR
        taken()
    }
    when (screen) {
        Screen.EDITOR -> EditorScreen(modifier, viewModel, onClose = { screen = Screen.LIBRARY })

        Screen.LIBRARY -> {
            val recent by recents.all.collectAsState(initial = emptyList())
            var missing by remember { mutableStateOf<Pair<RecentFile, String>?>(null) }
            var choosing by rememberSaveable { mutableStateOf(false) }
            val toEditor = { screen = Screen.EDITOR }
            val openFile = rememberOpenFile { file ->
                viewModel.open(file)
                toEditor()
            }
            val actions = remember(viewModel, recents, openFile) {
                val library =
                    Library(context, scope, openFile, toEditor, newScore = { choosing = true }) { missing = it }
                libraryActions(viewModel, recents, library)
            }
            LibraryScreen(recent, actions, modifier, missing) { missing = null }
            if (choosing) {
                NewScoreDialog(
                    onCreate = { new ->
                        choosing = false
                        viewModel.starting.create(new)
                        toEditor()
                    },
                    onCancel = { choosing = false },
                )
            }
        }

        // Only for the moment before it's known which screen to start on.
        null -> Surface(modifier.fillMaxSize()) {}
    }
}

/**
 * What the Library needs from the app: where it is, a scope for its work, the file picker, the editor, and the New
 * Score form.
 */
private class Library(
    val context: Context,
    val scope: CoroutineScope,
    val openFile: () -> Unit,
    val toEditor: () -> Unit,
    val newScore: () -> Unit,
    val missing: (Pair<RecentFile, String>) -> Unit,
)

/** The Library's buttons: the New Score form, files opened in [viewModel], and [recents] taken off the list. */
private fun libraryActions(viewModel: EditorViewModel, recents: RecentFiles, library: Library) = LibraryActions(
    newScore = library.newScore,
    openFile = library.openFile,
    open = { file ->
        val pick = DocumentPick(library.context.contentResolver, Uri.parse(file.uri))
        val failed = { result: OpenResult.Failed -> library.missing(file to result.message) }
        viewModel.documents.openRecent(pick, onOpened = library.toEditor, onFailed = failed)
    },
    remove = { file -> library.scope.launch { recents.remove(file) } },
)
