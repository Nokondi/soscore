package org.soscore.layout

import org.soscore.layout.smufl.Bravura
import org.soscore.layout.smufl.Glyph
import org.soscore.model.Grace
import org.soscore.model.NoteValue

/**
 * A grace note (or grace chord) as planned: its staff positions, and the accidental each note shows, if any. As in
 * any chord, notes a second apart are [displaced] to the right of the stem (it's always up), and the accidentals
 * are stacked in [columns] so that close ones don't collide.
 */
internal class GracePlan(val grace: Grace, val steps: List<Int>, val accidentals: List<Int?>) {
    val displaced: List<Boolean> = displacedSeconds(steps, headsUpward = true)
    val columns: List<Int?> = accidentalColumns(steps.mapIndexed { i, s -> s.takeIf { accidentals[i] != null } })
}

/** The room grace notes take, in staff spaces: they're drawn at [SCALE] of the usual size. */
internal object GraceRoom {
    /** How big grace notes are, against the usual size. */
    const val SCALE = 0.6f

    /** Room after each grace note, and between the last and the note. */
    const val GAP = 0.25f
    const val AFTER = 0.4f

    val headWidth: Float = Bravura.metrics(Glyph.NoteheadBlack).width * SCALE

    /** Room for one accidental, beside a grace note. */
    val accidentalWidth: Float = Engraving.ACCIDENTAL_COLUMN_WIDTH * SCALE

    /** The room [grace] takes: its columns of accidentals, if any, and its heads, two across if any are displaced. */
    fun width(grace: GracePlan): Float =
        columnCount(grace.columns) * accidentalWidth + headWidth * (if (grace.displaced.any { it }) 2 else 1) + GAP

    /** The room [graces] take, left of their note: nothing if there are none. */
    fun width(graces: List<GracePlan>): Float = if (graces.isEmpty()) {
        0f
    } else {
        graces.sumOf { width(it).toDouble() }.toFloat() +
            AFTER
    }
}

/** Shapes of grace notes, in staff spaces. */
private object GraceMetrics {
    /** Stem length above the highest note of a grace note. */
    const val STEM = 2.2f

    /** A beam's thickness and the gap between beams, for a group. */
    const val BEAM = 0.3f
    const val BEAM_GAP = 0.2f

    /** An acciaccatura's slash: from left of the stem, below, to right of it, above. */
    const val SLASH_LEFT = 0.4f
    const val SLASH_RIGHT = 0.5f
    const val SLASH_LOW = 1.2f
    const val SLASH_HIGH = 0.4f
    const val SLASH_THICKNESS = 0.1f

    /** How long a short beam is, on a stem with more beams than those either side. */
    const val STUB = 0.6f
}

/**
 * Draws [plan]'s grace notes from [left], small, stems up (Gould): eighths and shorter next to each other beamed, each
 * with as many beams as its value has, and one alone with its flag; an acciaccatura's stem slashed. Each note is a
 * symbol of its own ([ElementRef.GraceRef]), tapped and read before its note, from the first grace note and its
 * lowest note.
 */
internal fun StaffDrawer.graces(plan: NoteEventPlan, left: Float) {
    if (plan.graces.isEmpty()) return
    val id = plan.event.id
    var x = left
    val stems = mutableListOf<GraceStem>()
    plan.graces.forEachIndexed { i, g ->
        // The heads' column: right of the accidentals' columns; a displaced head goes right of it, past the stem.
        val headX = x + columnCount(g.columns) * GraceRoom.accidentalWidth
        val head = NotationRules.noteheadGlyph(g.grace.value)
        g.steps.indices.sortedBy {
            g.steps[it]
        }.forEach { k -> graceNote(g, k, headX, head, ElementRef.GraceRef(id, i, k)) }
        if (g.grace.value != NoteValue.WHOLE) {
            val stemX = headX + GraceRoom.headWidth - defaults.stemThickness * GraceRoom.SCALE / 2
            val stem =
                GraceStem(i, stemX, y(g.steps.max()) - GraceMetrics.STEM, g.grace.value, ElementRef.GraceRef(id, i, 0))
            stemTop(stem.x, y(g.steps.min()), stem.top, stem.owner)
            stems += stem
        }
        x += GraceRoom.width(g)
    }
    flagsOrBeams(plan, stems)
}

/**
 * Draws note [k] of [g], [ref]: its [head] in the column at [column] (or right of it, if displaced), its accidental
 * in its own column left of [column], and any ledger lines.
 */
