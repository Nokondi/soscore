package org.soscore.musicxml

import kotlin.math.roundToInt
import org.soscore.model.Arpeggio
import org.soscore.model.Duration
import org.soscore.model.Event
import org.soscore.model.Grace
import org.soscore.model.Note
import org.soscore.model.NoteEvent
import org.soscore.model.NoteValue
import org.soscore.model.Pitch
import org.soscore.model.RestEvent
import org.soscore.model.Step
import org.soscore.model.Tuplet

/** Reads `<note>` elements into notes, chords and rests. */
internal object NoteReading {

    fun read(m: MeasureReader, n: XmlNode) {
        if (n.has("grace")) {
            grace(m, n)
            return
        }
        // A chord note starts with the note before it, and is left out if that note was.
        val isChord = n.has("chord")
        val length = m.part.ticks(n.childText("duration"))
        val start = if (isChord) m.lastStart else m.cursor
        if (!isChord) m.advance(length)
        if (isChord && m.lastSkipped) return
        m.lastStart = start
        val staff = (n.childText("staff")?.toIntOrNull() ?: 1) - 1
        val event = event(m, n, staff, length)
        m.lastSkipped = event == null
        if (event != null) {
            place(m.placed[staff], Placed(start, event, length), isChord)
            // A chord's note is merged into the chord's event, which its slurs belong to.
            val placed = m.placed[staff].last().event
            // Grace notes read since the last note go before this one, or are left out before a rest.
            val graces = m.pendingGraces[staff]
            if (graces.isNotEmpty() && !isChord) {
                if (placed is NoteEvent) {
                    m.placed[staff].last().event = placed.copy(graces = placed.graces + graces)
                } else {
                    m.part.warn(GRACES_LEFT_OUT)
                }
                graces.clear()
            }
            m.part.slurs.read(n, placed.id, staff, placed is RestEvent)
            m.part.glides.read(n, placed.id, staff, placed is RestEvent)
        }
    }

    /** The note or rest [n] stands for, or null (with a warning) if it is left out. */
    private fun event(m: MeasureReader, n: XmlNode, staff: Int, length: Int): Event? {
        if (!keep(m, n, staff, n.childText("voice") ?: "1")) return null
        val rest = n.child("rest")
        val fullMeasure = rest != null && (rest.attr("measure") == "yes" || !n.has("type"))
        val tuplet = n.child("time-modification")?.let { TupletReading.tuplet(n, it) }
        val duration = if (fullMeasure) Duration.WHOLE else duration(n, length, tuplet)
        if (duration == null) {
            m.part.warn("Notes with lengths SOScore can't show yet were replaced by rests")
            return null
        }
        warnAboutMarkings(m, n)
        val pitch = n.child("pitch")?.let { pitch(m, it) }
        val silent = rest != null || pitch == null
        val marks = ArticulationReading.of(m, n, rest = silent)
        val lyrics = m.part.lyrics.of(n, rest = silent)
        val extenderEnds = m.part.lyrics.extenderEnds(n, rest = silent)
        return when {
            rest != null -> RestEvent(m.part.newId(), duration, fullMeasure, marks)

            pitch != null -> NoteEvent(
                m.part.newId(),
                listOf(Note(pitch, tiedToNext = tieStarts(n))),
                duration,
                StemReading.direction(n.childText("stem")),
                articulations = marks,
                arpeggio = arpeggio(n),
                lyrics = lyrics,
                extenderEnds = extenderEnds,
            )

            else -> null
        }
    }

    /** Adds [p] to a staff's events, or adds its note to the chord it belongs to. */
    private fun place(staff: MutableList<Placed>, p: Placed, isChord: Boolean) {
        val previous = staff.lastOrNull()
        val chord = previous?.takeIf { isChord && it.start == p.start }?.event as? NoteEvent
        val event = p.event
        when {
            // A chord's articulations and arpeggio are those of any of its notes, and its lyrics, in each verse,
            // the first of its notes'.
            chord != null && event is NoteEvent -> previous.event = chord.copy(
                notes = chord.notes + event.notes,
                articulations = chord.articulations + event.articulations,
                arpeggio = chord.arpeggio ?: event.arpeggio,
                lyrics = (chord.lyrics + event.lyrics).distinctBy { it.verse }.sortedBy { it.verse },
                extenderEnds = chord.extenderEnds + event.extenderEnds,
            )

            isChord && event is RestEvent -> Unit

            // A rest marked as part of a chord adds nothing.
            else -> staff += p
        }
    }

    /** Whether to keep a note: on a staff the part has, in the first voice of that staff, and representable. */
    private fun keep(m: MeasureReader, n: XmlNode, staff: Int, voice: String): Boolean {
        val part = m.part
        val reason = when {
            staff !in 0 until part.staves -> "Notes on staves after the second were left out"

            n.has("cue") -> "Cue notes were left out"

            (m.firstVoice[staff] ?: voice.also { m.firstVoice[staff] = it }) != voice ->
                "Second and later voices on a staff were left out, and only the first voice was kept"

            n.has("unpitched") -> "Percussion notes were replaced by rests"

            TupletReading.unshown(n) -> "Tuplets SOScore can't show yet, such as septuplets, were replaced by rests"

            else -> return true
        }
        part.warn(reason)
        return false
    }

