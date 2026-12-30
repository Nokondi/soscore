package org.soscore.layout

import org.soscore.layout.LayoutItem.GlyphItem
import org.soscore.layout.LayoutItem.LineItem
import org.soscore.layout.LayoutItem.TextItem
import org.soscore.layout.smufl.Bravura
import org.soscore.layout.smufl.Glyph
import org.soscore.model.Direction
import org.soscore.model.DirectionContent
import org.soscore.model.Duration
import org.soscore.model.DynamicMark
import org.soscore.model.NoteValue
import org.soscore.model.Placement

/** Sizes and gaps for dynamics, text and tempo marks, in staff spaces. */
private object DirectionMetrics {
    /** Expression text such as "dolce", and tempo marks. */
    const val TEXT_SIZE = 1.6f
    const val TEMPO_SIZE = 1.8f

    /** Gap between a direction and the staff or notes it sits beside, and between stacked directions. */
    const val GAP = 1f

    /** Metronome-mark notes are drawn smaller than notes on the staff, to sit with the text. */
    const val METRONOME_SCALE = 0.6f
    const val METRONOME_GAP = 0.4f
}

/**
 * Keeps track of what a staff occupies above and below it along a line of music, so directions sit clear of its
 * notes, stems and ledger lines where they fall, and of each other, even where one runs on into the next measure.
 * [catchUp] with the staff's items before placing each measure's directions.
 */
internal class DirectionSpace(staffTop: Float, width: Float) {
    private val topLine = Staff.y(staffTop, Staff.TOP_LINE)
    private val bottomLine = Staff.y(staffTop, Staff.BOTTOM_LINE)
    private val skyline = Skyline(width)
    private var seen = 0

    /** Takes in the staff's [items] drawn since the last call. */
    fun catchUp(items: List<LayoutItem>) {
        skyline.addAll(items.subList(seen, items.size))
        seen = items.size
    }

    /**
     * The top of a box from [left] to [right], [height] tall, placed below everything else there (or above it,
     * where [above]), and clear of directions placed before. Reserves the box.
     */
    fun place(left: Float, right: Float, height: Float, above: Boolean): Float {
        val top = if (above) {
            minOf(topLine, skyline.top(left, right) ?: topLine) - DirectionMetrics.GAP - height
        } else {
            maxOf(bottomLine, skyline.bottom(left, right) ?: bottomLine) + DirectionMetrics.GAP
        }
        skyline.add(Rect(left, top, right, top + height))
        return top
    }

    /**
     * The baseline of a row of marks from [left] to [right], reaching [ascent] above it and [descent] below: below
     * everything else there (or above it, where [above]), and clear of what's placed before. Reserves the row.
     */
    fun row(left: Float, right: Float, ascent: Float, descent: Float, above: Boolean): Float {
        val baseline = if (above) {
            minOf(topLine, skyline.top(left, right) ?: topLine) - DirectionMetrics.GAP - descent
        } else {
            maxOf(bottomLine, skyline.bottom(left, right) ?: bottomLine) + DirectionMetrics.GAP + ascent
        }
        skyline.add(Rect(left, baseline - ascent, right, baseline + descent))
        return baseline
    }
}

/**
 * Draws a text or tempo [direction] at [x] (the column of the notes it falls on), placed by [space]: above the
 * staff, starting at the note, unless placed below. Returns its tap target, for the caller to put in reading order.
 * Not for a dynamic or hairpin, which go in their line's row ([dynamicMark], [hairpinMark]).
 */
internal fun StaffDrawer.direction(direction: Direction, x: Float, space: DirectionSpace): HitTarget {
    val owner = ElementRef.DirectionRef(direction.id)
    return when (val c = direction.content) {
        is DirectionContent.Text -> text(c.text, x, direction.placement == Placement.BELOW, space, owner)
        is DirectionContent.Tempo -> tempo(c, x, direction.placement == Placement.BELOW, space, owner)
        is DirectionContent.Dynamic, is DirectionContent.Hairpin -> error("Drawn in the line's row of dynamics")
        is DirectionContent.Pedal -> error("Drawn under the staff, with the line's pedals")
        is DirectionContent.ChordSymbol -> error("Drawn above the staff, with the line's chord symbols")
    }
}

/**
 * A dynamic at [x], centred under the note there, for its line's row ([placeRows]): below the staff, or above
 * where [above].
 */
internal fun StaffDrawer.dynamicMark(mark: DynamicMark, x: Float, above: Boolean, owner: ElementRef): RowMark {
    val glyph = dynamicGlyph(mark)
    val m = Bravura.metrics(glyph)
    val left = x + Engraving.headWidth / 2 - m.width / 2
    return RowMark(
        left + m.bBoxSW.x,
        left + m.bBoxNE.x,
        m.bBoxNE.y,
        -m.bBoxSW.y,
        above,
        inRow = { baseline -> glyph(glyph, left, baseline, owner, hit = false).bounds },
        outside = { space ->
            val top = space.place(left + m.bBoxSW.x, left + m.bBoxNE.x, m.height, above)
            glyph(glyph, left, top + m.bBoxNE.y, owner, hit = false).bounds
        },
    )
}

