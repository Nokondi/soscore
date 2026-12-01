package org.soscore.layout

import org.soscore.layout.smufl.Bravura
import org.soscore.layout.smufl.Glyph
import org.soscore.model.Barline
import org.soscore.model.ElementId
import org.soscore.model.Measure
import org.soscore.model.NoteEvent
import org.soscore.model.Part
import org.soscore.model.Pitch
import org.soscore.model.Score

/** The pitches tied over from [before], the measure before, on staff [staff] of its part: its last event's. */
private fun tiedInto(before: Measure?, staff: Int): Set<Pitch> {
    val last = before?.staves?.getOrNull(staff)?.events?.lastOrNull()
    return (last as? NoteEvent)?.tiedPitches().orEmpty()
}

/** A staff of the score: staff [staffInPart] (0 at the top) of [part], the part at [partIndex]. */
internal class StaffInfo(val partIndex: Int, val part: Part, val staffInPart: Int)

/**
 * Everything about the score's layout that doesn't depend on where the lines break: its staves, top to bottom,
 * and every measure planned across all of them. Parts are expected to have the same number of measures; where
 * one has fewer, its staves are left empty from there on.
 */
internal class LayoutPlan(score: Score, private val options: LayoutOptions) {
    val parts: List<Part> = score.parts

    /** Every staff, top to bottom: each part's staves in turn. */
    val staves: List<StaffInfo> = parts.flatMapIndexed { p, part -> List(part.staves) { StaffInfo(p, part, it) } }

    val measureCount: Int = parts.maxOfOrNull { it.measures.size } ?: 0

    private val contexts: List<List<Context>> = staves.map { resolveContexts(it.part.measures, it.staffInPart) }

    val measures: List<MeasurePlan> = List(measureCount) { i ->
        MeasurePlanner.plan(
            i,
            staves.mapIndexed { s, info ->
                StaffInput(
                    measure(s, i),
                    info.staffInPart,
                    ctx(s, i),
                    tiedInto(
                        measure(
                            s,
                            i - 1,
                        ),
                        info.staffInPart,
                    ),
                )
            },
        )
    }

    private val notePlans: Map<ElementId, NoteEventPlan> = measures
        .flatMap { m -> m.columns.flatMap { c -> c.entries.mapNotNull { it.plan as? NoteEventPlan } } }
        .associateBy { it.event.id }

    /** Every tie on each staff, top to bottom. */
    val ties: List<List<Tie>> = staves.mapIndexed { s, info ->
        val events = (0 until measureCount).flatMap {
            measure(s, it)?.staves?.getOrNull(info.staffInPart)?.events.orEmpty()
        }
        Ties.find(events, notePlans)
    }

    /** The clef, key and time on staff [staff] at measure [measure], or null if its part has no such measure. */
    fun ctx(staff: Int, measure: Int): Context? = contexts[staff].getOrNull(measure)

    /** Measure [index] of staff [staff]'s part, or null if the part has no such measure. */
    fun measure(staff: Int, index: Int): Measure? = staves[staff].part.measures.getOrNull(index)

    /** The contexts of every staff that has measure [measure]. */
    fun contexts(measure: Int): List<Context> = staves.indices.mapNotNull { ctx(it, measure) }

    /** Width of the clefs, keys and times that start a line at measure [measure]. */
    fun prefixWidth(measure: Int): Float = AttributeColumns.atStart(0f, contexts(measure)).end

    /** Room at the end of measure [i] for a clef change in the next measure, on any staff. */
    fun clefChangesWidth(i: Int): Float = staves.indices.maxOfOrNull { clefChangeWidth(ctx(it, i + 1)) } ?: 0f

    fun naturalWidth(i: Int, firstInSystem: Boolean): Float = Engraving.MEASURE_PAD_LEFT +
        (if (firstInSystem) 0f else AttributeColumns.changes(0f, contexts(i)).end) +
        measures[i].eventsWidth +
        clefChangesWidth(i) +
        barlineRoom(i) +
        Engraving.MEASURE_PAD_RIGHT

    /**
     * The barline ending [part]'s measure [i], or null if the part has no such measure. A part's last measure ends
     * with a final barline unless the score gives it another kind.
     */
    fun endBarline(part: Part, i: Int): Barline? {
        val m = part.measures.getOrNull(i) ?: return null
        return if (m.endBarline == Barline.REGULAR && i == part.measures.lastIndex) Barline.FINAL else m.endBarline
    }

    /** Whether measure [i] starts a repeat in any part. */
    fun startsRepeat(i: Int): Boolean = parts.any { it.measures.getOrNull(i)?.startRepeat == true }

    /** Room measure [i] needs for its barline and any start-repeat sign, beyond plain barlines. */
    private fun barlineRoom(i: Int): Float =
        (parts.mapNotNull { endBarline(it, i) }.maxOfOrNull(Barlines::endRoom) ?: 0f) +
            if (startsRepeat(i)) Barlines.startRepeatRoom else 0f

    /** The top line of each staff, for a line of music whose first staff's top line is at [top]. */
    fun staffTops(top: Float): List<Float> {
        var y = top
        return staves.mapIndexed { i, s ->
            if (i > 0) {
                val samePart = staves[i - 1].partIndex == s.partIndex
                y += Staff.HEIGHT + if (samePart) options.staffGap else options.partGap
            }
            y
        }
    }

    /** Height of a line of music, from the top line of its first staff to the bottom line of its last. */
    val systemHeight: Float = staffTops(0f).lastOrNull()?.plus(Staff.HEIGHT) ?: Staff.HEIGHT

    /** How much a brace is scaled to join the two staves of a part: it is drawn one staff high. */
    val braceScale: Float = (2 * Staff.HEIGHT + options.staffGap) / Staff.HEIGHT

    /** Room left of a line for braces, if any part has two staves. */
    val braceSpace: Float = if (parts.any { it.staves > 1 }) {
        Bravura.metrics(Glyph.Brace).advance * braceScale + PartNames.BRACE_GAP
    } else {
        0f
    }

    /** How far a line is indented for part names (full on the first line, abbreviated after) and braces. */
    fun indent(firstLine: Boolean): Float = PartNames.width(parts.map { PartNames.label(it, firstLine) }) + braceSpace
}

/** Part names at the start of each line: in full on the first line, abbreviated on the others. */
internal object PartNames {
    /** Text size of part names, in staff spaces. */
    const val SIZE = 1.6f

    /** Gap between a brace and the barline it sits next to, and between a name and what follows it. */
    const val BRACE_GAP = 0.4f
    const val NAME_GAP = 1f

    /**
     * Average width of a character, as a fraction of the text size. The layout has no fonts to measure with, so
     * names get room for this much; serif fonts average about half the size.
     */
    private const val CHAR_WIDTH = 0.55f

    fun label(part: Part, firstLine: Boolean): String = (if (firstLine) part.name else part.abbreviation).trim()

    /** Room for the longest of [labels] and the gap after it, or none if there are no labels. */
    fun width(labels: List<String>): Float {
        val longest = labels.maxOfOrNull { it.length } ?: 0
        return if (longest == 0) 0f else longest * SIZE * CHAR_WIDTH + NAME_GAP
    }
}