    /**
     * The note's written value, in [tuplet] if it's in one, checked against its length in the file; or the plain
     * value its length implies.
     */
    private fun duration(n: XmlNode, length: Int, tuplet: Tuplet?): Duration? {
        val dots = n.children("dot").size
        val written = NOTE_TYPES[n.childText("type")]?.let { value ->
            runCatching { Duration(value, dots, tuplet) }.getOrNull()
        }
        if (written != null && (written.ticks == length || length == 0)) return written
        return ALL_DURATIONS.firstOrNull { it.ticks == length }
    }

    private fun pitch(m: MeasureReader, p: XmlNode): Pitch {
        val step = p.childText("step")?.let { s -> Step.entries.firstOrNull { it.name == s } } ?: Step.C
        // MusicXML octaves run from 0 to 9. Others would reach layout as staff positions far off the page.
        val written = p.childText("octave")?.toIntOrNull() ?: DEFAULT_OCTAVE
        val octave = written.coerceIn(Pitch.MIN_OCTAVE, Pitch.MAX_OCTAVE)
        if (octave != written) m.part.warn("Notes in octaves that don't exist were moved into range")
        val alterValue = m.part.number(p.childText("alter"), "an accidental") ?: 0.0
        val alter = alterValue.roundToInt().coerceIn(Pitch.DOUBLE_FLAT, Pitch.DOUBLE_SHARP)
        if (alter.toDouble() != alterValue) m.part.warn("Quarter-tone and other unusual accidentals were rounded")
        return Pitch(step, octave, alter)
    }

    private fun tieStarts(n: XmlNode): Boolean = n.children("tie").any { it.attr("type") == "start" } ||
        n.children("notations").any { notations -> notations.children("tied").any { it.attr("type") == "start" } }

    private fun warnAboutAccidental(m: MeasureReader, accidental: XmlNode) {
        if (accidental.attr("cautionary") == "yes" || accidental.attr("parentheses") == "yes") {
            m.part.warn("Courtesy accidentals were left out")
        }
        // Other signs (quarter tones, arrows, Turkish and Persian accidentals) can mark a note whose written
        // pitch has no alteration, so without this the sign would vanish unnoticed.
        if (accidental.text !in STANDARD_ACCIDENTALS) {
            m.part.warn("Accidentals other than sharps, flats and naturals, such as quarter-tone signs, were left out")
        }
    }

    /** `<accidental>` values that a pitch's alteration fully describes. */
    private val STANDARD_ACCIDENTALS = setOf("sharp", "flat", "natural", "double-sharp", "sharp-sharp", "flat-flat")

    /**
     * A grace note [n], kept until the next note on its staff, which it goes before: a grace chord's further notes
     * join the grace note before. An acciaccatura has a slash.
     */
    private fun grace(m: MeasureReader, n: XmlNode) {
        val staff = (n.childText("staff")?.toIntOrNull() ?: 1) - 1
        if (!keep(m, n, staff, n.childText("voice") ?: "1")) return
        m.part.lyrics.leaveOut(n)
        val pitch = n.child("pitch")?.let { pitch(m, it) } ?: return m.part.warn(GRACES_LEFT_OUT)
        val pending = m.pendingGraces[staff]
        if (n.has("chord") && pending.isNotEmpty()) {
            pending[pending.lastIndex] = pending.last().let { it.copy(pitches = it.pitches + pitch) }
        } else {
            val value = NOTE_TYPES[n.childText("type")] ?: NoteValue.EIGHTH
            pending += Grace(listOf(pitch), value, slashed = n.child("grace")?.attr("slash") == "yes")
        }
    }

    /** What's said of grace notes SOScore can't keep. */
    const val GRACES_LEFT_OUT = "Grace notes after a note, or before a rest, were left out"

    /** The arpeggio [n] is part of, from its `<arpeggiate>`: rolled up, down, or plainly. */
    private fun arpeggio(n: XmlNode): Arpeggio? {
        val mark = n.children("notations").firstNotNullOfOrNull { it.child("arpeggiate") } ?: return null
        return when (mark.attr("direction")) {
            "up" -> Arpeggio.UP
            "down" -> Arpeggio.DOWN
            else -> Arpeggio.PLAIN
        }
    }

    private fun warnAboutMarkings(m: MeasureReader, n: XmlNode) {
        n.child("accidental")?.let { warnAboutAccidental(m, it) }
        val notehead = n.childText("notehead")
        if (notehead != null && notehead != "normal") m.part.warn("Special noteheads were shown as normal noteheads")
        for (notations in n.children("notations")) {
            for (mark in notations.children) {
                NOTATIONS[mark.name]?.let(m.part::warn)
            }
        }
    }

    private const val DEFAULT_OCTAVE = 4

    val NOTE_TYPES = mapOf(
        "whole" to NoteValue.WHOLE,
        "half" to NoteValue.HALF,
        "quarter" to NoteValue.QUARTER,
        "eighth" to NoteValue.EIGHTH,
        "16th" to NoteValue.SIXTEENTH,
        "32nd" to NoteValue.THIRTY_SECOND,
    )

    private val ALL_DURATIONS = NoteValue.entries.flatMap { value ->
        (0..2).mapNotNull { dots -> runCatching { Duration(value, dots) }.getOrNull() }
    }

    /**
     * What is lost for each kind of `<notations>` child. Ties, tuplets, slurs, articulations and fermatas are handled
     * elsewhere.
     */
    private val NOTATIONS = mapOf(
        "ornaments" to "Ornaments, such as trills, were left out",
        "technical" to "Fingerings and other technical marks were left out",
        "non-arpeggiate" to "Other note markings were left out",
        "dynamics" to "Some dynamics were left out",
        "accidental-mark" to "Other note markings were left out",
        "other-notation" to "Other note markings were left out",
    )
}
