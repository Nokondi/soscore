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

/** soscore's two screens. */
private enum class Screen { LIBRARY, EDITOR }

/**
 * soscore: the Library, then the editor, and Back from the editor to the Library. It starts on the Library, or in the
 * editor if there's a draft of unsaved changes to recover. When Android brings it back after closing it, it comes
 * back to the screen it was on, reopening the file that was open.
 */
@Composable
fun SoscoreApp(modifier: Modifier = Modifier, viewModel: EditorViewModel = viewModel()) {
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
        if (screen == null) screen = if (draft) Screen.EDITOR else Screen.LIBRARY
    }
    when (screen) {
        Screen.EDITOR -> EditorScreen(modifier, onClose = { screen = Screen.LIBRARY })

        Screen.LIBRARY -> {
            val recent by recents.all.collectAsState(initial = emptyList())
            var missing by remember { mutableStateOf<Pair<RecentFile, String>?>(null) }
            val toEditor = { screen = Screen.EDITOR }
            val openFile = rememberOpenFile { file ->
                viewModel.open(file)
                toEditor()
            }
            val actions = remember(viewModel, recents, openFile) {
                libraryActions(viewModel, recents, Library(context, scope, openFile, toEditor) { missing = it })
            }
            LibraryScreen(recent, actions, modifier, missing) { missing = null }
        }

        // Only for the moment before it's known which screen to start on.
        null -> Surface(modifier.fillMaxSize()) {}
    }
}

/** What the Library needs from the app: where it is, a scope for its work, the file picker, and the editor. */
private class Library(
    val context: Context,
    val scope: CoroutineScope,
    val openFile: () -> Unit,
    val toEditor: () -> Unit,
    val missing: (Pair<RecentFile, String>) -> Unit,
)

/** The Library's buttons: new scores and files opened in [viewModel], and [recents] taken off the list. */
private fun libraryActions(viewModel: EditorViewModel, recents: RecentFiles, library: Library) = LibraryActions(
    newScore = {
        viewModel.documents.newScore()
        library.toEditor()
    },
    openFile = library.openFile,
    open = { file ->
        val pick = DocumentPick(library.context.contentResolver, Uri.parse(file.uri))
        val failed = { result: OpenResult.Failed -> library.missing(file to result.message) }
        viewModel.documents.openRecent(pick, onOpened = library.toEditor, onFailed = failed)
    },
    remove = { file -> library.scope.launch { recents.remove(file) } },
)