/** The glyph a dynamic is drawn with. */
internal fun dynamicGlyph(mark: DynamicMark): Glyph = when (mark) {
    DynamicMark.PPP -> Glyph.DynamicPPP
    DynamicMark.PP -> Glyph.DynamicPP
    DynamicMark.P -> Glyph.DynamicPiano
    DynamicMark.MP -> Glyph.DynamicMP
    DynamicMark.MF -> Glyph.DynamicMF
    DynamicMark.F -> Glyph.DynamicForte
    DynamicMark.FF -> Glyph.DynamicFF
    DynamicMark.FFF -> Glyph.DynamicFFF
    DynamicMark.SF -> Glyph.DynamicSforzando1
    DynamicMark.SFZ -> Glyph.DynamicSforzato
    DynamicMark.RFZ -> Glyph.DynamicRinforzando2
    DynamicMark.FP -> Glyph.DynamicFortePiano
}

private fun StaffDrawer.text(
    text: String,
    x: Float,
    below: Boolean,
    space: DirectionSpace,
    owner: ElementRef,
): HitTarget {
    val size = DirectionMetrics.TEXT_SIZE
    val height = size * (TextMetrics.ASCENT + TextMetrics.DESCENT)
    val top = space.place(x, x + TextMetrics.width(text, size), height, above = !below)
    val baseline = top + size * TextMetrics.ASCENT
    items += TextItem(text, x, baseline, size, TextAlign.LEFT, owner, TextStyle.ITALIC)
    return HitTarget(owner, TextMetrics.bounds(text, x, baseline, size, TextAlign.LEFT))
}

/** A tempo mark: bold text such as "Allegro", then any metronome mark, such as a quarter note "= 120". */
private fun StaffDrawer.tempo(
    tempo: DirectionContent.Tempo,
    x: Float,
    below: Boolean,
    space: DirectionSpace,
    owner: ElementRef,
): HitTarget {
    val size = DirectionMetrics.TEMPO_SIZE
    val metronome = tempo.beat?.let { beat -> tempo.perMinute?.let { Metronome(beat, it) } }
    val textWidth = if (tempo.text.isEmpty()) {
        0f
    } else {
        TextMetrics.width(tempo.text, size, bold = true) +
            DirectionMetrics.METRONOME_GAP
    }
    val width = textWidth + (metronome?.width ?: 0f)
    // Tall enough for the metronome note's stem, which rises above the text.
    val ascent = maxOf(size * TextMetrics.ASCENT, metronome?.ascent ?: 0f)
    val top = space.place(x, x + width, ascent + size * TextMetrics.DESCENT, above = !below)
    val baseline = top + ascent
    if (tempo.text.isNotEmpty()) items += TextItem(tempo.text, x, baseline, size, TextAlign.LEFT, owner, TextStyle.BOLD)
    metronome?.draw(this, x + textWidth, baseline, owner)
    return HitTarget(owner, Rect(x, top, x + width, baseline + size * TextMetrics.DESCENT).inflate(Engraving.HIT_SLOP))
}

/** A metronome mark such as a quarter note "= 120": a small note (with any dots), then the speed. */
private class Metronome(private val beat: Duration, perMinute: Int) {
    private val note = metronomeGlyph(beat.value)
    private val scale = DirectionMetrics.METRONOME_SCALE
    private val speed = "= $perMinute"
    private val noteWidth =
        (Bravura.metrics(note).advance + beat.dots * Bravura.metrics(Glyph.MetAugmentationDot).advance) * scale

    val width: Float =
        noteWidth + DirectionMetrics.METRONOME_GAP + TextMetrics.width(speed, DirectionMetrics.TEMPO_SIZE)
    val ascent: Float = Bravura.metrics(note).bBoxNE.y * scale

    fun draw(d: StaffDrawer, x: Float, baseline: Float, owner: ElementRef) {
        var at = x
        d.glyph(note, at, baseline, owner, hit = false, scale = scale)
        at += Bravura.metrics(note).advance * scale
        repeat(beat.dots) {
            d.glyph(Glyph.MetAugmentationDot, at, baseline, owner, hit = false, scale = scale)
            at += Bravura.metrics(Glyph.MetAugmentationDot).advance * scale
        }
        at += DirectionMetrics.METRONOME_GAP
        d.items += TextItem(speed, at, baseline, DirectionMetrics.TEMPO_SIZE, TextAlign.LEFT, owner)
    }
}

private fun metronomeGlyph(value: NoteValue): Glyph = when (value) {
    NoteValue.WHOLE -> Glyph.MetNoteWhole
    NoteValue.HALF -> Glyph.MetNoteHalfUp
    NoteValue.QUARTER -> Glyph.MetNoteQuarterUp
    NoteValue.EIGHTH -> Glyph.MetNote8thUp
    NoteValue.SIXTEENTH -> Glyph.MetNote16thUp
    NoteValue.THIRTY_SECOND -> Glyph.MetNote32ndUp
}
