package org.soscore.app.files

import java.io.ByteArrayOutputStream
import java.io.IOException
import org.soscore.model.Score
import org.soscore.musicxml.MusicXmlWriter

/**
 * A file a score can be saved to: its name as the user knows it, whether it's compressed MusicXML (`.mxl`), and how
 * to replace its contents. Its provider may be slow or fail, so it's only written by [ScoreSaver], off the main
 * thread.
 */
interface ScoreFile {
    /** The file's name, such as "Sonata.musicxml". */
    fun name(): String

    /** Whether the file is compressed MusicXML (`.mxl`) rather than plain. */
    val compressed: Boolean

    /** Where the file is, to find it again after the app is closed, or null if it can't be found again. */
    fun uri(): String? = null

    /**
     * Replaces the file's contents with [bytes]. Throws [IOException] if the provider can't write it, or can't
     * replace a file's contents (some cloud providers can only make new ones).
     */
    fun write(bytes: ByteArray)
}

/** What came of saving a file. */
sealed interface SaveResult {
    /** The score was saved as [name]. */
    data class Saved(val name: String) : SaveResult

    /** The file named [name] couldn't be written, for the reason in [message], in plain words. */
    data class Failed(val name: String, val message: String) : SaveResult
}

/**
 * Saves scores as MusicXML. The whole file is made in memory before the file is touched, so a score that can't be
 * written leaves the file as it was, and the provider is then given it in one go. Runs on whichever thread calls
 * it, so callers keep it off the main thread.
 */
class ScoreSaver(private val writer: MusicXmlWriter = MusicXmlWriter()) {
    /** The score as a file's contents: compressed MusicXML if [compressed], plain if not. */
    fun bytes(score: Score, compressed: Boolean): ByteArray {
        val out = ByteArrayOutputStream()
        if (compressed) writer.writeCompressed(score, out) else writer.write(score, out)
        return out.toByteArray()
    }

    /** Saves [score] to [file]. */
    fun save(score: Score, file: ScoreFile): SaveResult {
        val name = runCatching { file.name() }.getOrDefault(UNNAMED)
        return try {
            file.write(bytes(score, file.compressed))
            SaveResult.Saved(name)
        } catch (_: IOException) {
            SaveResult.Failed(name, "The file couldn't be written. Save a copy somewhere else instead.")
        } catch (_: SecurityException) {
            SaveResult.Failed(name, "soscore isn't allowed to change this file. Save a copy somewhere else instead.")
        }
    }

    private companion object {
        const val UNNAMED = "the file"
    }
}
