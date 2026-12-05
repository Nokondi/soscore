package org.soscore.editing

import org.soscore.layout.ElementRef
import org.soscore.model.Direction
import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.IdSource
import org.soscore.model.NoteEvent
import org.soscore.model.RestEvent
import org.soscore.model.Score

/**
 * Measures copied from a range: one row per staff, top to bottom, each the music of the copied measures laid end to
 * end with the dynamics, text and tempo marks on that staff. Ties out of the last measure are left behind, as they
 * tie to nothing copied.
 */
class Clip internal constructor(internal val rows: List<ClipRow>) {
    /** How many measures were copied. */
    val measures: Int get() = rows.firstOrNull()?.measures ?: 0

    /** How many staves were copied. */
    val staves: Int get() = rows.size
}

/** One staff of a [Clip]: its [pieces], [ticks] long in all, its marks at ticks from its start, over [measures]. */
internal class ClipRow(
    val pieces: List<Piece>,
    val ticks: Int,
    val marks: List<Pair<Int, Direction>>,
    val measures: Int,
)

object Clipboard {
    /** The selected range's measures, or null if no range is selected. */
    fun copy(score: Score, selection: Set<ElementRef>): Clip? {
        val range = selection.firstOrNull() as? ElementRef.RangeRef ?: return null
        val span = Ranges.span(score, range) ?: return null
        val staves = score.allStaves()
        return Clip(span.staves.map { g -> score.row(staves[g].first, staves[g].second, span) })
    }

    /**
     * Pastes [clip] at the selected measure, or the start of the selected range, on its staff and the ones below:
     * it replaces the music and marks there, as many measures as it fills, and measures are added at the end if it
     * runs past it. The pasted measures are selected.
     */
    fun paste(clip: Clip): Edit = PasteMeasures(clip)
}

private fun Score.row(part: Int, staff: Int, span: Span): ClipRow {
    var start = 0
    val pieces = mutableListOf<Piece>()
    val marks = mutableListOf<Pair<Int, Direction>>()
    for (m in span.measures) {
        val cap = capacity(part, m, staff)
        val here = pieces(part, staff, m, m + 1)
        pieces += here
        val short = cap - here.sumOf { it.ticks }
        if (short > 0) pieces += Gap(short)
        parts[part].measures[m].directions.filter { it.staff == staff }.forEach { marks += (start + it.offset) to it }
        start += maxOf(cap, here.sumOf { it.ticks })
    }
    // A tie out of the last copied note would tie to nothing.
    val lastNote = pieces.indexOfLast { it.hasNotes }
    when (val piece = pieces.getOrNull(lastNote)) {
        is Fixed -> pieces[lastNote] = Fixed(piece.event.untied(), piece.ticks)

        is Bundle -> {
            val last = piece.events.indexOfLast { it is NoteEvent }
            pieces[lastNote] = Bundle(piece.events.mapIndexed { i, e -> if (i == last) e.untied() else e })
        }

        else -> Unit
    }
    return ClipRow(pieces, start, marks, span.last - span.first + 1)
}

private class PasteMeasures(private val clip: Clip) : Edit {
    override val name = "Paste"

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val span = Ranges.spanOf(score, selection) ?: return EditResult.Refused(MeasureEdits.SELECT_MEASURES)
        val staves = score.allStaves()
        val rows = clip.rows.take(staves.size - span.top)
        var result = score
        var lastMeasure = span.first
        try {
            rows.forEachIndexed { i, row ->
                val (part, staff) = staves[span.top + i]
                val (pasted, end) = result.pasted(part, staff, span.first, row, ids)
                result = pasted
                lastMeasure = maxOf(lastMeasure, end)
            }
        } catch (e: UnwritableLength) {
            return EditResult.Refused(e.message.orEmpty())
        }
        val left = clip.rows.size - rows.size
        val range = Ranges.range(result, span.first, lastMeasure, span.top, span.top + rows.size - 1)
        val words = if (clip.measures == 1) "1 measure" else "${clip.measures} measures"
        val leftOut = if (left > 0) ". $left ${if (left == 1) "staff" else "staves"} didn't fit below" else ""
        return EditResult.Done(result, Ranges.selection(result, range), "Pasted $words$leftOut")
    }
}

/**
 * This score with [row] pasted on staff [staff] of part [part] from measure [from], and the last measure it reaches.
 * All of the copy goes in, its rests too: if it runs past the end, empty measures are added first, enough to hold
 * it. The marks already on that staff in those measures go, and the note before loses its ties into them.
 */
