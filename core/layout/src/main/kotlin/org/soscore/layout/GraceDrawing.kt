package org.soscore.layout

import org.soscore.layout.smufl.Bravura
import org.soscore.layout.smufl.Glyph
import org.soscore.model.Grace
import org.soscore.model.NoteValue

/** A grace note (or grace chord) as planned: its staff positions, and the accidental each note shows, if any. */
internal class GracePlan(val grace: Grace, val steps: List<Int>, val accidentals: List<Int?>)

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

    /** The room [grace] takes: its accidental, if any of its notes has one, and its head. */
    fun width(grace: GracePlan): Float =
        (if (grace.accidentals.any { it != null }) accidentalWidth else 0f) + headWidth + GAP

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
}

/**
 * Draws [plan]'s grace notes from [left], small, stems up (Gould): a single one with a flag, a group beamed; an
 * acciaccatura's stem slashed. Each note is a symbol of its own ([ElementRef.GraceRef]), tapped and read before its
 * note, from the first grace note and its lowest note.
 */
internal fun StaffDrawer.graces(plan: NoteEventPlan, left: Float) {
    if (plan.graces.isEmpty()) return
    val id = plan.event.id
    var x = left
    val stems = mutableListOf<Triple<Float, Float, ElementRef>>()
    plan.graces.forEachIndexed { i, g ->
        val accidentals = g.accidentals.any { it != null }
        val headX = x + if (accidentals) GraceRoom.accidentalWidth else 0f
        val head = NotationRules.noteheadGlyph(g.grace.value)
        g.steps.indices.sortedBy { g.steps[it] }.forEach { k ->
            val ref = ElementRef.GraceRef(id, i, k)
            val step = g.steps[k]
            var box = glyph(head, headX, y(step), ref, hit = false, scale = GraceRoom.SCALE).bounds
            g.accidentals[k]?.let { alter ->
                val a = NotationRules.accidentalGlyph(alter)
                val m = Bravura.metrics(a)
                val ax = headX - Engraving.ACCIDENTAL_GAP * GraceRoom.SCALE - (m.width + m.bBoxSW.x) * GraceRoom.SCALE
                box = box.union(glyph(a, ax, y(step), ref, hit = false, scale = GraceRoom.SCALE).bounds)
            }
            val ext = defaults.legerLineExtension * GraceRoom.SCALE
            for (s in Staff.ledgerLines(step)) {
                line(headX - ext, y(s), headX + GraceRoom.headWidth + ext, y(s), defaults.legerLineThickness, ref)
            }
            hits += HitTarget(ref, box.inflate(Engraving.NOTE_HIT_SLOP))
        }
        if (g.grace.value != NoteValue.WHOLE) {
            val stemX = headX + GraceRoom.headWidth - defaults.stemThickness * GraceRoom.SCALE / 2
            stems += Triple(stemX, y(g.steps.min()), ElementRef.GraceRef(id, i, 0))
            stems.last().let { (sx, bottom, ref) -> stemTop(sx, bottom, y(g.steps.max()) - GraceMetrics.STEM, ref) }
        }
        x += GraceRoom.width(g)
    }
    flagsOrBeams(plan, stems)
}

/** A grace note's stem at [x], from its lowest note at [bottom] up to [top]. */
private fun StaffDrawer.stemTop(x: Float, bottom: Float, top: Float, owner: ElementRef) =
    line(x, bottom, x, top, defaults.stemThickness * GraceRoom.SCALE, owner)

/** Flags on a single grace note, or beams joining a group's [stems], and an acciaccatura's slash. */
private fun StaffDrawer.flagsOrBeams(plan: NoteEventPlan, stems: List<Triple<Float, Float, ElementRef>>) {
    if (stems.isEmpty()) return
    val first = plan.graces.first().grace
    val beams = BEAMS[first.value] ?: 0
    val tops = plan.graces.mapIndexed { i, g -> y(g.steps.max()) - GraceMetrics.STEM }
    if (stems.size == 1) {
        val (x, _, owner) = stems.single()
        NotationRules.flagGlyph(first.value, stemUp = true)?.let {
            glyph(it, x, tops.first(), owner, hit = false, scale = GraceRoom.SCALE)
        }
    } else if (beams > 0) {
        // The beam level with the highest stem's top, each stem reaching it.
        val top = tops.min()
        stems.forEachIndexed { i, (x, _, owner) ->
            line(x, tops[i], x, top, defaults.stemThickness * GraceRoom.SCALE, owner)
        }
        repeat(beams) { b ->
            val y = top + GraceMetrics.BEAM / 2 + b * (GraceMetrics.BEAM + GraceMetrics.BEAM_GAP)
            line(stems.first().first, y, stems.last().first, y, GraceMetrics.BEAM, stems.first().third)
        }
    }
    if (first.slashed) {
        val (x, _, owner) = stems.first()
        val top = if (stems.size > 1) tops.min() else tops.first()
        line(
            x - GraceMetrics.SLASH_LEFT,
            top + GraceMetrics.SLASH_LOW,
            x + GraceMetrics.SLASH_RIGHT,
            top + GraceMetrics.SLASH_HIGH,
            GraceMetrics.SLASH_THICKNESS,
            owner,
        )
    }
}

/** How many beams a group of grace notes of each value has. */
private val BEAMS = mapOf(NoteValue.EIGHTH to 1, NoteValue.SIXTEENTH to 2, NoteValue.THIRTY_SECOND to 3)
