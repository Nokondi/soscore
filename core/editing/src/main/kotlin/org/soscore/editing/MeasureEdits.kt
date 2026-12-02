package org.soscore.editing

import org.soscore.layout.Descriptions
import org.soscore.layout.ElementRef
import org.soscore.model.Barline
import org.soscore.model.Duration
import org.soscore.model.IdSource
import org.soscore.model.Measure
import org.soscore.model.NoteEvent
import org.soscore.model.Part
import org.soscore.model.RestEvent
import org.soscore.model.Score
import org.soscore.model.StaffMeasure

/**
 * Inserting, adding, deleting and clearing whole measures, in every part. They act on the selected measures: a
 * range's, or the measure of the selected symbol; in Add mode, on the input cursor's measure, given as `at`.
 */
object MeasureEdits {
    /**
     * Inserts empty measures before the selected ones, as many as are selected, or one before the cursor's measure.
     * They have the time signature in force there, and measure rests on every staff.
     */
    fun insert(at: InputCursor? = null): Edit = Insert(at)

    /** Adds an empty measure at the end of the score. A final barline moves to the new last measure. */
    val append: Edit = Append

    /**
     * Deletes the selected measures from every part. Clef, key and time changes in them carry over to the measure
     * after, so the music after them doesn't change.
     */
    fun delete(at: InputCursor? = null): Edit = Delete(at)

    /** Clears a selected range: its music becomes rests, and its dynamics, text and tempo marks go. */
    val clear: Edit = Clear

    const val SELECT_MEASURES = "Select a measure, or a note or rest in one, first."
}

/** The measures an edit acts on: the cursor's, a range's, or the selected symbol's; and on which staves. */
internal fun targetSpan(score: Score, selection: Set<ElementRef>, at: InputCursor?): Span? = if (at != null) {
    val c = Cursors.valid(score, at)
    val g = score.allStaves().indexOf(c.part to c.staff)
    Span(c.measure, c.measure, g, g)
} else {
    Ranges.spanOf(score, selection)
}

/** "measure 3" or "measures 3 to 5", numbered as printed. */
internal fun Score.measureWords(span: IntRange): String {
    val part = parts.first()
    val first = Descriptions.measureNumber(part, span.first)
    val last = Descriptions.measureNumber(part, span.last)
    return if (first == last) "measure $first" else "measures $first to $last"
}

/** An empty measure for [part]: a measure rest on every staff. */
internal fun emptyMeasure(part: Part, ids: IdSource): Measure = Measure(
    ids.next(),
    List(part.staves) { StaffMeasure(listOf(RestEvent(ids.next(), Duration.WHOLE, fullMeasure = true))) },
)

/** The range of measures [measures] on every staff, selected. */
private fun Score.wholeRange(measures: IntRange): Set<ElementRef> =
    Ranges.selection(this, Ranges.range(this, measures.first, measures.last, 0, allStaves().lastIndex))

private class Insert(private val at: InputCursor?) : Edit {
    override val name = "Insert measures"

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val span = targetSpan(score, selection, at) ?: return EditResult.Refused(MeasureEdits.SELECT_MEASURES)
        val m = span.first
        val count = span.last - span.first + 1
        if (m == 0 && score.parts.first().measures.first().pickup) {
            return EditResult.Refused("Measures can't go before the pickup. Select the measure after it.")
        }
        val parts = score.parts.map { part ->
            val added = List(count) { emptyMeasure(part, ids) }
            val measures = part.measures.toMutableList()
            if (m == 0) {
                // The new first measure takes the clef, key and time that start the score.
                val first = measures[0]
                added[0].let { new ->
                    val clefs = first.staves.map { it.clef }
                    val start = new.copy(
                        key = first.key,
                        time = first.time,
                        staves = new.staves.mapIndexed { s, staff -> staff.copy(clef = clefs[s]) },
                    )
                    measures[0] =
                        first.copy(key = null, time = null, staves = first.staves.map { it.copy(clef = null) })
                    return@map part.copy(measures = listOf(start) + added.drop(1) + measures)
                }
            }
            measures.addAll(m, added)
            part.copy(measures = measures)
        }
        val edited = score.copy(parts = parts)
        val inserted = m until m + count
        val words = if (count == 1) "a measure" else "$count measures"
        val cursor = at?.let { Cursors.valid(edited, it.copy(measure = m, tick = 0)) }
        return EditResult.Done(edited, edited.wholeRange(inserted), "Inserted $words", cursor)
    }
}

