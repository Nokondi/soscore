package org.soscore.editing

import org.soscore.layout.AttributeKind
import org.soscore.layout.Descriptions
import org.soscore.layout.ElementRef
import org.soscore.layout.HairpinNames
import org.soscore.model.Barline
import org.soscore.model.Clef
import org.soscore.model.Direction
import org.soscore.model.DirectionContent
import org.soscore.model.ElementId
import org.soscore.model.IdSource
import org.soscore.model.KeySignature
import org.soscore.model.Measure
import org.soscore.model.Score
import org.soscore.model.TimeSignature

/**
 * Clefs, key and time signatures, barlines, and dynamics, text and tempo marks. In Add mode they go at the input
 * cursor, given as `at`; in Edit mode, with no `at`, they go where the selection is, and replace a selected mark of
 * their kind. Clefs, keys and time signatures go at the start of the measure, barlines at its end (or, from a cursor
 * at the start of a measure, at the end of the one before), and the other marks at the moment itself.
 */
object MarkEdits {
    /** Changes the clef from the measure on, on that staff. The notes keep their pitches. */
    fun clef(clef: Clef, at: InputCursor? = null): Edit = AtSpot("Change clef", at) { score, spot, _, _ ->
        setClef(score, spot.part, spot.staff, spot.measure, clef)
    }

    /** Changes the key signature from the measure on, in every part. The notes keep their pitches. */
    fun key(key: KeySignature, at: InputCursor? = null): Edit =
        AtSpot("Change key signature", at) { score, spot, _, _ ->
            setKey(score, spot.measure, key)
        }

    /** Changes the time signature from the measure on, in every part, rebarring the music up to the next one. */
    fun time(time: TimeSignature, at: InputCursor? = null): Edit =
        AtSpot("Change time signature", at) { score, spot, _, ids -> setTime(score, spot.measure, time, ids) }

    /** Puts [barline] at the end of the measure, in every part. */
    fun barline(barline: Barline, at: InputCursor? = null): Edit =
        AtSpot("Change barline", at) { score, spot, selection, _ ->
            val measure = if (selection == null && spot.tick == 0 &&
                spot.measure > 0
            ) {
                spot.measure - 1
            } else {
                spot.measure
            }
            setBarline(score, measure, barline)
        }

    /** Starts a repeated section at the measure, in every part. */
    fun startRepeat(at: InputCursor? = null): Edit = AtSpot("Start repeat", at) { score, spot, _, _ ->
        setStartRepeat(score, spot.measure, true)
    }

    /**
     * Adds a dynamic, text or tempo mark at that moment on that staff, replacing one of its kind already there. In
     * Edit mode, with a mark selected, it replaces that mark.
     */
    fun direction(content: DirectionContent, at: InputCursor? = null): Edit =
        AtSpot(nameOf(content), at) { score, spot, selection, ids ->
            val selected = selection?.let { score.selectedDirection(it) }
            if (selected != null) {
                replaceDirection(score, selected, content)
            } else {
                addDirection(score, spot, content, ids)
            }
        }

    /** Removes the selected mark: a clef, key or time change, a barline, or a dynamic, text or tempo mark. */
    val remove: Edit = Remove

    /** Whether [ref] is a mark [remove] takes away. */
    fun isMark(ref: ElementRef): Boolean =
        ref is ElementRef.AttributeRef || ref is ElementRef.BarlineRef || ref is ElementRef.DirectionRef ||
            ref is ElementRef.EndingRef

    /** The edits offered for a selected mark: removing it. */
    fun available(score: Score, selection: Set<ElementRef>): List<Edit> {
        val ref = selection.singleOrNull() ?: return emptyList()
        return if (isMark(ref) && Remove.removable(score, ref)) listOf(remove) else emptyList()
    }

    const val SELECT_A_PLACE = "Select a note, rest or mark first, to say where it goes."

    private fun nameOf(content: DirectionContent) = when (content) {
        is DirectionContent.Dynamic -> "Add dynamic"
        is DirectionContent.Text -> "Add text"
        is DirectionContent.Tempo -> "Add tempo mark"
        is DirectionContent.Hairpin -> "Add ${HairpinNames.of(content.crescendo)}"
        is DirectionContent.Pedal -> "Add pedal"
        is DirectionContent.ChordSymbol -> "Add chord symbol"
    }
}

/** Where a mark goes: staff [staff] of part [part], [tick] ticks into measure [measure]. */
internal data class Spot(val part: Int, val staff: Int, val measure: Int, val tick: Int)

/**
 * An edit made at a [Spot]: the cursor [at] in Add mode, or the first selected element in Edit mode. [make] is given
 * the spot, the selection in Edit mode (null in Add mode, where the spot is the cursor's), and where new IDs come
 * from.
 */
private class AtSpot(
    override val name: String,
    private val at: InputCursor?,
    private val make: (Score, Spot, Set<ElementRef>?, IdSource) -> EditResult,
) : Edit {
    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val spot = if (at != null) {
            Cursors.valid(score, at).let { Spot(it.part, it.staff, it.measure, it.tick) }
        } else {
            selection.firstNotNullOfOrNull { score.spotOf(it) } ?: return EditResult.Refused(MarkEdits.SELECT_A_PLACE)
        }
        return make(score, spot, if (at != null) null else selection, ids)
    }
}

