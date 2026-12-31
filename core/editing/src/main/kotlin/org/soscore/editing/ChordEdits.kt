package org.soscore.editing

import org.soscore.layout.ChordTyping
import org.soscore.layout.Descriptions
import org.soscore.layout.ElementRef
import org.soscore.model.Direction
import org.soscore.model.DirectionContent.ChordSymbol
import org.soscore.model.IdSource
import org.soscore.model.NoteEvent
import org.soscore.model.NoteValue
import org.soscore.model.Score

/** A moment a chord symbol can go at: [tick] ticks into measure [measure] of staff [staff] of part [part]. */
data class ChordPlace(val part: Int, val staff: Int, val measure: Int, val tick: Int)

/**
 * Chord symbols entered beat by beat, as lead sheets are written: put, changed or taken away at a moment, which moves
 * on a beat at a time (the time signature's beat, as "beat 2" counts it), across barlines.
 */
object ChordEdits {
    /** Where a chord symbol goes for the selected note, rest or chord symbol [ref], or null. */
    fun place(score: Score, ref: ElementRef): ChordPlace? = when (ref) {
        is ElementRef.NoteRef, is ElementRef.EventRef, is ElementRef.DirectionRef ->
            score.spotOf(ref)?.takeIf { ref !is ElementRef.DirectionRef || chordOf(score, ref) != null }
                ?.let { ChordPlace(it.part, it.staff, it.measure, it.tick) }

        else -> null
    }

    /** Where a chord symbol goes at the input [cursor], or null at the end of the staff. */
    fun place(score: Score, cursor: InputCursor): ChordPlace? {
        val c = Cursors.valid(score, cursor)
        return ChordPlace(c.part, c.staff, c.measure, c.tick).takeIf {
            c.tick <
                score.capacity(c.part, c.measure, c.staff)
        }
    }

    /** The chord symbol [ref] selects, or null. */
    fun chordOf(score: Score, ref: ElementRef): ChordSymbol? = (ref as? ElementRef.DirectionRef)?.let {
        score.findDirection(it.directionId)?.direction?.content as? ChordSymbol
    }

    /** The chord symbol at [place], or null. */
    fun chord(score: Score, place: ChordPlace): ChordSymbol? = score.chordAt(place)?.content as? ChordSymbol

    /** The next beat after [place], in the next measure after the last; null at the end of the staff. */
    fun next(score: Score, place: ChordPlace): ChordPlace? {
        val beat = score.beat(place.part, place.measure)
        val tick = (place.tick / beat + 1) * beat
        if (tick < score.capacity(place.part, place.measure, place.staff)) return place.copy(tick = tick)
        return place.copy(measure = place.measure + 1, tick = 0)
            .takeIf { it.measure < score.parts[place.part].measures.size }
    }

    /**
     * The beat before [place] (the one it's in, if it's between beats), or the last of the measure before; null at the
     * start of the staff.
     */
    fun previous(score: Score, place: ChordPlace): ChordPlace? {
        val beat = score.beat(place.part, place.measure)
        if (place.tick > 0) return place.copy(tick = (place.tick - 1) / beat * beat)
        if (place.measure == 0) return null
        val m = place.measure - 1
        val before = score.beat(place.part, m)
        return place.copy(measure = m, tick = (score.capacity(place.part, m, place.staff) - 1) / before * before)
    }

    /** [place] in words: "beat 2, measure 3", "after beat 2, measure 3". */
    fun where(score: Score, place: ChordPlace): String {
        val beat = Descriptions.beat(place.tick, score.timeAt(place.part, place.measure))
        return "$beat, measure ${Descriptions.measureNumber(score.parts[place.part], place.measure)}"
    }

