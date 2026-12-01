package org.soscore.layout

import kotlin.math.abs
import org.soscore.model.Clef
import org.soscore.model.Duration
import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.KeySignature
import org.soscore.model.NoteEvent
import org.soscore.model.NoteValue
import org.soscore.model.Pitch
import org.soscore.model.RestEvent
import org.soscore.model.Score
import org.soscore.model.TimeSignature
import org.soscore.model.TimeSymbol

/**
 * Spoken descriptions of score elements, for screen readers and the status line.
 *
 * Everything is in words ("F sharp 4"), never symbols, so screen readers pronounce it correctly.
 * This is the single source of these strings: the UI, TalkBack and tests all use it.
 * English only for now; it moves to string resources when the app is localized.
 */
object Descriptions {

    fun pitch(p: Pitch): String {
        val accidental = when (p.alter) {
            Pitch.DOUBLE_FLAT -> " double flat"
            Pitch.FLAT -> " flat"
            Pitch.SHARP -> " sharp"
            Pitch.DOUBLE_SHARP -> " double sharp"
            else -> ""
        }
        return "${p.step.name}$accidental ${p.octave}"
    }

    /** "quarter", "dotted half", "double-dotted eighth". */
    fun durationValue(d: Duration): String {
        val base = when (d.value) {
            NoteValue.WHOLE -> "whole"
            NoteValue.HALF -> "half"
            NoteValue.QUARTER -> "quarter"
            NoteValue.EIGHTH -> "eighth"
            NoteValue.SIXTEENTH -> "sixteenth"
            NoteValue.THIRTY_SECOND -> "thirty-second"
        }
        return when (d.dots) {
            0 -> base
            1 -> "dotted $base"
            else -> "double-dotted $base"
        }
    }

    fun clef(clef: Clef): String = "${clef.name.lowercase()} clef"

    fun key(key: KeySignature): String {
        val n = abs(key.fifths)
        return when {
            n == 0 -> "key signature, no sharps or flats"
            key.fifths > 0 -> "key signature, $n ${if (n == 1) "sharp" else "sharps"}"
            else -> "key signature, $n ${if (n == 1) "flat" else "flats"}"
        }
    }

    fun time(time: TimeSignature): String = when (time.symbol) {
        TimeSymbol.COMMON -> "time signature, common time"
        TimeSymbol.CUT -> "time signature, cut time"
        TimeSymbol.NUMBERS -> "time signature, ${time.beats} over ${time.beatType}"
    }

    fun measure(index: Int): String = "measure ${index + 1}"

    /**
     * The form of [text] for accessibility labels and announcements: the note name "A" is followed by an
     * invisible zero-width space ("A​ 4").
     *
     * Text-to-speech reads "A 4" and "A flat 4" with the word "a" ("uh 4"); the zero-width space makes it say
     * the letter. Braille displays show the same label, and liblouis (which TalkBack uses) drops the zero-width
     * space or shows a blank cell, so braille readers see "A 4" with no extra punctuation. A comma also fixed
     * the speech, but showed up in braille. Tested with TalkBack and Samsung's speech engine on Android 13,
     * where speech tags (TtsSpan) were ignored. The other letters aren't words, so they're left alone, as is
     * the article in "A note here would be…" (a word follows it, not an octave or accidental).
     */
    fun spoken(text: String): String = NOTE_A.replace(text, "A$ZERO_WIDTH_SPACE")

    private const val ZERO_WIDTH_SPACE = "​"
    private val NOTE_A = Regex("""\bA(?= (?:-?\d|sharp\b|flat\b|double\b))""")
}

/** Describes elements of one [Score] by reference. Build a new one when the score changes. */
class ScoreDescriber(score: Score) {
    private val measures = score.parts.firstOrNull()?.measures.orEmpty()
    private val events: Map<ElementId, Pair<Int, Event>> = buildMap {
        measures.forEachIndexed { i, m -> m.staves.forEach { staff -> staff.events.forEach { put(it.id, i to it) } } }
    }
    private val measureIndex: Map<ElementId, Int> = measures.withIndex().associate { (i, m) -> m.id to i }

    fun describe(ref: ElementRef): String = when (ref) {
        is ElementRef.NoteRef -> note(ref)
        is ElementRef.EventRef -> event(ref)
        is ElementRef.AttributeRef -> attribute(ref)
    }

    private fun note(ref: ElementRef.NoteRef): String {
        val (index, event) = events[ref.eventId] ?: return ""
        val notes = (event as NoteEvent).notes
        val pitch = Descriptions.pitch(notes[ref.noteIndex].pitch)
        val value = Descriptions.durationValue(event.duration)
        val chord = if (notes.size > 1) ", note ${ref.noteIndex + 1} of ${notes.size} in chord" else ""
        return "$pitch, $value note$chord, ${Descriptions.measure(index)}"
    }

    private fun event(ref: ElementRef.EventRef): String {
        val (index, event) = events[ref.eventId] ?: return ""
        val value = Descriptions.durationValue(event.duration)
        val what = when (event) {
            // A rest filling the measure is drawn as a whole rest whatever the time signature, so musicians call it
            // a measure rest rather than by its length.
            is RestEvent -> if (event.fullMeasure) "measure rest" else "$value rest"

            is NoteEvent -> if (event.notes.size == 1) {
                "${Descriptions.pitch(event.notes[0].pitch)}, $value note"
            } else {
                "chord of ${event.notes.joinToString { Descriptions.pitch(it.pitch) }}, $value notes"
            }
        }
        return "$what, ${Descriptions.measure(index)}"
    }

    private fun attribute(ref: ElementRef.AttributeRef): String {
        val index = measureIndex[ref.measureId] ?: return ""
        val m = measures[index]
        val what = when (ref.kind) {
            AttributeKind.CLEF -> m.staves.first().clef?.let(Descriptions::clef)
            AttributeKind.KEY -> m.key?.let(Descriptions::key)
            AttributeKind.TIME -> m.time?.let(Descriptions::time)
        } ?: return ""
        return "$what, ${Descriptions.measure(index)}"
    }
}
