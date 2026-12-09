package org.soscore.app.editor

import org.soscore.layout.ElementRef
import org.soscore.layout.ScoreDescriber
import org.soscore.layout.ScoreLayout
import org.soscore.model.ElementId
import org.soscore.model.NoteEvent
import org.soscore.model.Score

/**
 * "Read the verse" (`Ctrl+Shift+L`): a verse's words, from the word of the selected syllable, or of a selected note's
 * first verse, to the end of its line of music, joined as words ("Verse 1: Gloria in excelsis Deo"), for
 * proof-reading a verse at speaking speed. Only the words are read: no hyphens, extenders or other symbols.
 */
internal object VerseReading {
    const val NONE = "No lyrics here. Select a syllable, or a note with lyrics, to read its verse."

    /** What's said for the selection [selection] of [score], laid out as [layout]. */
    fun of(score: Score, layout: ScoreLayout, selection: Set<ElementRef>, describer: ScoreDescriber): String {
        val (eventId, verse) = when (val ref = selection.firstOrNull()) {
            is ElementRef.LyricRef -> ref.eventId to ref.verse
            is ElementRef.NoteRef -> firstVerse(score, ref.eventId) ?: return NONE
            is ElementRef.EventRef -> firstVerse(score, ref.eventId) ?: return NONE
            else -> return NONE
        }
        val words = describer.verses.read(eventId, verse) { lineEnd(score, layout, it) } ?: return NONE
        return "Verse $verse: $words"
    }

    /** Whether [ref] has a verse to read: a syllable, or a note or chord with lyrics. */
    fun canRead(score: Score, ref: ElementRef): Boolean = when (ref) {
        is ElementRef.LyricRef -> true
        is ElementRef.NoteRef -> firstVerse(score, ref.eventId) != null
        is ElementRef.EventRef -> firstVerse(score, ref.eventId) != null
        else -> false
    }

    private fun firstVerse(score: Score, id: ElementId): Pair<ElementId, Int>? {
        val event = score.parts.asSequence().flatMap { it.measures }.flatMap { it.staves }.flatMap { it.events }
            .firstOrNull { it.id == id } as? NoteEvent
        return event?.lyrics?.firstOrNull()?.let { id to it.verse }
    }

    /** The last measure on the line of music measure [index] is on, by its index; [index] itself if it isn't drawn. */
    private fun lineEnd(score: Score, layout: ScoreLayout, index: Int): Int {
        val ids = score.parts.first().measures.map { it.id }
        val id = ids.getOrNull(index) ?: return index
        val line = layout.pages.asSequence().flatMap { it.systems }.firstOrNull { system ->
            system.measures.any { it.measureId == id }
        } ?: return index
        return ids.indexOf(line.measures.last().measureId).takeIf { it >= 0 } ?: index
    }
}
