package org.soscore.app.editor

import org.soscore.editing.Cursors
import org.soscore.editing.Ranges
import org.soscore.layout.ElementRef
import org.soscore.model.ElementId
import org.soscore.model.Score

/**
 * Where to play from: measure [measure] of the score (where it's first played, if it's repeated), [offset] ticks in;
 * and, to play a range alone, to the end of measure [until].
 */
data class PlayStart(val measure: Int, val offset: Int = 0, val until: Int? = null) {
    companion object {
        /** The start of the score. */
        val START = PlayStart(0)

        /**
         * Where Play and `Space` play from: in Add mode, the input cursor; in Edit mode, a selected range alone, or
         * the selected symbol; or else the start.
         */
        fun of(state: EditorUiState): PlayStart {
            if (state.mode == EditMode.ADD) return PlayStart(state.cursor.measure, state.cursor.tick)
            return state.selection.firstOrNull()?.let { at(state.score, it) } ?: START
        }

        /**
         * Where playing from [ref] starts: a range, alone, from its first measure to its last; a note or rest, from
         * it; a mark, from where it is; a clef, key, time signature or start barline, from its measure; an end
         * barline, from the measure after it. Null for what isn't in a measure, such as the title.
         */
        fun at(score: Score, ref: ElementRef): PlayStart? = when (ref) {
            is ElementRef.RangeRef -> Ranges.span(score, ref)?.let { PlayStart(it.first, until = it.last) }

            // A syllable from the note it's sung to.
            is ElementRef.NoteRef, is ElementRef.EventRef, is ElementRef.LyricRef -> Cursors.at(score, ref)?.let {
                PlayStart(it.measure, it.tick)
            }

            is ElementRef.AttributeRef -> measureOf(score, ref.measureId)?.let { PlayStart(it) }

            is ElementRef.EndingRef -> measureOf(score, ref.measureId)?.let { PlayStart(it) }

            is ElementRef.BarlineRef -> measureOf(score, ref.measureId)?.let { m ->
                PlayStart(if (ref.start) m else minOf(m + 1, score.parts.first().measures.lastIndex))
            }

            is ElementRef.DirectionRef -> directionAt(score, ref.directionId)

            else -> null
        }

        private fun measureOf(score: Score, id: ElementId): Int? =
            score.parts.firstNotNullOfOrNull { part -> part.measures.indexOfFirst { it.id == id }.takeIf { it >= 0 } }

        private fun directionAt(score: Score, id: ElementId): PlayStart? {
            for (part in score.parts) {
                part.measures.forEachIndexed { m, measure ->
                    measure.directions.firstOrNull { it.id == id }?.let { return PlayStart(m, it.offset) }
                }
            }
            return null
        }
    }
}
