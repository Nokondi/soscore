package org.soscore.model

import java.util.UUID

/**
 * Stable identity for an element in the score. Survives edits, so the UI can keep
 * a selection on the same element after the score changes.
 */
@JvmInline
value class ElementId(val value: String) {
    companion object {
        fun random(): ElementId = ElementId(UUID.randomUUID().toString())
    }
}

/**
 * Where new elements get their IDs: every element an edit adds takes one from here. The app uses [RANDOM], so IDs
 * never clash with those in an opened file; tests count, so their results are the same every time.
 */
fun interface IdSource {
    fun next(): ElementId

    companion object {
        val RANDOM = IdSource { ElementId.random() }

        /** "[prefix]1", "[prefix]2", and so on. */
        fun counting(prefix: String = "new"): IdSource {
            var n = 0
            return IdSource { ElementId("$prefix${++n}") }
        }
    }
}

/** One written note inside an [Event]. A chord has several. */
data class Note(
    val pitch: Pitch,
    /** True when this note is tied to the same pitch in the next event. */
    val tiedToNext: Boolean = false,
)

/** Something that takes up time in a measure: a note, a chord, or a rest. */
sealed interface Event {
    val id: ElementId
    val duration: Duration

    /** How it's played: staccato, accents and the like, and a fermata. A rest can have only a fermata. */
    val articulations: Set<Articulation>
}

/**
 * A mark on a note or chord saying how it's played, or, for a [FERMATA], held; a rest can have a fermata. Staccato
 * and staccatissimo shorten a note, tenuto holds it its whole length, accent and marcato make it louder.
 */
enum class Articulation {
    STACCATO,
    STACCATISSIMO,
    TENUTO,
    ACCENT,
    MARCATO,
    FERMATA,
}

/** Which way a note's stem points, when it's set rather than left to the layout. */
enum class StemDirection { UP, DOWN }

/** A chord rolled, its notes played one after another: upwards, unless an arrow says [UP] or [DOWN]. */
enum class Arpeggio { PLAIN, UP, DOWN }

/**
 * How a note goes on to the next, as MusicXML has them: a [GLISSANDO] sounds the distinct notes between, a [SLIDE] is
 * continuous.
 */
enum class Glide { GLISSANDO, SLIDE }

/**
 * A grace note, or a grace chord of [pitches], played before the note it's kept with, in that note's time, not the
 * measure's: an acciaccatura if [slashed], crushed in quickly; an appoggiatura if not, taking time from the note.
 * [value] is how it's written: an eighth, usually.
 */
data class Grace(val pitches: List<Pitch>, val value: NoteValue = NoteValue.EIGHTH, val slashed: Boolean = true) {
    init {
        require(pitches.isNotEmpty()) { "a grace note needs a pitch" }
    }
}

/**
 * A single note or a chord. All notes share one duration and stem. The stem points the way [stem] says, or, if
 * it's null, the way engraving rules give for its notes. [slurTo] is the note or chord a slur from this one ends on,
 * later on its staff; whether it's drawn and played is up to [Slurs]. Its [articulations] are the whole chord's, as is
 * its [arpeggio]. Its [glide] goes to the next note or chord on its staff ([Glides]). Its [graces] come before it, in
 * order. Its [lyrics] are sung to it, one in a verse at most, in the order of their verses. In each of the verses
 * [extenderEnds] has, the extender of a held syllable before it stops on it, the last note held, where a file says so.
 */
data class NoteEvent(
    override val id: ElementId,
    val notes: List<Note>,
    override val duration: Duration,
    val stem: StemDirection? = null,
    val slurTo: ElementId? = null,
    override val articulations: Set<Articulation> = emptySet(),
    val arpeggio: Arpeggio? = null,
    val glide: Glide? = null,
    val graces: List<Grace> = emptyList(),
    val lyrics: List<Lyric> = emptyList(),
    val extenderEnds: Set<Int> = emptySet(),
) : Event {
    init {
        require(notes.isNotEmpty()) { "a NoteEvent needs at least one note" }
        require(lyrics.zipWithNext().all { (a, b) -> a.verse < b.verse }) { "one lyric in a verse, in verse order" }
    }

    /** Its lyric in [verse], if it has one. */
    fun lyric(verse: Int): Lyric? = lyrics.firstOrNull { it.verse == verse }
}

/**
 * A rest. A [fullMeasure] rest fills its whole measure, whatever the time signature, and is drawn as a whole
 * rest centred in the measure; its [duration] is then always [Duration.WHOLE].
 */