private fun StaffDrawer.graceNote(g: GracePlan, k: Int, column: Float, head: Glyph, ref: ElementRef) {
    val step = g.steps[k]
    val headX = if (g.displaced[k]) column + GraceRoom.headWidth else column
    var box = glyph(head, headX, y(step), ref, hit = false, scale = GraceRoom.SCALE).bounds
    g.accidentals[k]?.let { alter ->
        val a = NotationRules.accidentalGlyph(alter)
        val m = Bravura.metrics(a)
        val ax = column - Engraving.ACCIDENTAL_GAP * GraceRoom.SCALE - (g.columns[k] ?: 0) * GraceRoom.accidentalWidth -
            (m.width + m.bBoxSW.x) * GraceRoom.SCALE
        box = box.union(glyph(a, ax, y(step), ref, hit = false, scale = GraceRoom.SCALE).bounds)
    }
    val ext = defaults.legerLineExtension * GraceRoom.SCALE
    for (s in Staff.ledgerLines(step)) {
        line(headX - ext, y(s), headX + GraceRoom.headWidth + ext, y(s), defaults.legerLineThickness, ref)
    }
    hits += HitTarget(ref, box.inflate(Engraving.NOTE_HIT_SLOP))
}

/** A grace note's stem at [x],from its lowest note at [bottom] up to [top]. */
private fun StaffDrawer.stemTop(x: Float, bottom: Float, top: Float, owner: ElementRef) =
    line(x, bottom, x, top, defaults.stemThickness * GraceRoom.SCALE, owner)

/** The stem of grace note [index]: at [x], up to [top], for a note of [value], owned by its first note. */
private class GraceStem(val index: Int, val x: Float, val top: Float, val value: NoteValue, val owner: ElementRef) {
    /** How many beams or flags it has: none for a quarter or longer. */
    val beams: Int get() = BEAMS[value] ?: 0
}

/**
 * Flags or beams on [stems]: each run of eighths and shorter beamed, and any other stem alone, flagged if its value
 * has one; then an acciaccatura's slash, across the first grace note's stem.
 */
private fun StaffDrawer.flagsOrBeams(plan: NoteEventPlan, stems: List<GraceStem>) {
    if (stems.isEmpty()) return
    val runs = mutableListOf<MutableList<GraceStem>>()
    for (stem in stems) {
        val last = runs.lastOrNull()
        if (stem.beams > 0 && last != null && last.last().beams > 0) last += stem else runs += mutableListOf(stem)
    }
    var slashTop = stems.first().top
    for (run in runs) {
        if (run.size == 1) {
            val stem = run.single()
            NotationRules.flagGlyph(stem.value, stemUp = true)?.let {
                glyph(it, stem.x, stem.top, stem.owner, hit = false, scale = GraceRoom.SCALE)
            }
        } else {
            val top = beamed(run)
            if (run.first() === stems.first()) slashTop = top
        }
    }
    val first = stems.first()
    if (first.index == 0 && plan.graces.first().grace.slashed) {
        line(
            first.x - GraceMetrics.SLASH_LEFT,
            slashTop + GraceMetrics.SLASH_LOW,
            first.x + GraceMetrics.SLASH_RIGHT,
            slashTop + GraceMetrics.SLASH_HIGH,
            GraceMetrics.SLASH_THICKNESS,
            first.owner,
        )
    }
}

/**
 * Beams [run], level with its highest stem's top, each stem reaching it: at each level, a beam across the stems
 * with that many beams or more, or a short one on a stem that has more than those either side, pointing into the
 * group. Returns the beam's top.
 */
private fun StaffDrawer.beamed(run: List<GraceStem>): Float {
    val top = run.minOf { it.top }
    for (stem in run.filter { it.top > top }) {
        line(stem.x, stem.top, stem.x, top, defaults.stemThickness * GraceRoom.SCALE, stem.owner)
    }
    for (level in 0 until run.maxOf { it.beams }) {
        val y = top + GraceMetrics.BEAM / 2 + level * (GraceMetrics.BEAM + GraceMetrics.BEAM_GAP)
        for (span in spansAt(run, level)) {
            val from = run[span.first]
            val to = if (span.first == span.last) {
                // Alone at this level: a short beam, back from the last stem, and on from any other.
                from.x + if (span.first == run.lastIndex) -GraceMetrics.STUB else GraceMetrics.STUB
            } else {
                run[span.last].x
            }
            line(minOf(from.x, to), y, maxOf(from.x, to), y, GraceMetrics.BEAM, from.owner)
        }
    }
    return top
}

/** The stretches of [run]'s stems, by index, that have more than [level] beams. */
private fun spansAt(run: List<GraceStem>, level: Int): List<IntRange> {
    val spans = mutableListOf<IntRange>()
    var start = -1
    for (j in 0..run.size) {
        val on = j < run.size && run[j].beams > level
        if (on && start < 0) start = j
        if (!on && start >= 0) {
            spans += start until j
            start = -1
        }
    }
    return spans
}

/** How many beams a grace note of each value has. */
private val BEAMS = mapOf(NoteValue.EIGHTH to 1, NoteValue.SIXTEENTH to 2, NoteValue.THIRTY_SECOND to 3)
