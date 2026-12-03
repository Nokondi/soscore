package org.soscore.editing

import org.soscore.model.Barline
import org.soscore.model.Direction
import org.soscore.model.DirectionContent
import org.soscore.model.Duration
import org.soscore.model.IdSource
import org.soscore.model.KeySignature
import org.soscore.model.Measure
import org.soscore.model.NoteValue
import org.soscore.model.Part
import org.soscore.model.RestEvent
import org.soscore.model.Score
import org.soscore.model.ScoreMetadata
import org.soscore.model.StaffMeasure
import org.soscore.model.TimeSignature

/**
 * What a new score is to be: its [title] and [composer] (either may be blank), its [instruments], from the top, its
 * [key] and [time], a [tempo] mark at the start (or none), and how many empty [measures] it has.
 */
data class NewScore(
    val title: String = "",
    val composer: String = "",
    val instruments: List<Instrument> = listOf(Instruments.PIANO),
    val key: KeySignature = KeySignature.C_MAJOR,
    val time: TimeSignature = TimeSignature.FOUR_FOUR,
    val tempo: DirectionContent.Tempo? = null,
    val measures: Int = NewScores.MEASURES,
) {
    init {
        require(instruments.isNotEmpty()) { "a score needs an instrument" }
        require(measures in 1..NewScores.MAX_MEASURES) { "a new score has 1 to ${NewScores.MAX_MEASURES} measures" }
    }
}

/** Empty scores to start from. */
object NewScores {
    /** Measures a new score starts with: enough for a short piece, and entering music adds more. */
    const val MEASURES = 16

    /** The most measures a new score can start with: more than most pieces, and more can be added. */
    const val MAX_MEASURES = 999

    /**
     * A piano score: a grand staff with treble and bass clefs, in C major and 4/4, of [measures] empty measures,
     * the last ending with a final barline.
     */
    fun piano(measures: Int = MEASURES, ids: IdSource = IdSource.RANDOM): Score =
        create(NewScore(measures = measures), ids)

    /**
     * The score [new] describes: a part for each instrument, with a staff for each of its clefs, every measure a
     * measure rest, the last ending with a final barline. The key, time and clefs are set on the first measure, and
     * the tempo mark goes on the top part's first beat. Instruments listed more than once are numbered: "Violin 1",
     * "Violin 2".
     */
    fun create(new: NewScore, ids: IdSource = IdSource.RANDOM): Score {
        val numbers = numbered(new.instruments)
        val parts = new.instruments.mapIndexed { i, instrument ->
            part(instrument, numbers[i], new, ids, tempo = new.tempo.takeIf { i == 0 })
        }
        return Score(ScoreMetadata(title = new.title.trim(), composer = new.composer.trim()), parts)
    }

    /**
     * The beat a tempo is counted in, in [time]: a dotted quarter in 6/8, 9/8 and 12/8 (a dotted beat in any time of
     * 6, 9 or 12 eighths or shorter notes), otherwise the time signature's own beat.
     */
    fun beat(time: TimeSignature): Duration {
        val compound = time.beats > SIMPLE_BEATS && time.beats % SIMPLE_BEATS == 0 && time.beatType >= EIGHTHS
        val counted = if (compound) time.beatType / 2 else time.beatType
        val value = NoteValue.entries.first { it.ticks == NoteValue.WHOLE.ticks / counted }
        return Duration(value, dots = if (compound) 1 else 0)
    }

    private fun part(
        instrument: Instrument,
        number: Int?,
        new: NewScore,
        ids: IdSource,
        tempo: DirectionContent.Tempo?,
    ) = Part(
        ids.next(),
        listOfNotNull(instrument.name, number?.toString()).joinToString(" "),
        List(new.measures) { i ->
            val first = i == 0
            val id = ids.next()
            val staves = instrument.clefs.map { clef ->
                val rest = RestEvent(ids.next(), Duration.WHOLE, fullMeasure = true)
                StaffMeasure(listOf(rest), clef.takeIf { first })
            }
            Measure(
                id,
                staves,
                key = new.key.takeIf { first },
                time = new.time.takeIf { first },
                endBarline = if (i == new.measures - 1) Barline.FINAL else Barline.REGULAR,
                directions = listOfNotNull(tempo?.takeIf { first }?.let { Direction(ids.next(), 0, it) }),
            )
        },
        abbreviation = listOfNotNull(instrument.abbreviation, number?.toString()).joinToString(" "),
        staves = instrument.clefs.size,
        midiProgram = instrument.midiProgram,
    )

    /** The parts' names for [instruments], from the top: an instrument listed more than once is numbered. */
    fun names(instruments: List<Instrument>): List<String> {
        val numbers = numbered(instruments)
        return instruments.mapIndexed { i, one -> listOfNotNull(one.name, numbers[i]?.toString()).joinToString(" ") }
    }

    /** Each instrument's number, if it's listed more than once: 1, 2 and so on, from the top; otherwise null. */
    private fun numbered(instruments: List<Instrument>): List<Int?> {
        val seen = mutableMapOf<Instrument, Int>()
        return instruments.map { instrument ->
            val count = seen.merge(instrument, 1, Int::plus)
            count.takeIf { instruments.count { it == instrument } > 1 }
        }
    }

    private const val SIMPLE_BEATS = 3
    private const val EIGHTHS = 8
}