data class RestEvent(
    override val id: ElementId,
    override val duration: Duration,
    val fullMeasure: Boolean = false,
    override val articulations: Set<Articulation> = emptySet(),
) : Event {
    init {
        require(!fullMeasure || duration == Duration.WHOLE) { "a full-measure rest has a whole rest's duration" }
        require(articulations.all { it == Articulation.FERMATA }) { "a rest can have a fermata, but no articulation" }
    }
}

/** One staff's content in one measure: its events in time order, and its clef where the clef changes. */
data class StaffMeasure(val events: List<Event>, val clef: Clef? = null) {
    /** Total length of the events. A full-measure rest counts as a whole rest. */
    val ticks: Int get() = events.sumOf { it.duration.ticks }
}

/**
 * One measure of one part, with one [StaffMeasure] per staff of the part (two for a piano grand staff).
 * [key] and [time] apply to every staff and, like each staff's clef, are set only where they change
 * (always on the first measure).
 */
data class Measure(
    val id: ElementId,
    val staves: List<StaffMeasure>,
    val key: KeySignature? = null,
    val time: TimeSignature? = null,
    /** A pickup (anacrusis): an incomplete opening measure that isn't counted as underfull. */
    val pickup: Boolean = false,
    /** True when a repeated section starts at this measure. */
    val startRepeat: Boolean = false,
    val endBarline: Barline = Barline.REGULAR,
    /** Dynamics, text and tempo marks, in time order. */
    val directions: List<Direction> = emptyList(),
    /** The first, second or later ending this measure is in, or null; see [Endings]. */
    val ending: Ending? = null,
) {
    init {
        require(staves.isNotEmpty()) { "a measure needs at least one staff" }
        require(directions.all { it.staff in staves.indices }) { "a direction is on a staff this measure doesn't have" }
    }

    /** Length of the longest staff, in ticks. */
    val ticks: Int get() = staves.maxOf { it.ticks }

    /** This measure with [clef] set (or removed, if null) on [staff]. */
    fun withClef(clef: Clef?, staff: Int = 0): Measure =
        copy(staves = staves.mapIndexed { i, s -> if (i == staff) s.copy(clef = clef) else s })

    /** This measure with [events] on [staff]. */
    fun withEvents(events: List<Event>, staff: Int = 0): Measure =
        copy(staves = staves.mapIndexed { i, s -> if (i == staff) s.copy(events = events) else s })

    companion object {
        /** A measure with a single staff. */
        fun singleStaff(
            id: ElementId,
            events: List<Event>,
            clef: Clef? = null,
            key: KeySignature? = null,
            time: TimeSignature? = null,
        ): Measure = Measure(id, listOf(StaffMeasure(events, clef)), key, time)
    }
}

/**
 * A first, second or later ending: measures played only the times through a repeat that [numbers] says (1 the first
 * time). Measures in a row with the same ending make one bracket ([Endings]).
 */
data class Ending(val numbers: List<Int>) {
    init {
        require(numbers.isNotEmpty()) { "an ending needs a number" }
        require(numbers.all { it >= 1 } && numbers == numbers.distinct().sorted()) {
            "an ending's numbers count up from 1, in order, was $numbers"
        }
    }
}

/** The barline at the end of a measure. */
enum class Barline {
    REGULAR,
    DOUBLE,
    FINAL,

    /** Ends a repeated section: go back to the last [Measure.startRepeat], or to the start. */
    REPEAT_END,
}

/** A dynamic, text or tempo mark at a point in a measure. */
data class Direction(
    val id: ElementId,
    /** Distance from the start of the measure, in ticks. */
    val offset: Int,
    val content: DirectionContent,
    /** Which staff of the part it belongs to (0 is the top staff). */
    val staff: Int = 0,
    /** Above or below the staff, or null for the usual place for its kind. */
    val placement: Placement? = null,
) {
    init {
        require(offset >= 0) { "offset must not be negative, was $offset" }
        require(staff >= 0) { "staff must not be negative, was $staff" }
    }
}

enum class Placement { ABOVE, BELOW }

sealed interface DirectionContent {
    data class Dynamic(val mark: DynamicMark) : DirectionContent

    /** Free text such as "dolce" or "rit.". */
    data class Text(val text: String) : DirectionContent

