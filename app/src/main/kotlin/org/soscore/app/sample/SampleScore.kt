package org.soscore.app.sample

import org.soscore.model.Barline
import org.soscore.model.Clef
import org.soscore.model.Direction
import org.soscore.model.DirectionContent
import org.soscore.model.Duration
import org.soscore.model.DynamicMark
import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.KeySignature
import org.soscore.model.Measure
import org.soscore.model.Note
import org.soscore.model.NoteEvent
import org.soscore.model.NoteValue
import org.soscore.model.Part
import org.soscore.model.Pitch
import org.soscore.model.RestEvent
import org.soscore.model.Score
import org.soscore.model.ScoreMetadata
import org.soscore.model.StaffMeasure
import org.soscore.model.Step
import org.soscore.model.TimeSignature

/**
 * A hard-coded score for trying out the rendering: a piano grand staff and a flute. It exercises clefs, key and
 * time changes, chords, seconds, accidentals, dots, ledger lines, rests, notes lining up across staves,
 * repeats and other barlines, dynamics, text and tempo marks, and a copyright line.
 */
object SampleScore {

    fun create(): Score {
        val d = KeySignature(2)
        val eFlat = KeySignature(-3)
        val common = TimeSignature(4, 4)
        val threeFour = TimeSignature(3, 4)
        val piano = listOf(
            grand("D5q F#5e G5e A5q. B5e", "D3h A2h", Clef.TREBLE, Clef.BASS, key = d, time = common)
                .with(tempo("Allegro", Duration.QUARTER, 120), dynamic(DynamicMark.MF)),
            grand("A5h C6q B5q", "F#3h E3h"),
            grand("D4+F#4+A4q G4+A4q rq C#5e Cn5e", "D3w~").with(text("dolce", 0)),
            grand("E5w", "D3w"),
            grand("F#4s G4s A4s B4s C#5e D5e E5q rq", "D3h. rq").copy(startRepeat = true).with(dynamic(DynamicMark.F)),
            grand("A3q B3q C#4h", "A2q B2q C#3h"),
            grand("D5q. C#5e B4e A4e G4e F#4e", "D3h G2h"),
            grand("R", "R").copy(endBarline = Barline.REPEAT_END),
            grand("D3q F#3q A3q D4q", "D2w", rightClef = Clef.BASS),
            grand("G2h. rq", "G1h. rq"),
            grand("E3q G3e B3e C#4q", "E2h.", time = threeFour),
            grand("D4h.~", "D3h.", rightClef = Clef.TREBLE).copy(endBarline = Barline.DOUBLE),
            grand("D4q Eb5q G5q", "Eb3h.", key = eFlat).with(dynamic(DynamicMark.P), text("rit.", 1920, staff = 1)),
            grand("Ab4q. Bb4e C5q", "Ab2h."),
            grand("F4+Ab4+C5q En5q rq", "F2q Ab2q C3q"),
            grand("Eb5h.", "Eb3h."),
        )
        val flute = listOf(
            m("R", clef = Clef.TREBLE, key = d, time = common),
            m("R"),
            m("R"),
            m("R"),
            m("A5q B5q C#6h").copy(startRepeat = true).with(dynamic(DynamicMark.P)),
            m("D6w"),
            m("R"),
            m("R").copy(endBarline = Barline.REPEAT_END),
            m("R"),
            m("R"),
            m("E5h.~", time = threeFour),
            m("E5h.").copy(endBarline = Barline.DOUBLE),
            m("G5h.", key = eFlat),
            m("R"),
            m("R"),
            m("R"),
        )
        return Score(
            ScoreMetadata(
                title = "Rendering Trial",
                subtitle = "Phase 2",
                composer = "soscore",
                copyright = "Sample score for testing. Free to use.",
            ),
            listOf(
                Part(ElementId.random(), "Piano", piano, abbreviation = "Pno.", staves = 2),
                Part(ElementId.random(), "Flute", flute, abbreviation = "Fl."),
            ),
        )
    }

    private fun m(notes: String, clef: Clef? = null, key: KeySignature? = null, time: TimeSignature? = null) =
        Measure.singleStaff(ElementId.random(), parseEvents(notes), clef, key, time)

    /** A grand-staff measure: [right] on the upper staff, [left] on the lower. */
    private fun grand(
        right: String,
        left: String,
        rightClef: Clef? = null,
        leftClef: Clef? = null,
        key: KeySignature? = null,
        time: TimeSignature? = null,
    ) = Measure(
        ElementId.random(),
        listOf(StaffMeasure(parseEvents(right), rightClef), StaffMeasure(parseEvents(left), leftClef)),
        key = key,
        time = time,
    )

    private fun Measure.with(vararg directions: Direction) = copy(directions = this.directions + directions)

    private fun dynamic(mark: DynamicMark, offset: Int = 0) =
        Direction(ElementId.random(), offset, DirectionContent.Dynamic(mark))

    private fun text(text: String, offset: Int, staff: Int = 0) =
        Direction(ElementId.random(), offset, DirectionContent.Text(text), staff)

    private fun tempo(text: String, beat: Duration, perMinute: Int) =
        Direction(ElementId.random(), 0, DirectionContent.Tempo(text, beat, perMinute))

    /**
     * Parses a compact note list such as `"C#5q. D5e+F5e rq"`.
     * Each token is a pitch (letter, optional `#`, `##`, `b`, `bb` or `n`, octave) or `r` for a rest,
     * then a duration letter (w h q e s t) and optional dots; `R` alone is a measure rest. Join pitches with `+`
     * for a chord; the duration is read from the last pitch. End a token with `~` to tie its notes to the next event.
     */
    fun parseEvents(text: String): List<Event> = text.trim().split(Regex("\\s+")).map { written ->
        if (written == "R") return@map RestEvent(ElementId.random(), Duration.WHOLE, fullMeasure = true)
        val tied = written.endsWith("~")
        val token = written.removeSuffix("~")
        val durMatch = DURATION.find(token) ?: error("no duration in '$token'")
        val duration = Duration(NOTE_VALUES.getValue(durMatch.groupValues[1]), durMatch.groupValues[2].length)
        val body = token.removeSuffix(durMatch.value)
        if (body == "r") {
            RestEvent(ElementId.random(), duration)
        } else {
            NoteEvent(ElementId.random(), body.split("+").map { Note(parsePitch(it, token), tied) }, duration)
        }
    }

    private fun parsePitch(text: String, token: String): Pitch {
        val match = PITCH.matchEntire(text) ?: error("bad pitch '$text' in '$token'")
        val (step, accidental, octave) = match.destructured
        return Pitch(Step.valueOf(step), octave.toInt(), ACCIDENTALS.getValue(accidental))
    }

    private val DURATION = Regex("([whqest])(\\.{0,2})$")
    private val PITCH = Regex("^([A-G])(##|bb|#|b|n|)(-?\\d)(?:[whqest]\\.{0,2})?$")
    private val NOTE_VALUES = mapOf(
        "w" to NoteValue.WHOLE,
        "h" to NoteValue.HALF,
        "q" to NoteValue.QUARTER,
        "e" to NoteValue.EIGHTH,
        "s" to NoteValue.SIXTEENTH,
        "t" to NoteValue.THIRTY_SECOND,
    )
    private val ACCIDENTALS = mapOf(
        "bb" to Pitch.DOUBLE_FLAT,
        "b" to Pitch.FLAT,
        "" to Pitch.NATURAL,
        "n" to Pitch.NATURAL,
        "#" to Pitch.SHARP,
        "##" to Pitch.DOUBLE_SHARP,
    )
}