private object Append : Edit {
    override val name = "Add a measure"

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val edited = score.copy(parts = score.parts.map { it.withMeasuresAdded(1, ids) })
        val last = edited.parts.first().measures.lastIndex
        return EditResult.Done(edited, edited.wholeRange(last..last), "Added a measure at the end")
    }
}

private class Delete(private val at: InputCursor?) : Edit {
    override val name = "Delete measures"

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val span = targetSpan(score, selection, at) ?: return EditResult.Refused(MeasureEdits.SELECT_MEASURES)
        val (a, b) = span.first to span.last
        val last = score.parts.first().measures.lastIndex
        if (a == 0 && b == last) return EditResult.Refused("A score needs at least one measure, so they can't all go.")
        val words = score.measureWords(a..b)
        val parts = score.parts.mapIndexed { p, part -> score.withoutMeasures(p, part, a, b) }
        val edited = score.copy(parts = parts)
        val cursor = at?.let {
            Cursors.valid(edited, it.copy(measure = minOf(a, edited.parts[it.part].measures.lastIndex), tick = 0))
        }
        return EditResult.Done(edited, emptySet(), "Deleted $words", cursor)
    }
}

/**
 * Part [p] ([part]) without measures [a] to [b]: the measure after them keeps the clef, key and time that were in
 * force, the measure before them loses its ties into them, and a last measure's barline moves to the new last.
 */
private fun Score.withoutMeasures(p: Int, part: Part, a: Int, b: Int): Part {
    val measures = part.measures
    val kept = (measures.take(a) + measures.drop(b + 1)).toMutableList()
    val next = measures.getOrNull(b + 1)
    if (next != null) {
        val keyBefore = if (a > 0) keyAt(p, a - 1) else null
        val timeBefore = if (a > 0) timeAt(p, a - 1) else null
        val key = next.key ?: keyAt(p, b).takeIf { it != keyBefore }
        val time = next.time ?: timeAt(p, b).takeIf { it != timeBefore }
        val staves = next.staves.mapIndexed { s, staff ->
            val before = if (a > 0) clefAt(p, s, a - 1) else null
            staff.copy(clef = staff.clef ?: clefAt(p, s, b).takeIf { it != before })
        }
        kept[a] = next.copy(key = key, time = time, staves = staves)
    }
    if (a > 0) {
        val before = kept[a - 1]
        val untied = before.staves.map { staff ->
            val lastEvent = staff.events.lastOrNull() as? NoteEvent ?: return@map staff
            val fixed = lastEvent.copy(notes = lastEvent.notes.map { it.copy(tiedToNext = false) })
            staff.copy(events = staff.events.dropLast(1) + fixed)
        }
        val barline = if (next == null && measures.last().endBarline != Barline.REGULAR) {
            measures.last().endBarline
        } else {
            before.endBarline
        }
        kept[a - 1] = before.copy(staves = untied, endBarline = barline)
    }
    return part.copy(measures = kept)
}

private object Clear : Edit {
    override val name = "Clear"

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val range = selection.firstOrNull() as? ElementRef.RangeRef
        val span = range?.let { Ranges.span(score, it) } ?: return EditResult.Refused("Select a range first.")
        var result = score
        val staves = score.allStaves()
        for (g in span.staves) {
            val (part, staff) = staves[g]
            val ticks = span.measures.sumOf { result.capacity(part, it, staff) }
            result = try {
                result.rebalanced(part, staff, span.first, listOf(Gap(ticks)), ids, until = span.last + 1).score
            } catch (e: UnwritableLength) {
                return EditResult.Refused(e.message.orEmpty())
            }
            result = result.copy(
                parts = result.parts.mapIndexed { p, x ->
                    if (p != part) {
                        x
                    } else {
                        x.copy(
                            measures = x.measures.mapIndexed { m, measure ->
                                if (m !in
                                    span.measures
                                ) {
                                    measure
                                } else {
                                    measure.copy(
                                        directions = measure.directions.filter {
                                            it.staff !=
                                                staff
                                        },
                                    )
                                }
                            },
                        )
                    }
                },
            )
        }
        return EditResult.Done(result, selection, "Cleared ${score.measureWords(span.measures)}")
    }
}
