package org.soscore.editing

import org.soscore.layout.Descriptions
import org.soscore.layout.ElementRef
import org.soscore.layout.HairpinNames
import org.soscore.layout.ScoreDescriber
import org.soscore.model.Direction
import org.soscore.model.DirectionContent
import org.soscore.model.ElementId
import org.soscore.model.IdSource
import org.soscore.model.MeasureTimes
import org.soscore.model.Score

/**
 * Crescendo and diminuendo hairpins. Each runs from a moment on a staff to a later one, in the score's time
 * ([MeasureTimes]); lengthened and shortened a note at a time, to where the next or last note or rest on its staff
 * starts, or the end of the score.
 */
object HairpinEdits {
    /**
     * What `<` (a [crescendo]) and `>` do in Edit mode: on a selected note or rest, add a hairpin from it to the next;
     * on a selected hairpin of that kind, lengthen it a note, and on one of the other kind, change it to this kind; on
     * a range, add one across it on each staff.
     */
    fun key(crescendo: Boolean, score: Score, selection: Set<ElementRef>): Edit {
        val selected = selectedHairpin(score, selection)
        return when {
            selection.firstOrNull() is ElementRef.RangeRef -> RangeHairpins(crescendo)
            selected == null -> add(crescendo)
            selected.crescendo == crescendo -> lengthen
            else -> kind(crescendo)
        }
    }

    /** Adds a hairpin from the selected note or rest to the next on its staff, and selects it. */
    fun add(crescendo: Boolean): Edit = HairpinAdd(crescendo)

    /** Adds a hairpin from the Add-mode cursor where it was, [from], to where it is now, [to], on [from]'s staff. */
    fun between(crescendo: Boolean, from: InputCursor, to: InputCursor): Edit = HairpinBetween(crescendo, from, to)

    /** Makes the selected hairpin end where the next note or rest after its end starts, or at the end of the score. */
    val lengthen: Edit = lengthen("hairpin")

    /** Makes the selected hairpin end where the last note or rest before its end starts, but not at its start. */
    val shorten: Edit = shorten("hairpin")

    /** Lengthening the selected hairpin or pedal, called [what], a note at a time. */
    internal fun lengthen(what: String): Edit = HairpinChange("Lengthen $what", "Lengthened") { score, at, lasting ->
        val end = at.tick + lasting.length
        val next = moments(score, at.part, at.staff).firstOrNull { it > end }
            ?: return@HairpinChange EditResult.Refused("It runs to the end of the score already.")
        // A pedal runs up to the next on its staff, not over it: one pedal is down at a time.
        val clash = lasting is DirectionContent.Pedal &&
            PedalEdits.overlaps(score, at.part, at.staff, at.tick until next, except = at.id)
        if (clash) EditResult.Refused(PedalEdits.REACHES_NEXT) else lasting.lasting(next - at.tick)
    }

    /** Shortening the selected hairpin or pedal, called [what], a note at a time. */
    internal fun shorten(what: String): Edit = HairpinChange("Shorten $what", "Shortened") { score, at, lasting ->
        val end = at.tick + lasting.length
        val before = moments(score, at.part, at.staff).lastOrNull { it > at.tick && it < end }
            ?: return@HairpinChange EditResult.Refused(SHORTEST)
        lasting.lasting(before - at.tick)
    }

    /** Changes the selected hairpin to a crescendo, or a diminuendo. */
    fun kind(crescendo: Boolean): Edit =
        HairpinChange("Change to ${HairpinNames.of(crescendo)}", "Changed") { _, _, lasting ->
            val hairpin = lasting as? DirectionContent.Hairpin
            if (hairpin == null || hairpin.crescendo == crescendo) {
                EditResult.Refused("It's a ${HairpinNames.of(crescendo)} already.")
            } else {
                hairpin.copy(crescendo = crescendo)
            }
        }

    /** The edits offered for a selected hairpin: lengthening, shortening, and changing its kind. */
    fun available(score: Score, selection: Set<ElementRef>): List<Edit> {
        val hairpin = selectedHairpin(score, selection.singleOrNull()?.let(::setOf).orEmpty()) ?: return emptyList()
        return listOf(lengthen, shorten, kind(!hairpin.crescendo))
    }

    /** The selected hairpin, if one is. */
    fun selectedHairpin(score: Score, selection: Set<ElementRef>): DirectionContent.Hairpin? = selection
        .firstNotNullOfOrNull { (it as? ElementRef.DirectionRef)?.directionId }
        ?.let { score.findDirection(it)?.direction?.content as? DirectionContent.Hairpin }

    internal const val SHORTEST = "It ends at the next note already, as short as it goes. Delete removes it."
}

/** The moments a hairpin on staff [staff] of [part] can end at: where each note or rest starts, and the score's end. */
internal fun moments(score: Score, part: Int, staff: Int): List<Int> {
    val starts = MeasureTimes.starts(score)
    val events = score.parts[part].measures.flatMapIndexed { m, measure ->
        var t = starts[m]
        measure.staves[staff].events.map { e -> t.also { t += e.duration.ticks } }
    }
    return (events + starts.last()).distinct().sorted()
}