private fun Score.pasted(part: Int, staff: Int, from: Int, row: ClipRow, ids: IdSource): Pair<Score, Int> {
    val score = withRoomFor(part, staff, from, row.ticks, ids)
    var until = from
    var room = 0
    while (room < row.ticks) room += score.capacity(part, until++, staff)
    val pieces = fresh(row.pieces, ids).toMutableList()
    if (room > row.ticks) pieces += Gap(room - row.ticks)
    val poured = score.untiedBefore(part, staff, from).rebalanced(part, staff, from, pieces, ids, until)
    val last = until - 1
    return poured.score.withMarks(part, staff, from..last, row.marks, ids) to last
}

/**
 * This score with empty measures added at the end of every part, if staff [staff] of part [part] hasn't [ticks]
 * ticks of room from measure [from] to the end: each as long as the last measure's time signature makes it.
 */
private fun Score.withRoomFor(part: Int, staff: Int, from: Int, ticks: Int, ids: IdSource): Score {
    val size = parts[part].measures.size
    val room = (from until size).sumOf { capacity(part, it, staff) }
    if (room >= ticks) return this
    val measure = timeAt(part, size - 1).measureTicks
    val count = (ticks - room + measure - 1) / measure
    return copy(parts = parts.map { it.withMeasuresAdded(count, ids) })
}

/**
 * A copy of [pieces] with new IDs, so a pasted copy never shares them with what it was copied from. A slur within the
 * copy runs between the copied notes; one reaching past it is left out.
 */
private fun fresh(pieces: List<Piece>, ids: IdSource): List<Piece> {
    val renamed = HashMap<ElementId, ElementId>()
    fun copy(e: Event): Event = when (e) {
        is NoteEvent -> e.copy(id = ids.next().also { renamed[e.id] = it })
        is RestEvent -> RestEvent(ids.next(), e.duration)
    }
    val copied = pieces.map { piece ->
        when (piece) {
            is Bundle -> Bundle(piece.events.map(::copy))

            is Fixed -> if ((piece.event as? RestEvent)?.fullMeasure ==
                true
            ) {
                Gap(piece.ticks)
            } else {
                Fixed(copy(piece.event), piece.ticks)
            }

            is Gap -> piece
        }
    }
    fun slurred(e: Event): Event = if (e is NoteEvent) e.copy(slurTo = e.slurTo?.let(renamed::get)) else e
    return copied.map { piece ->
        when (piece) {
            is Bundle -> Bundle(piece.events.map(::slurred))
            is Fixed -> Fixed(slurred(piece.event), piece.ticks)
            is Gap -> piece
        }
    }
}

/** This score with the last event before measure [m] on that staff tied to nothing, as what follows is replaced. */
private fun Score.untiedBefore(part: Int, staff: Int, m: Int): Score {
    if (m == 0) return this
    val measure = parts[part].measures[m - 1]
    val last = measure.staves[staff].events.lastOrNull() as? NoteEvent ?: return this
    if (last.notes.none { it.tiedToNext }) return this
    val fixed = last.copy(notes = last.notes.map { it.copy(tiedToNext = false) })
    return replacingEvents(mapOf(last.id to fixed))
}

/** This score with staff [staff]'s marks in [measures] replaced by [marks], placed by ticks from their start. */
private fun Score.withMarks(
    part: Int,
    staff: Int,
    measures: IntRange,
    marks: List<Pair<Int, Direction>>,
    ids: IdSource,
): Score {
    val starts = measures.runningFold(0) { t, m -> t + capacity(part, m, staff) }
    val placed = marks.mapNotNull { (tick, d) ->
        val i = (0 until measures.count()).lastOrNull { starts[it] <= tick } ?: return@mapNotNull null
        measures.first + i to d.copy(id = ids.next(), offset = tick - starts[i], staff = staff)
    }
    return copy(
        parts = parts.mapIndexed { p, x ->
            if (p != part) {
                x
            } else {
                x.copy(
                    measures = x.measures.mapIndexed { m, measure ->
                        if (m !in measures) {
                            measure
                        } else {
                            val kept = measure.directions.filter { it.staff != staff }
                            measure.copy(
                                directions = (
                                    kept + placed.filter {
                                        it.first == m
                                    }.map { it.second }
                                    ).sortedBy { it.offset },
                            )
                        }
                    },
                )
            }
        },
    )
}