    /**
     * A tempo mark: text such as "Allegro", a metronome mark such as quarter note = 120, or both.
     * [beat] and [perMinute] are both set or both null.
     */
    data class Tempo(val text: String = "", val beat: Duration? = null, val perMinute: Int? = null) :
        DirectionContent {
        init {
            require((beat == null) == (perMinute == null)) { "a metronome mark needs both a beat and a speed" }
            require(perMinute == null || perMinute > 0) { "perMinute must be positive, was $perMinute" }
            require(text.isNotBlank() || beat != null) { "a tempo mark needs text, a metronome mark, or both" }
        }
    }

    /**
     * A hairpin: a [crescendo] (opening out) or a diminuendo, from its direction's moment for [length] ticks of the
     * score as written, repeats not taken ([MeasureTimes]). Kept by its length, it ends at the same moment when the
     * measures are rebarred.
     */
    data class Hairpin(val crescendo: Boolean, override val length: Int) : Lasting {
        init {
            require(length > 0) { "a hairpin needs a length, was $length" }
        }

        override fun lasting(length: Int): Hairpin = copy(length = length)
    }

    /**
     * The piano's sustain pedal, held down from its direction's moment for [length] ticks of the score as written,
     * drawn with "Ped." where it goes down ([sign]) and a bracket [line] under the music, or either alone (with "*"
     * where it comes up, if there's no line).
     */
    data class Pedal(override val length: Int, val line: Boolean = true, val sign: Boolean = true) : Lasting {
        init {
            require(length > 0) { "a pedal needs a length, was $length" }
            require(line || sign) { "a pedal is drawn with a line, Ped., or both" }
        }

        override fun lasting(length: Int): Pedal = copy(length = length)
    }

    /**
     * A chord symbol, the name of the chord played from its moment, as lead sheets write them: its [root], its [kind],
     * any [degrees] added, altered or left out ("flat five", "add nine"), a [bass] for a slash chord ("G/B"), and its
     * [inversion] (0 in root position, 1 for the first inversion, with its third in the bass).
     * [text] is how the file writes the kind ("m7", "maj7"), if it says, to draw it that way. It names a chord; it
     * doesn't change the staff's notes. "No chord" (N.C.) is [ChordKind.NONE], with no root.
     */
    data class ChordSymbol(
        val root: ChordNote?,
        val kind: ChordKind,
        val text: String? = null,
        val degrees: List<ChordDegree> = emptyList(),
        val bass: ChordNote? = null,
        val inversion: Int = 0,
    ) : DirectionContent {
        init {
            require((root == null) == (kind == ChordKind.NONE)) { "a chord symbol has a root, unless it's no chord" }
            require(inversion >= 0) { "an inversion is counted from 0, root position" }
        }
    }

    /** A direction that lasts [length] ticks from its moment: a hairpin or a pedal mark. */
    sealed interface Lasting : DirectionContent {
        val length: Int

        /** This, [length] ticks long. */
        fun lasting(length: Int): Lasting
    }
}

/**
 * Dynamic marks: the levels, softest first, then those that accent a moment (sforzando, sforzato, rinforzando) and
 * fortepiano, loud then at once soft.
 */
enum class DynamicMark { PPP, PP, P, MP, MF, F, FF, FFF, SF, SFZ, RFZ, FP }

/**
 * An instrument's line in the score. [staves] is 1 for most instruments and 2 for a piano grand staff;
 * every measure has that many staves. [midiProgram] is the General MIDI instrument it's played with (0, a piano, to
 * 127), or null to go by its name.
 */
data class Part(
    val id: ElementId,
    val name: String,
    val measures: List<Measure>,
    val abbreviation: String = "",
    val staves: Int = 1,
    val midiProgram: Int? = null,
) {
    init {
        require(staves in 1..MAX_STAVES) { "a part has 1 or 2 staves, was $staves" }
        require(midiProgram == null || midiProgram in 0..MAX_MIDI_PROGRAM) {
            "midiProgram is 0 to 127, was $midiProgram"
        }
        require(measures.all { it.staves.size == staves }) { "every measure needs $staves staves" }
    }

    companion object {
        const val MAX_STAVES = 2
        const val MAX_MIDI_PROGRAM = 127
    }
}

data class ScoreMetadata(
    val title: String = "",
    val subtitle: String = "",
    val composer: String = "",
    val lyricist: String = "",
    /**
     * Copyright notices, one per line, kept so that re-saving someone else's score keeps their notice
     * (e.g. "Words © 2020 A. Poet" and "Music © 2021 B. Composer").
     */
    val copyright: String = "",
)

data class Score(val metadata: ScoreMetadata, val parts: List<Part>)
