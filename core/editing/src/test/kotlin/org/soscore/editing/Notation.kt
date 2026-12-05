package org.soscore.editing

import org.soscore.model.Barline
import org.soscore.model.Clef
import org.soscore.model.Duration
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
import org.soscore.model.Tuplet

/**
 * A short way to write a staff's music in tests, one measure per string: `"C5q D5e. r:s F#4h~ R"`. A note is a
 * pitch (letter, `#` or `b`, octave) and a length: `w h q e s t` for whole to thirty-second, `.` per dot, `~` if
 * it's tied to the next. Notes of a chord are joined with `+`: `C5+E5q`. `r:` and a length is a rest; `R` is a
 * measure rest. A tuplet follows the length: `^3e` is a triplet of eighths (`C5q^3e` a triplet quarter in one), `^5s`
 * a quintuplet of sixteenths, `^2e` a duplet of eighths, each in the time it's usually in. IDs are made in order,
 * "t0", "t1", …, so tests can find events by their text.
 */
internal class Notation {
    private var n = 0
    private fun id() = ElementId("t${n++}")

    fun events(measure: String): List<Event> = measure.split(" ").filter { it.isNotBlank() }.map(::event)

    private fun event(token: String): Event = when {
        token == "R" -> RestEvent(id(), Duration.WHOLE, fullMeasure = true)

        token.startsWith("r:") -> RestEvent(id(), duration(token.removePrefix("r:")))

        else -> {
            val tied = token.endsWith("~")
            val body = token.removeSuffix("~")
            val length = body.indexOfFirst { it in LENGTHS }
            val notes = body.substring(0, length).split("+").map { Note(pitch(it), tied) }
            NoteEvent(id(), notes, duration(body.substring(length)))
        }
    }

    /** A one-part score; [staves] more than one makes a grand staff, each measure's staves joined with " | ". */
    fun score(
        vararg measures: String,
        time: TimeSignature = TimeSignature.FOUR_FOUR,
        key: KeySignature = KeySignature.C_MAJOR,
        pickup: Boolean = false,
        final: Boolean = false,
    ): Score = Score(ScoreMetadata(), listOf(part("Piano", measures.toList(), time, key, pickup, final)))

    fun part(
        name: String,
        measures: List<String>,
        time: TimeSignature = TimeSignature.FOUR_FOUR,
        key: KeySignature = KeySignature.C_MAJOR,
        pickup: Boolean = false,
        final: Boolean = false,
    ): Part {
        val staves = measures.first().split("|").size
        return Part(
            id(),
            name,
            measures.mapIndexed { i, m ->
                Measure(
                    id(),
                    m.split("|").mapIndexed { s, text ->
                        StaffMeasure(events(text), if (i == 0) (if (s == 0) Clef.TREBLE else Clef.BASS) else null)
                    },
                    key = if (i == 0) key else null,
                    time = if (i == 0) time else null,
                    pickup = pickup && i == 0,
                    endBarline = if (final && i == measures.lastIndex) Barline.FINAL else Barline.REGULAR,
                )
            },
            staves = staves,
        )
    }

    companion object {
        private const val LENGTHS = "whqest"

        private fun pitch(text: String): Pitch {
            val alter = when (text.getOrNull(1)) {
                '#' -> Pitch.SHARP
                'b' -> Pitch.FLAT
                else -> Pitch.NATURAL
            }
            return Pitch(Step.valueOf(text.substring(0, 1)), text.last().digitToInt(), alter)
        }

        private fun duration(text: String): Duration {
            val (length, tuplet) = text.split("^").let { it[0] to it.getOrNull(1) }
            val value = NoteValue.entries[LENGTHS.indexOf(length.first())]
            return Duration(value, length.count { it == '.' }, tuplet?.let(::tuplet))
        }

        /** `3e`: a triplet of eighths, in the time it's usually in. */
        private fun tuplet(text: String): Tuplet {
            val actual = text.dropLast(1).toInt()
            val normal = mapOf(2 to 3, 3 to 2, 4 to 3, 5 to 4, 6 to 4).getValue(actual)
            return Tuplet(actual, normal, NoteValue.entries[LENGTHS.indexOf(text.last())])
        }

        /** [events] written back in this notation. */
        fun text(events: List<Event>): String = events.joinToString(" ") { text(it) }

        fun text(event: Event): String = when (event) {
            is RestEvent -> if (event.fullMeasure) "R" else "r:${length(event.duration)}"

            is NoteEvent -> event.notes.joinToString("+") { text(it.pitch) } + length(event.duration) +
                if (event.notes.all { it.tiedToNext }) "~" else ""
        }

        private fun text(p: Pitch): String {
            val alter = when (p.alter) {
                Pitch.SHARP -> "#"
                Pitch.FLAT -> "b"
                else -> ""
            }
            return "${p.step}$alter${p.octave}"
        }

        private fun length(d: Duration): String = "${LENGTHS[d.value.ordinal]}${".".repeat(d.dots)}" +
            d.tuplet?.let { "^${it.actual}${LENGTHS[it.unit.ordinal]}" }.orEmpty()
    }
}

/** Staff [staff] of every measure of part [part], in [Notation]. */
internal fun Score.staffText(part: Int = 0, staff: Int = 0): List<String> =
    parts[part].measures.map { Notation.text(it.staves[staff].events) }

/** The event of part 0 written [text] in [Notation], the first if several are. */
internal fun Score.find(text: String): Event = parts.flatMap { p ->
    p.measures.flatMap { m -> m.staves.flatMap { it.events } }
}.first { Notation.text(it) == text }
