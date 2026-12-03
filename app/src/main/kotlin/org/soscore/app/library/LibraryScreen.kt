package org.soscore.app.library

import android.graphics.BitmapFactory
import android.text.format.DateUtils
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The Library, soscore's home screen: New score and Open file (in the top bar, or in the middle while the list is
 * empty), and the scores opened or saved lately, most recent first, each with a picture of its first line, its name
 * and when it was last opened, in words. A recent file that can't be opened any more ([missing], with why) is offered
 * for taking off the list. `Ctrl+N` and `Ctrl+O` work here as in the editor.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    recent: List<RecentFile>,
    actions: LibraryActions,
    modifier: Modifier = Modifier,
    missing: Pair<RecentFile, String>? = null,
    onMissingClose: () -> Unit = {},
) {
    Scaffold(
        modifier = modifier.onPreviewKeyEvent { event ->
            val ctrl = event.type == KeyEventType.KeyDown && event.isCtrlPressed
            when {
                ctrl && event.key == Key.N -> actions.newScore()
                ctrl && event.key == Key.O -> actions.openFile()
                else -> return@onPreviewKeyEvent false
            }
            true
        },
        topBar = {
            TopAppBar(
                title = { Text("soscore", Modifier.semantics { heading() }) },
                // With no recent scores, the buttons are in the middle of the screen instead, so they're there once.
                actions = {
                    if (recent.isNotEmpty()) {
                        TextButton(onClick = actions.newScore) { Text("New score") }
                        TextButton(onClick = actions.openFile) { Text("Open…") }
                    }
                },
            )
        },
    ) { padding ->
        // Focused when the Library opens, so its shortcuts work at once; Tab goes on to its buttons and scores.
        val focus = remember { FocusRequester() }
        LaunchedEffect(Unit) { focus.requestFocus() }
        Box(Modifier.padding(padding).fillMaxSize().focusRequester(focus).focusable()) {
            if (recent.isEmpty()) Empty(actions) else Recent(recent, actions)
        }
    }
    missing?.let { (file, why) ->
        MissingDialog(file, why, {
            actions.remove(file)
            onMissingClose()
        }, onMissingClose)
    }
}

@Composable
private fun Empty(actions: LibraryActions, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "No recent scores yet",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            "Start a new score, or open a MusicXML file. Scores you open or save will be listed here.",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.padding(vertical = 12.dp),
        )
        Row {
            TextButton(onClick = actions.newScore) { Text("New score") }
            TextButton(onClick = actions.openFile) { Text("Open…") }
        }
    }
}

@Composable
private fun Recent(recent: List<RecentFile>, actions: LibraryActions, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize()) {
        Text(
            "Recent scores",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(start = 16.dp, top = 8.dp).semantics { heading() },
        )
        LazyVerticalGrid(
            columns = GridCells.Adaptive(CARD_WIDTH.dp),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(recent, key = { it.uri }) { file -> RecentCard(file, actions) }
        }
    }
}

/**
 * One recent file: a card that opens it, read as one item ("Sonata, Sonata.musicxml, opened 5 minutes ago"), outlined
 * boldly while it has keyboard focus, and a button below it that takes it off the list.
 */
@Composable
private fun RecentCard(file: RecentFile, actions: LibraryActions, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val shown = file.title.ifBlank { file.name }
    Column(modifier) {
        Card(
            onClick = { actions.open(file) },
            shape = shape,
            modifier = Modifier
                .fillMaxWidth()
                .onFocusChanged { focused = it.isFocused }
                .then(focusOutline(focused, shape)),
        ) {
            Thumbnail(file.thumbnail)
            Column(Modifier.padding(12.dp)) {
                Text(shown, style = MaterialTheme.typography.titleMedium, maxLines = 2)
                if (shown != file.name) Text(file.name, style = MaterialTheme.typography.bodyMedium)
                Text("Opened ${whenOpened(file.openedAt)}", style = MaterialTheme.typography.bodyMedium)
            }
        }
        TextButton(
            onClick = { actions.remove(file) },
            modifier = Modifier.semantics { contentDescription = "Remove $shown from the list" },
        ) { Text("Remove from list") }
    }
}

/** A picture of a score's first line, from [path], on white paper whatever the theme; decorative, as it's named. */
@Composable
private fun Thumbnail(path: String?, modifier: Modifier = Modifier) {
    val image by produceState<ImageBitmap?>(null, path) {
        value = path?.let { withContext(Dispatchers.IO) { BitmapFactory.decodeFile(it)?.asImageBitmap() } }
    }
    Box(modifier.fillMaxWidth().aspectRatio(THUMBNAIL_RATIO).background(Color.White)) {
        image?.let {
            Image(
                it,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** "just now", "5 minutes ago", "yesterday", "Nov 30": when a file was last opened, in words. */
internal fun whenOpened(at: Long, now: Long = System.currentTimeMillis()): String = if (now - at <
    DateUtils.MINUTE_IN_MILLIS
) {
    "just now"
} else {
    DateUtils.getRelativeTimeSpanString(at, now, DateUtils.MINUTE_IN_MILLIS).toString().replaceFirstChar {
        it.lowercase()
    }
}

/** Says a recent file can't be opened, and why, and offers to take it off the list. */
@Composable
private fun MissingDialog(file: RecentFile, why: String, onRemove: () -> Unit, onKeep: () -> Unit) {
    AlertDialog(
        onDismissRequest = onKeep,
        title = { Text("Couldn't open ${file.name}") },
        text = { Text("$why Take it off the list of recent scores?") },
        confirmButton = { TextButton(onClick = onRemove) { Text("Remove from list") } },
        dismissButton = { TextButton(onClick = onKeep) { Text("Keep it") } },
    )
}

/** Cards' smallest width, in dp: two or three across on a tablet, one on a phone. */
private const val CARD_WIDTH = 260
private const val FOCUS_WIDTH = 3

/** Thumbnails' width over their height: a page's top, down to its first line of music. */
private const val THUMBNAIL_RATIO = 2.2f

/** A bold outline while [focused], so keyboard focus is plain to see. */
@Composable
internal fun focusOutline(focused: Boolean, shape: RoundedCornerShape): Modifier =
    if (focused) Modifier.border(FOCUS_WIDTH.dp, MaterialTheme.colorScheme.primary, shape) else Modifier