/** A hairpin's place: its part and staff, its measure, and its moment in the score's time. */
private class HairpinAt(val part: Int, val staff: Int, val measure: Int, val tick: Int, val id: ElementId)

/** [score] with a new hairpin [content] on [spot], selected, said as it's described: "Added. crescendo hairpin, …". */
private fun added(score: Score, spot: Spot, content: DirectionContent.Hairpin, ids: IdSource): EditResult.Done {
    val direction = Direction(ids.next(), spot.tick, content, spot.staff)
    val edited = score.withMeasure(spot.part, spot.measure) { m ->
        m.copy(directions = (m.directions + direction).sortedBy { it.offset })
    }
    return EditResult.Done(edited, setOf(ElementRef.DirectionRef(direction.id)), "Added")
}

/** See [HairpinEdits.add]. */
private class HairpinAdd(private val crescendo: Boolean) : Edit {
    override val name = "Add ${HairpinNames.of(crescendo)}"

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val ref = selection.firstOrNull { it is ElementRef.NoteRef || it is ElementRef.EventRef }
        val spot = ref?.let { score.spotOf(it) } ?: return EditResult.Refused(LengthEdits.SELECT_A_NOTE_OR_REST)
        val start = MeasureTimes.starts(score)[spot.measure] + spot.tick
        val end = moments(score, spot.part, spot.staff).firstOrNull { it > start }
            ?: return EditResult.Refused("There's nothing after it to end a hairpin on.")
        return added(score, spot, DirectionContent.Hairpin(crescendo, end - start), ids)
    }
}

/** See [HairpinEdits.between]. */
private class HairpinBetween(
    private val crescendo: Boolean,
    private val from: InputCursor,
    private val to: InputCursor,
) : Edit {
    override val name = "Add ${HairpinNames.of(crescendo)}"

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val a = Cursors.valid(score, from)
        val b = Cursors.valid(score, to)
        val starts = MeasureTimes.starts(score)
        val start = starts[a.measure] + a.tick
        val end = starts[b.measure] + b.tick
        if (end <= start) return EditResult.Refused(NOT_PAST)
        val done = added(
            score,
            Spot(a.part, a.staff, a.measure, a.tick),
            DirectionContent.Hairpin(
                crescendo,
                end - start,
            ),
            ids,
        )
        // In Add mode the note just entered stays selected; the hairpin is said in full.
        val words = ScoreDescriber(done.score).describe(done.selection.single())
        return EditResult.Done(done.score, selection, "Added $words")
    }

    private companion object {
        const val NOT_PAST = "Move the cursor on past where the hairpin starts, then end it there."
    }
}

/** Changes the selected hairpin by [change], given where it is, or refuses as [change] says; [done] is said. */
private class HairpinChange(
    override val name: String,
    private val done: String,
    private val change: (Score, HairpinAt, DirectionContent.Lasting) -> Any,
) : Edit {
    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val id = selection.firstNotNullOfOrNull { (it as? ElementRef.DirectionRef)?.directionId }
        val found = id?.let { score.findDirection(it) }
        val hairpin = found?.direction?.content as? DirectionContent.Lasting
            ?: return EditResult.Refused("Select a hairpin or pedal first.")
        val start = MeasureTimes.starts(score)[found.measure] + found.direction.offset
        val at = HairpinAt(found.part, found.direction.staff, found.measure, start, found.direction.id)
        return when (val changed = change(score, at, hairpin)) {
            is EditResult -> changed

            is DirectionContent.Lasting -> EditResult.Done(
                score.withMeasure(found.part, found.measure) { m ->
                    m.copy(directions = m.directions.map { if (it.id == id) it.copy(content = changed) else it })
                },
                selection,
                done,
            )

            else -> error("A hairpin or pedal change gives one, or a refusal")
        }
    }
}

/** A hairpin across the selected range on each of its staves, from its first measure's start to its last's end. */
private class RangeHairpins(private val crescendo: Boolean) : Edit {
    override val name = "Add ${HairpinNames.of(crescendo)}s"

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val span = Ranges.spanOf(score, selection) ?: return EditResult.Refused(MeasureEdits.SELECT_MEASURES)
        val starts = MeasureTimes.starts(score)
        val length = starts[span.last + 1] - starts[span.first]
        var edited = score
        val staves = score.allStaves().subList(span.top, span.bottom + 1)
        for ((part, staff) in staves) {
            val direction = Direction(ids.next(), 0, DirectionContent.Hairpin(crescendo, length), staff)
            edited = edited.withMeasure(part, span.first) { m ->
                m.copy(directions = (m.directions + direction).sortedBy { it.offset })
            }
        }
        val what = HairpinNames.of(crescendo)
        val done = if (staves.size == 1) "Added a $what" else "Added ${staves.size} ${what}s"
        return EditResult.Done(edited, selection, done)
    }
}
