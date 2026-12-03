package org.soscore.app.files

import java.io.IOException
import java.io.InputStream
import org.soscore.editing.MeasureCheck
import org.soscore.editing.MeasureProblem
import org.soscore.layout.ScoreLayout
import org.soscore.layout.ScoreLayouter
import org.soscore.model.Score
import org.soscore.musicxml.MusicXmlException
import org.soscore.musicxml.MusicXmlReader

/** What came of opening a file. */
sealed interface OpenResult {
    /** The file named [name] was read and laid out. [warnings] says, in plain words, what was left out. */
    data class Opened(
        val name: String,
        val score: Score,
        val layout: ScoreLayout,
        val warnings: List<String>,
        /** Measures too short or too long for their time signature, checked off the main thread with the rest. */
        val problems: List<MeasureProblem> = emptyList(),
        /** Where saving writes the score back to, or null if it can't be written back, as for a new score. */
        val file: ScoreFile? = null,
        /**
         * Where the file is, to find it again after the app is closed, or null if it can't be: whether or not it can
         * be written back to.
         */
        val source: String? = null,
    ) : OpenResult

    /** The file named [name] couldn't be opened, for the reason in [message], in plain words. */
    data class Failed(val name: String, val message: String) : OpenResult
}

/**
 * A file the user chose: its name as they know it, and its contents. Both can come from a document provider, which
 * may be slow or fail, so they are only asked for by [ScoreOpener.open], off the main thread.
 */
interface PickedFile {
    /** The file's name, such as "Sonata.musicxml". */
    fun name(): String

    /** The file's contents, which the caller closes. */
    fun open(): InputStream

    /** The same file, to save back to, or null if it can't be written. */
    fun writable(): ScoreFile? = null

    /** Where the file is, to find it again after the app is closed, or null if it can't be found again. */
    fun uri(): String? = null
}

/**
 * Opens a MusicXML file (plain or compressed; the reader works out which) and lays it out. Runs on whichever
 * thread calls it, so callers keep it off the main thread.
 */
class ScoreOpener(private val layouter: () -> ScoreLayouter = ScoreLayouter().let { one -> { one } }) {

    /**
     * Gets [file]'s name, then reads it. A name the provider can't give doesn't stop the file opening: it is called
     * "the file" instead.
     */
    fun open(file: PickedFile): OpenResult {
        @Suppress("TooGenericExceptionCaught") // Providers can fail in any way; the name is only for showing.
        val name = try {
            file.name()
        } catch (_: RuntimeException) {
            UNNAMED
        }
        val opened = open(name, file::open)
        return if (opened is OpenResult.Opened) opened.copy(file = file.writable(), source = file.uri()) else opened
    }

    /** Reads the file named [name] from [input], which this closes. */
    @Suppress("TooGenericExceptionCaught") // See the last catch.
    fun open(name: String, input: () -> InputStream): OpenResult = try {
        val result = input().use { MusicXmlReader().read(it) }
        OpenResult.Opened(
            name,
            result.score,
            layouter().layout(result.score),
            result.warnings.map { it.message },
            MeasureCheck.problems(result.score),
        )
    } catch (e: MusicXmlException) {
        OpenResult.Failed(name, e.message ?: UNREADABLE)
    } catch (_: IOException) {
        // The system's message is technical; the user only needs to know it couldn't be read.
        OpenResult.Failed(name, "The file couldn't be read. It may have been moved or deleted.")
    } catch (e: RuntimeException) {
        // A file the reader accepted but soscore can't lay out is a bug to fix, not the user's to solve: the app
        // stays open and says so, rather than closing.
        OpenResult.Failed(name, "$UNREADABLE (${e.javaClass.simpleName})")
    }

    private companion object {
        const val UNREADABLE = "soscore couldn't read this file."
        const val UNNAMED = "the file"
    }
}