/** The selected dynamic, text or tempo mark in [selection], or null. */
private fun Score.selectedDirection(selection: Set<ElementRef>): ElementId? = selection
    .firstNotNullOfOrNull { (it as? ElementRef.DirectionRef)?.directionId }
    ?.takeIf { findDirection(it) != null }

/** The part and index of the measure [id], or null. */
internal fun Score.measureIndex(id: ElementId): Pair<Int, Int>? {
    parts.forEachIndexed { p, part ->
        val m = part.measures.indexOfFirst { it.id == id }
        if (m >= 0) return p to m
    }
    return null
}

/** A direction, with where it is. */
internal class DirectionAt(val part: Int, val measure: Int, val direction: Direction)

internal fun Score.findDirection(id: ElementId): DirectionAt? {
    parts.forEachIndexed { p, part ->
        part.measures.forEachIndexed { m, measure ->
            measure.directions.firstOrNull { it.id == id }?.let { return DirectionAt(p, m, it) }
        }
    }
    return null
}

/** Where [ref] is, for a mark put by it, or null if it isn't in a measure. */
internal fun Score.spotOf(ref: ElementRef): Spot? = when (ref) {
    is ElementRef.NoteRef, is ElementRef.EventRef -> Cursors.at(this, ref)?.let {
        Spot(it.part, it.staff, it.measure, it.tick)
    }

    is ElementRef.AttributeRef -> measureIndex(ref.measureId)?.let { (p, m) -> Spot(p, ref.staff, m, 0) }

    is ElementRef.BarlineRef -> measureIndex(ref.measureId)?.let { (p, m) ->
        Spot(p, ref.staff, m, if (ref.start) 0 else capacity(p, m, ref.staff))
    }

    is ElementRef.EndingRef -> measureIndex(ref.measureId)?.let { (p, m) -> Spot(p, 0, m, 0) }

    is ElementRef.DirectionRef -> findDirection(ref.directionId)?.let {
        Spot(it.part, it.direction.staff, it.measure, it.direction.offset)
    }

    else -> null
}

/** Removes the selected mark; a first measure's clef, key and time can be changed, but not removed. */
private object Remove : Edit {
    override val name = "Remove"

    fun removable(score: Score, ref: ElementRef): Boolean = when (ref) {
        is ElementRef.AttributeRef -> score.measureIndex(ref.measureId)?.second.let { it != null && it > 0 }
        is ElementRef.BarlineRef, is ElementRef.DirectionRef, is ElementRef.EndingRef -> true
        else -> false
    }

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val ref = selection.firstOrNull { MarkEdits.isMark(it) } ?: return EditResult.Refused(SELECT_A_MARK)
        return when (ref) {
            is ElementRef.AttributeRef -> removeAttribute(score, ref, ids)
            is ElementRef.BarlineRef -> removeBarline(score, ref)
            is ElementRef.DirectionRef -> removeDirection(score, ref.directionId)
            is ElementRef.EndingRef -> EndingEdits.remove(score, ref)
            else -> EditResult.Refused(SELECT_A_MARK)
        }
    }

    private fun removeAttribute(score: Score, ref: ElementRef.AttributeRef, ids: IdSource): EditResult {
        val (part, m) = score.measureIndex(ref.measureId) ?: return EditResult.Refused(SELECT_A_MARK)
        if (m == 0) return EditResult.Refused("The first measure's ${kind(ref.kind)} can be changed, but not removed.")
        return when (ref.kind) {
            AttributeKind.CLEF -> {
                val edited = score.withMeasure(part, m) { it.withClef(null, ref.staff) }
                done(edited, null, "Removed the clef change")
            }

            AttributeKind.KEY -> done(score.withMeasure(m) { it.copy(key = null) }, null, "Removed the key change")

            AttributeKind.TIME -> setTime(score, m, null, ids)
        }
    }

    private fun removeBarline(score: Score, ref: ElementRef.BarlineRef): EditResult {
        val (_, m) = score.measureIndex(ref.measureId) ?: return EditResult.Refused(SELECT_A_MARK)
        return if (ref.start) setStartRepeat(score, m, false) else setBarline(score, m, Barline.REGULAR)
    }

    private fun removeDirection(score: Score, id: ElementId): EditResult {
        val at = score.findDirection(id) ?: return EditResult.Refused(SELECT_A_MARK)
        val edited = score.withMeasure(at.part, at.measure) { m ->
            m.copy(directions = m.directions.filter { it.id != id })
        }
        return done(edited, null, "Removed ${Descriptions.direction(at.direction.content)}")
    }

    private fun kind(kind: AttributeKind) = when (kind) {
        AttributeKind.CLEF -> "clef"
        AttributeKind.KEY -> "key signature"
        AttributeKind.TIME -> "time signature"
    }

    private const val SELECT_A_MARK = "Select a clef, key or time change, barline, or mark first."
}