    /**
     * What to select, and the field to show by, for [place]: its chord symbol, or else the note or rest sounding then
     * on its staff.
     */
    fun anchor(score: Score, place: ChordPlace): ElementRef? {
        score.chordAt(place)?.let { return ElementRef.DirectionRef(it.id) }
        val events = score.parts[place.part].measures[place.measure].staves[place.staff].events
        val ends = events.runningFold(0) { t, e -> t + e.duration.ticks }.drop(1)
        val sounding = events.getOrNull(ends.indexOfFirst { place.tick < it })
        return sounding?.let { if (it is NoteEvent) ElementRef.NoteRef(it.id, 0) else ElementRef.EventRef(it.id) }
    }

    /** Whether making the chord symbol at [place] [chord] (none, if null) changes anything. */
    fun changes(score: Score, place: ChordPlace, chord: ChordSymbol?): Boolean = chord(score, place) != chord

    /**
     * Makes the chord symbol at [place] [chord], putting one there, changing it or, if null, taking it away; then
     * selects what's at [then] ([anchor]), said as [where], if the field moves on, or else the chord symbol.
     */
    fun set(place: ChordPlace, chord: ChordSymbol?, then: ChordPlace? = null, where: String? = null): Edit =
        SetChord(place, chord, then, where)

    /**
     * Changes the selected chord symbol to [text], typed as it's written ([ChordTyping]); refused, saying what was
     * understood, if it can't be read. Nothing typed takes it away.
     */
    fun typed(text: String): Edit = TypedChord(text)
}

/** The chord symbol at [place], with its ID, or null. */
private fun Score.chordAt(place: ChordPlace): Direction? = parts[place.part].measures[place.measure].directions
    .firstOrNull { it.staff == place.staff && it.offset == place.tick && it.content is ChordSymbol }

/** A beat of measure [measure] of part [part], in ticks: its time signature's beat, as "beat 2" counts it. */
private fun Score.beat(part: Int, measure: Int) = NoteValue.WHOLE.ticks / timeAt(part, measure).beatType

private class SetChord(
    private val place: ChordPlace,
    private val chord: ChordSymbol?,
    private val then: ChordPlace?,
    private val where: String?,
) : Edit {
    override val name = "Enter chord symbol"

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val before = ChordEdits.chord(score, place)
        if (before == chord) return EditResult.Refused("No change to the chord symbol.")
        val p = place
        val edited = if (chord == null) {
            score.withMeasure(p.part, p.measure) { m ->
                m.copy(
                    directions = m.directions.filterNot {
                        it.staff == p.staff && it.offset == p.tick &&
                            it.content is ChordSymbol
                    },
                )
            }
        } else {
            val added = addDirection(score, Spot(p.part, p.staff, p.measure, p.tick), chord, ids)
            (added as? EditResult.Done)?.score ?: return added
        }
        val done = when {
            chord != null && before != null -> "Changed to ${Descriptions.direction(chord)}"
            chord != null -> "Added ${Descriptions.direction(chord)}"
            else -> "Removed ${before?.let(Descriptions::direction)}"
        }
        val selected = ChordEdits.anchor(edited, then ?: place)
        return EditResult.Done(edited, setOfNotNull(selected), done, where = where.takeIf { then != null })
    }
}

private class TypedChord(private val text: String) : Edit {
    override val name = "Change chord symbol"

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource): EditResult {
        val ref = selection.singleOrNull() ?: return EditResult.Refused(SELECT_A_CHORD)
        val place = ChordEdits.place(score, ref)?.takeIf { ChordEdits.chordOf(score, ref) != null }
            ?: return EditResult.Refused(SELECT_A_CHORD)
        return when (val read = ChordTyping.read(text)) {
            is ChordTyping.Read.Unreadable -> EditResult.Refused(read.reason)
            is ChordTyping.Read.Empty -> SetChord(place, null, null, null).apply(score, selection, ids)
            is ChordTyping.Read.Chord -> SetChord(place, read.chord, null, null).apply(score, selection, ids)
        }
    }

    private companion object {
        const val SELECT_A_CHORD = "Select a chord symbol first."
    }
}
