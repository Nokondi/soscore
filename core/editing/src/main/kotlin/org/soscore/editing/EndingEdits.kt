package org.soscore.editing

import org.soscore.layout.ElementRef
import org.soscore.layout.EndingNames
import org.soscore.model.Barline
import org.soscore.model.Ending
import org.soscore.model.EndingBracket
import org.soscore.model.Endings
import org.soscore.model.IdSource
import org.soscore.model.Score

/**
 * First, second and later endings, set on measures of every part alike, as repeats are. In Add mode they go on the
 * cursor's measure; in Edit mode on the selected range's measures, or the selected note's, rest's or mark's.
 */
object EndingEdits {
    /**
     * Makes the measures an ending for the times through in [numbers], replacing any ending they were in. A first
     * ending is given an end repeat at its end, if it hasn't one, as it's played and then the music goes back. Joined
     * on to the same ending before or after it, it's one bracket, with an end repeat only at the end of it: one where
     * they join moves there.
     */
    fun ending(numbers: List<Int>, at: InputCursor? = null): Edit = SetEnding(Ending(numbers), at)

    /** Takes away the ending [ref] is. */
    internal fun remove(score: Score, ref: ElementRef.EndingRef): EditResult {
        val (_, m) = score.measureIndex(ref.measureId) ?: return EditResult.Refused(NO_ENDING)
        val bracket = Endings.of(score.parts.first().measures).firstOrNull { it.first == m }
            ?: return EditResult.Refused(NO_ENDING)
        var edited = score
        for (i in bracket.first..bracket.last) edited = edited.withMeasure(i) { it.copy(ending = null) }
        return done(edited, null, "Removed the ${EndingNames.of(bracket.ending)}")
    }

    private const val NO_ENDING = "Select an ending first."
}

private class SetEnding(private val ending: Ending, private val at: InputCursor?) : Edit {
    override val name = "Add ${EndingNames.of(ending)}"

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val measures = when {
            at != null -> Cursors.valid(score, at).measure.let { it..it }
            selection.firstOrNull() is ElementRef.RangeRef -> Ranges.spanOf(score, selection)?.measures
            else -> selection.firstNotNullOfOrNull { score.spotOf(it) }?.measure?.let { it..it }
        } ?: return EditResult.Refused(MarkEdits.SELECT_A_PLACE)
        val first = score.parts.first().measures
        if (measures.all { first.getOrNull(it)?.ending == ending }) {
            return EditResult.Refused("It's a ${EndingNames.of(ending)} already.")
        }
        var edited = score
        for (i in measures) edited = edited.withMeasure(i) { it.copy(ending = ending) }
        // The bracket it's in, which runs on from the same ending just before it, or on into one just after.
        val bracket = Endings.of(edited.parts.first().measures).first { measures.first in it.first..it.last }
        val (repeated, repeat) = edited.withEndRepeat(bracket, joint = measures.first - 1)
        val ref = ElementRef.EndingRef(first[bracket.first].id)
        val what = "Added a ${EndingNames.of(ending)}" + if (repeat) ", with an end repeat" else ""
        return done(repeated, ref, what)
    }

    /**
     * This score with [bracket]'s end repeat where it goes, and whether one was added: a first ending's, at its end. If
     * it's joined on to the same ending before it, which ends at [joint] with an end repeat, that one would go back
     * from partway through, so it moves to the end.
     */
    private fun Score.withEndRepeat(bracket: EndingBracket, joint: Int): Pair<Score, Boolean> {
        val measures = parts.first().measures
        val moved = joint >= bracket.first && measures[joint].endBarline == Barline.REPEAT_END
        val unjoined = if (moved) withMeasure(joint) { it.copy(endBarline = Barline.REGULAR) } else this
        val repeat = (ending.numbers.first() == 1 || moved) && measures[bracket.last].endBarline != Barline.REPEAT_END
        val repeated = if (repeat) {
            unjoined.withMeasure(bracket.last) {
                it.copy(endBarline = Barline.REPEAT_END)
            }
        } else {
            unjoined
        }
        return repeated to repeat
    }
}
