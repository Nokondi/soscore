package org.soscore.app.editor

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import java.io.IOException
import org.soscore.app.files.ScoreFile

/**
 * A document from the system's file picker, saved to through its provider. Writing replaces its contents (`"wt"`);
 * a provider that can't do that throws, and the caller saves a copy elsewhere instead. One soscore may write only
 * while it's open, not [lasting], as from another app that gave no lasting permission, has no address to find it by
 * again, so it's not reopened or listed as recent.
 */
internal class DocumentFile(
    private val resolver: ContentResolver,
    private val uri: Uri,
    override val compressed: Boolean = false,
    private val lasting: Boolean = true,
) : ScoreFile {
    override fun name(): String = displayName(resolver, uri)

    override fun uri(): String? = uri.toString().takeIf { lasting }

    override fun write(bytes: ByteArray) {
        // Providers say they can't replace a file's contents in several ways: each is the same to the caller.
        val out = try {
            resolver.openOutputStream(uri, "wt")
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: UnsupportedOperationException) {
            null
        }
        (out ?: throw IOException("The provider can't replace this file's contents")).use { it.write(bytes) }
    }

    companion object {
        /** The document [uri], from opening it: compressed if its name says `.mxl`; found again later if [lasting]. */
        fun opened(resolver: ContentResolver, uri: Uri, lasting: Boolean = true): DocumentFile {
            val compressed = runCatching { displayName(resolver, uri) }.getOrNull()
                ?.endsWith(".mxl", ignoreCase = true) == true
            return DocumentFile(resolver, uri, compressed, lasting)
        }

        /**
         * Keeps soscore's permission to read and, if the provider gave it, write [uri] after the app is closed, so
         * the file can be reopened and saved back to. Says which it kept: a file kept to read only can still be
         * reopened and listed as recent, though saving it asks where.
         */
        fun keepPermission(resolver: ContentResolver, uri: Uri): KeptPermission {
            val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
            val write = Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            return try {
                resolver.takePersistableUriPermission(uri, read or write)
                KeptPermission(read = true, write = true)
            } catch (_: SecurityException) {
                // Not every provider offers lasting or write permission; reading for now is still fine.
                val reads = runCatching { resolver.takePersistableUriPermission(uri, read) }.isSuccess
                KeptPermission(read = reads, write = false)
            }
        }
    }
}

/**
 * The permission soscore kept to a file after it closes: to [read] it, so it can be reopened, and to [write] it, so it
 * can be saved back to.
 */
internal data class KeptPermission(val read: Boolean, val write: Boolean)

/**
 * Shows the system's picker to choose where to save the score while [request] asks for it: a new MusicXML file, or
 * a compressed one. The file chosen goes to [onChoose]; closing the picker, to [onCancel].
 */
@Composable
internal fun SaveAsPicker(request: SaveAsRequest?, onChoose: (DocumentFile) -> Unit, onCancel: () -> Unit) {
    val resolver = LocalContext.current.contentResolver
    val chosen by rememberUpdatedState(onChoose)
    val cancel by rememberUpdatedState(onCancel)
    val compressed = request?.compressed == true
    val handle: (Uri?) -> Unit = { uri ->
        if (uri == null) {
            cancel()
        } else {
            DocumentFile.keepPermission(resolver, uri)
            chosen(DocumentFile(resolver, uri, compressed))
        }
    }
    val plain = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(MUSICXML), handle)
    val zipped = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(MXL), handle)
    LaunchedEffect(request) {
        val r = request ?: return@LaunchedEffect
        if (r.compressed) zipped.launch(r.name) else plain.launch(r.name)
    }
}

/** MusicXML's media types: plain, and compressed. */
private const val MUSICXML = "application/vnd.recordare.musicxml+xml"
private const val MXL = "application/vnd.recordare.musicxml"
