package org.soscore.layout

import kotlin.math.sign
import org.soscore.model.Glide
import org.soscore.model.GlideSpan

/** Shapes of glides, in staff spaces. */
private object GlideMetrics {
    /** Gap between a glide's ends and the notes it joins. */
    const val GAP = 0.25f

    /** A glissando's wavy line: how far it waves to each side, how long a wave is, and how thick it is. */
    const val AMPLITUDE = 0.15f
    const val WAVELENGTH = 0.6f
    const val WAVY_THICKNESS = 0.12f

    /** A slide's straight line. */
    const val STRAIGHT_THICKNESS = 0.16f

    /** How far a glide running to the end of a line, or from the start of the next, rises or falls on it. */
    const val ACROSS_BREAK = 1f

    /** The shortest line worth drawing. */
    const val SHORTEST = 0.3f
}

/**
 * Draws [glides], the glissandos and slides on this staff that this line shows some of, once its notes are drawn: a
 * line from just right of each note (past its dots) to just left of the next (and its accidentals), a chord's from
 * each note to the next chord's, from the lowest up; wavy for a glissando, straight for a slide. One starting or
 * ending on another line runs to [lineEnd] or from [lineStart], rising or falling a space the way it goes.
 */
internal fun StaffDrawer.glides(glides: List<GlideLayout>, lineStart: Float, lineEnd: Float) {
    for (glide in glides) {
        for ((a, b) in glide.span.pairs) glideLine(glide.span, a, b, lineStart, lineEnd)
    }
}

/** The line of [span] from its note [a] to the next chord's note [b], or the part of it this line shows. */
private fun StaffDrawer.glideLine(span: GlideSpan, a: Int, b: Int, lineStart: Float, lineEnd: Float) {
    val toRef = ElementRef.NoteRef(span.to.id, b)
    val from = heads[ElementRef.NoteRef(span.from.id, a)]
    val to = heads[toRef]
    if (from == null && to == null) return
    // Down the page is up in y: a rise in pitch is a fall in y.
    val rise = (span.to.notes[b].pitch.midi - span.from.notes[a].pitch.midi).sign * GlideMetrics.ACROSS_BREAK
    val x1 = from?.let { it.right + GlideMetrics.GAP } ?: lineStart
    val y1 = from?.y ?: (checkNotNull(to).y + rise)
    val x2 = to?.let { leftOf(toRef, it) - GlideMetrics.GAP } ?: lineEnd
    val y2 = to?.y ?: (y1 - rise)
    if (x2 - x1 < GlideMetrics.SHORTEST) return
    val owner = ElementRef.EventRef(span.from.id)
    when (span.kind) {
        Glide.GLISSANDO -> items += LayoutItem.WavyLineItem(
            x1,
            y1,
            x2,
            y2,
            GlideMetrics.AMPLITUDE,
            GlideMetrics.WAVELENGTH,
            GlideMetrics.WAVY_THICKNESS,
            owner,
        )

        Glide.SLIDE -> line(x1, y1, x2, y2, GlideMetrics.STRAIGHT_THICKNESS, owner)
    }
}

/** The left edge of the note [ref], at [head], and its accidental, if it has one: as far left as its tap target. */
private fun StaffDrawer.leftOf(ref: ElementRef.NoteRef, head: HeadPosition): Float =
    hits.firstOrNull { it.ref == ref }?.bounds?.left?.plus(Engraving.NOTE_HIT_SLOP) ?: head.left
