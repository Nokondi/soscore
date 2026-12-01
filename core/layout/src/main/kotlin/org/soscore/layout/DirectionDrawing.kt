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
 * Keeps track of what a staff's measure already occupies above and below the staff, so directions sit clear of
 * its notes, stems and ledger lines, and of each other.
 */
internal class DirectionSpace(staffTop: Float, drawn: List<LayoutItem>) {
    private var highest = Staff.y(staffTop, Staff.TOP_LINE)
    private var lowest = Staff.y(staffTop, Staff.BOTTOM_LINE)
    private val taken = mutableListOf<Rect>()

    init {
        for (item in drawn) {
            when (item) {
                is GlyphItem -> item.bounds.let {
                    highest = minOf(highest, it.top)
                    lowest = maxOf(lowest, it.bottom)
                }

                is LineItem -> {
                    highest = minOf(highest, item.y1, item.y2)
                    lowest = maxOf(lowest, item.y1, item.y2)
                }

                is LayoutItem.CurveItem -> {
                    highest = minOf(highest, item.y + minOf(0f, item.height))
                    lowest = maxOf(lowest, item.y + maxOf(0f, item.height))
                }

                is TextItem -> Unit
            }
        }
    }

    /**
     * The top of a box from [left] to [right], [height] tall, placed below everything else (or above it, where
     * [above]), and clear of directions placed before. Reserves the box.
     */
    fun place(left: Float, right: Float, height: Float, above: Boolean): Float {
        var top = if (above) highest - DirectionMetrics.GAP - height else lowest + DirectionMetrics.GAP
        while (true) {
            val box = Rect(left, top, right, top + height)
            val clash =
                taken.firstOrNull {
                    it.left < box.right && box.left < it.right && it.top < box.bottom &&
                        box.top < it.bottom
                }
                    ?: break
            top = if (above) clash.top - DirectionMetrics.GAP - height else clash.bottom + DirectionMetrics.GAP
        }
        taken += Rect(left, top, right, top + height)
        return top
    }
}

/**
 * Draws [direction] at [x] (the column of the notes it falls on), placed by [space]. Dynamics go below the staff
 * and are centred under the note; text and tempo marks go above, starting at the note. A direction's own
 * placement overrides this. Returns its tap target, for the caller to put in reading order.
 */
internal fun StaffDrawer.direction(direction: Direction, x: Float, space: DirectionSpace): HitTarget {
    val owner = ElementRef.DirectionRef(direction.id)
    return when (val c = direction.content) {
        is DirectionContent.Dynamic -> dynamic(c.mark, x, direction.placement != Placement.ABOVE, space, owner)
        is DirectionContent.Text -> text(c.text, x, direction.placement == Placement.BELOW, space, owner)
        is DirectionContent.Tempo -> tempo(c, x, direction.placement == Placement.BELOW, space, owner)
    }
}

private fun StaffDrawer.dynamic(
    mark: DynamicMark,
    x: Float,
    below: Boolean,
    space: DirectionSpace,
    owner: ElementRef,
): HitTarget {
    val glyph = when (mark) {
        DynamicMark.PP -> Glyph.DynamicPP
        DynamicMark.P -> Glyph.DynamicPiano
        DynamicMark.MP -> Glyph.DynamicMP
        DynamicMark.MF -> Glyph.DynamicMF
        DynamicMark.F -> Glyph.DynamicForte
        DynamicMark.FF -> Glyph.DynamicFF
    }
    val m = Bravura.metrics(glyph)
    val left = x + Engraving.headWidth / 2 - m.width / 2
    val top = space.place(left + m.bBoxSW.x, left + m.bBoxNE.x, m.height, above = !below)
    val item = glyph(glyph, left, top + m.bBoxNE.y, owner, hit = false)
    return HitTarget(owner, item.bounds.inflate(Engraving.HIT_SLOP))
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
