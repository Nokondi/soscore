package org.soscore.layout

import kotlin.math.abs
import org.soscore.model.Arpeggio
import org.soscore.model.Articulation
import org.soscore.model.Barline
import org.soscore.model.ChordDegree
import org.soscore.model.ChordKind
import org.soscore.model.ChordNote
import org.soscore.model.Clef
import org.soscore.model.DegreeChange
import org.soscore.model.Direction
import org.soscore.model.DirectionContent
import org.soscore.model.Duration
import org.soscore.model.DynamicMark
import org.soscore.model.ElementId
import org.soscore.model.Ending
import org.soscore.model.Endings
import org.soscore.model.Event
import org.soscore.model.Glide
import org.soscore.model.GlideSpan
import org.soscore.model.Glides
import org.soscore.model.Grace
import org.soscore.model.KeySignature
import org.soscore.model.Measure
import org.soscore.model.MeasureTimes
import org.soscore.model.Moment
import org.soscore.model.NoteEvent
import org.soscore.model.NoteValue
import org.soscore.model.Part
import org.soscore.model.Pitch
import org.soscore.model.RestEvent
import org.soscore.model.Score
import org.soscore.model.Slurs
import org.soscore.model.TimeSignature
import org.soscore.model.TimeSymbol
import org.soscore.model.Tuplet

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

    /**
     * Measure [index] of [part] as numbered in the score: a pickup (an incomplete first measure) is measure 0, so the
     * first full measure is measure 1, as MusicXML and printed scores number them.
     */
    fun measureNumber(part: Part, index: Int): Int = if (part.measures.firstOrNull()?.pickup ==
        true
    ) {
        index
    } else {
        index + 1
    }

    /** "quarter", "dotted half", "double-dotted eighth", "triplet eighth", "quintuplet sixteenth". */
    fun durationValue(d: Duration): String {
        val base = when (d.value) {
            NoteValue.WHOLE -> "whole"
            NoteValue.HALF -> "half"
            NoteValue.QUARTER -> "quarter"
            NoteValue.EIGHTH -> "eighth"
            NoteValue.SIXTEENTH -> "sixteenth"
            NoteValue.THIRTY_SECOND -> "thirty-second"
        }
        val dotted = when (d.dots) {
            0 -> base
            1 -> "dotted $base"
            else -> "double-dotted $base"
        }
        return d.tuplet?.let { "${TupletNames.of(it)} $dotted" } ?: dotted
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

    /** Dynamics by their Italian names, as musicians say them. */
    fun dynamic(mark: DynamicMark): String = when (mark) {
        DynamicMark.PPP -> "pianississimo"
        DynamicMark.PP -> "pianissimo"
        DynamicMark.P -> "piano"
        DynamicMark.MP -> "mezzo-piano"
        DynamicMark.MF -> "mezzo-forte"
        DynamicMark.F -> "forte"
        DynamicMark.FF -> "fortissimo"
        DynamicMark.FFF -> "fortississimo"
        DynamicMark.SF -> "sforzando"
        DynamicMark.SFZ -> "sforzato"
        DynamicMark.RFZ -> "rinforzando"
        DynamicMark.FP -> "fortepiano"
    }

    /** "tempo, Adagio, quarter note equals 60", "text, dolce", "forte", "crescendo hairpin". */
    fun direction(content: DirectionContent): String = when (content) {
        is DirectionContent.Dynamic -> dynamic(content.mark)

        is DirectionContent.Hairpin -> HairpinNames.of(content.crescendo)

        is DirectionContent.Pedal -> "pedal"

        is DirectionContent.Text -> "text, ${content.text}"

        is DirectionContent.Tempo -> {
            val metronome = content.beat?.let { "${durationValue(it)} note equals ${content.perMinute}" }
            listOfNotNull("tempo", content.text.takeIf { it.isNotBlank() }, metronome).joinToString()
        }

        is DirectionContent.ChordSymbol -> "chord symbol, ${ChordNames.of(content)}"
    }

    /**
     * Where [offset] ticks fall in a measure in [time]: "beat 3", counting in the time signature's beat unit, or
     * "after beat 3" between beats.
     */
    fun beat(offset: Int, time: TimeSignature): String {
        val beat = NoteValue.WHOLE.ticks / time.beatType
        return if (offset % beat == 0) "beat ${offset / beat + 1}" else "after beat ${offset / beat + 1}"
    }

    /**
     * Said before a clef or key signature repeated at the start of a line, as a reminder, read where it's drawn:
     * "reminder, treble clef, measure 1", the rest being the one it repeats, which names the measure that set it.
     */
    const val REMINDER = "reminder"

    /** Which staff of a part with [count] staves: "upper staff" or "lower staff" for a grand staff. */
    fun staff(staff: Int, count: Int): String = when {
        count == 2 && staff == 0 -> "upper staff"
        count == 2 && staff == 1 -> "lower staff"
        else -> "staff ${staff + 1}"
    }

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

    internal const val WORD_JOINER = "⁠"

    private const val ZERO_WIDTH_SPACE = "​"
    internal val NOTE_A = Regex(
        """(?<!$WORD_JOINER)(?:\bA(?= (?:-?\d|sharp\b|flat\b|double\b|major\b|minor\b|$CHORD_WORDS))""" +
            """|(?<=\bover )A\b)""",
    )

    /** Words a chord symbol's kind is spoken with after its root ("A seven"), so the note A before them is marked. */
    private const val CHORD_WORDS =
        """(?:seven|six|nine|eleven|thirteen|five|diminished|augmented|half-diminished|suspended)\b"""
}

/**
 * [words] someone wrote, such as a lyric, marked to be read as written: an "A" in them that [Descriptions.spoken] would
 * take for the note A ("A flat tyre") gets an invisible word joiner before it, which [Descriptions.spoken] leaves
 * alone, and which isn't seen or heard.
 */
fun Descriptions.text(words: String): String = NOTE_A.replace(words, "${WORD_JOINER}A")

/**
 * Chord symbols in words, never symbols, as a musician reads them aloud: "C major", "G seven", "B flat minor seven,
 * flat five, over F", "no chord". The kind is said as lead sheets abbreviate it, the added, altered and left-out notes
 * after it, and a slash chord's bass last.
 */
object ChordNames {
    fun of(c: DirectionContent.ChordSymbol): String {
        val root = c.root ?: return "no chord"
        val kind = when (c.kind) {
            ChordKind.OTHER -> c.text?.takeIf { it.isNotBlank() }?.let { Descriptions.text(it) } ?: "chord"
            else -> KINDS.getValue(c.kind)
        }
        val degrees = c.degrees.joinToString("") { ", ${degree(it)}" }
        val bass = c.bass?.let { ", over ${note(it)}" }.orEmpty()
        val inversion = INVERSIONS.getOrElse(c.inversion) {
            "inversion ${c.inversion}"
        }.let { if (it.isEmpty()) "" else ", $it" }
        return "${note(root)} $kind$degrees$inversion$bass"
    }

    /** A root or bass: "B flat", "F sharp", "C". */
    fun note(n: ChordNote): String = n.step.name + ACCIDENTALS.getValue(n.alter)

    /** "flat five", "sharp nine", "add nine", "add flat nine", "no three". */
    fun degree(d: ChordDegree): String {
        val alter = ALTERS.getValue(d.alter)
        val number = NUMBERS.getOrElse(d.value) { "${d.value}" }
        return when (d.change) {
            DegreeChange.ALTER -> "${alter.ifEmpty { "natural " }}$number"
            DegreeChange.ADD -> "add $alter$number"
            DegreeChange.SUBTRACT -> "no $number"
        }
    }

    private val INVERSIONS = mapOf(0 to "", 1 to "first inversion", 2 to "second inversion", 3 to "third inversion")

    private val ACCIDENTALS = mapOf(-2 to " double flat", -1 to " flat", 0 to "", 1 to " sharp", 2 to " double sharp")
    private val ALTERS = mapOf(-2 to "double flat ", -1 to "flat ", 0 to "", 1 to "sharp ", 2 to "double sharp ")

    private val NUMBERS = mapOf(
        1 to "one", 2 to "two", 3 to "three", 4 to "four", 5 to "five", 6 to "six", 7 to "seven", 8 to "eight",
        9 to "nine", 10 to "ten", 11 to "eleven", 12 to "twelve", 13 to "thirteen",
    )

    /** Each kind as it's said after the root. */
    private val KINDS = mapOf(
        ChordKind.MAJOR to "major",
        ChordKind.MINOR to "minor",
        ChordKind.AUGMENTED to "augmented",
        ChordKind.DIMINISHED to "diminished",
        ChordKind.DOMINANT to "seven",
        ChordKind.MAJOR_SEVENTH to "major seven",
        ChordKind.MINOR_SEVENTH to "minor seven",
        ChordKind.DIMINISHED_SEVENTH to "diminished seven",
        ChordKind.AUGMENTED_SEVENTH to "augmented seven",
        ChordKind.HALF_DIMINISHED to "half-diminished",
        ChordKind.MAJOR_MINOR to "minor major seven",
        ChordKind.MAJOR_SIXTH to "six",
        ChordKind.MINOR_SIXTH to "minor six",
        ChordKind.DOMINANT_NINTH to "nine",
        ChordKind.MAJOR_NINTH to "major nine",
        ChordKind.MINOR_NINTH to "minor nine",
        ChordKind.DOMINANT_11TH to "eleven",
        ChordKind.MAJOR_11TH to "major eleven",
        ChordKind.MINOR_11TH to "minor eleven",
        ChordKind.DOMINANT_13TH to "thirteen",
        ChordKind.MAJOR_13TH to "major thirteen",
        ChordKind.MINOR_13TH to "minor thirteen",
        ChordKind.SUSPENDED_SECOND to "suspended two",
        ChordKind.SUSPENDED_FOURTH to "suspended four",
        ChordKind.NEAPOLITAN to "Neapolitan sixth",
        ChordKind.ITALIAN to "Italian sixth",
        ChordKind.FRENCH to "French sixth",
        ChordKind.GERMAN to "German sixth",
        ChordKind.PEDAL to "pedal",
        ChordKind.POWER to "five",
        ChordKind.TRISTAN to "Tristan chord",
    )
}

/** Tuplets by name, as musicians name them. */
object TupletNames {
    /**
     * [t] by its number of notes: "triplet", "quintuplet"; past nine, "10-tuplet". The name doesn't say what time
     * it's played in, as players don't: 3 in the time of 4 is a triplet too.
     */
    fun of(t: Tuplet): String = NAMES.getOrElse(t.actual) { "${t.actual}-tuplet" }

    private val NAMES = mapOf(
        2 to "duplet",
        3 to "triplet",
        4 to "quadruplet",
        5 to "quintuplet",
        6 to "sextuplet",
        7 to "septuplet",
        8 to "octuplet",
        9 to "nonuplet",
    )
}

/** Endings by name: "first ending", "first and second ending", "ending 7". */
object EndingNames {
    fun of(ending: Ending): String {
        val words = ending.numbers.map {
            ORDINALS.getOrNull(it - 1)
                ?: return "ending ${ending.numbers.joinToString(", ")}"
        }
        val joined = if (words.size == 1) words[0] else words.dropLast(1).joinToString(", ") + " and " + words.last()
        return "$joined ending"
    }

    private val ORDINALS = listOf("first", "second", "third", "fourth", "fifth", "sixth")
}

/** Hairpins by name: "crescendo hairpin", "diminuendo hairpin". */
object HairpinNames {
    fun of(crescendo: Boolean): String = if (crescendo) "crescendo hairpin" else "diminuendo hairpin"
}

/** Articulations by name: "staccato", "accent", "fermata". */
object ArticulationNames {
    fun of(a: Articulation): String = a.name.lowercase()

    /** ", staccato, accent": [marks] as they're spoken after a note's length, in a fixed order. */
    fun words(marks: Set<Articulation>): String =
        Articulation.entries.filter { it in marks }.joinToString("") { ", ${of(it)}" }
}

/** Arpeggios by name: "arpeggio", "arpeggio up", "arpeggio down". */
object ArpeggioNames {
    fun of(a: Arpeggio): String = when (a) {
        Arpeggio.PLAIN -> "arpeggio"
        Arpeggio.UP -> "arpeggio up"
        Arpeggio.DOWN -> "arpeggio down"
    }

    /** ", arpeggio up": [arpeggio] as it's spoken after a chord's length, or nothing. */
    fun words(arpeggio: Arpeggio?): String = arpeggio?.let { ", ${of(it)}" }.orEmpty()
}

/** Grace notes by name: "acciaccatura", "appoggiatura". */
object GraceNames {
    fun of(grace: Grace): String = name(grace.slashed)

    /** An acciaccatura if [slashed], an appoggiatura if not. */
    fun name(slashed: Boolean): String = if (slashed) "acciaccatura" else "appoggiatura"
}

/** Glides by name: "glissando", "slide". */
object GlideNames {
    fun of(g: Glide): String = g.name.lowercase()

    /** ", glissando to G 4", ", slide to the chord on E 4": [span] as it's spoken with the note it starts from. */
    fun words(span: GlideSpan?): String {
        span ?: return ""
        val notes = span.to.notes
        val to = if (notes.size == 1) {
            Descriptions.pitch(notes[0].pitch)
        } else {
            "the chord on ${Descriptions.pitch(notes.minBy { it.pitch.midi }.pitch)}"
        }
        return ", ${of(span.kind)} to $to"
    }
}

/** ", slur ends, slur starts": [ends] slurs ending on a note, and one starting there if [starts], as they're met. */
private fun slurWords(ends: Int, starts: Boolean): String {
    val ending = when (ends) {
        0 -> ""
        1 -> ", slur ends"
        else -> ", $ends slurs end"
    }
    return ending + if (starts) ", slur starts" else ""
}

/** Keys by name, for the key signature panel. */
object KeyNames {
    /** The keys [key] is written for: "D major or B minor", "B flat major or G minor". */
    fun of(key: KeySignature): String {
        val i = key.fifths + KeySignature.MAX_ACCIDENTALS
        return "${MAJOR_KEYS[i]} major or ${MINOR_KEYS[i]} minor"
    }

    /** Major and minor keys by key signature, from seven flats to seven sharps. */
    private val MAJOR_KEYS = listOf(
        "C flat", "G flat", "D flat", "A flat", "E flat", "B flat", "F",
        "C", "G", "D", "A", "E", "B", "F sharp", "C sharp",
    )
    private val MINOR_KEYS = listOf(
        "A flat", "E flat", "B flat", "F", "C", "G", "D",
        "A", "E", "B", "F sharp", "C sharp", "G sharp", "D sharp", "A sharp",
    )
}

/** Describes elements of one [Score] by reference. Build a new one when the score changes. */
class ScoreDescriber(score: Score) {
    /** A measure, where it is in its part, the part, and the time signature in effect there. */
    private class Located(val part: Part, val index: Int, val measure: Measure, val time: TimeSignature)

    private val metadata = score.metadata

    /** Where each measure starts in the score's time, for where hairpins end. */
    private val starts = MeasureTimes.starts(score)

    private val measures: Map<ElementId, Located> = buildMap {
        for (part in score.parts) {
            var time = TimeSignature.FOUR_FOUR
            part.measures.forEachIndexed { i, m ->
                m.time?.let { time = it }
                put(m.id, Located(part, i, m, time))
            }
        }
    }

    /** Notes tied to the next note, and notes a tie reaches from the one before, as (event, note index). */
    private val tiedForward = mutableSetOf<Pair<ElementId, Int>>()
    private val tiedBack = mutableSetOf<Pair<ElementId, Int>>()

    /** The notes and chords slurs start on, and how many slurs end on each. */
    private val slurStarts = mutableSetOf<ElementId>()
    private val slurEnds = mutableMapOf<ElementId, Int>()

    /** The glides, by the note or chord each starts from. */
    private val glides = mutableMapOf<ElementId, GlideSpan>()

    init {
        for (part in score.parts) {
            for (staff in 0 until part.staves) {
                val events = part.measures.flatMap { it.staves.getOrNull(staff)?.events.orEmpty() }
                for (slur in Slurs.of(events)) {
                    slurStarts += slur.from
                    slurEnds.merge(slur.to, 1, Int::plus)
                }
                for (glide in Glides.of(events)) glides[glide.from.id] = glide
                events.forEachIndexed { e, event ->
                    val next = events.getOrNull(e + 1) as? NoteEvent
                    (event as? NoteEvent)?.notes?.forEachIndexed { i, note ->
                        if (!note.tiedToNext) return@forEachIndexed
                        tiedForward += event.id to i
                        val to = next?.notes?.indexOfFirst { it.pitch == note.pitch } ?: -1
                        if (next != null && to >= 0) tiedBack += next.id to to
                    }
                }
            }
        }
    }

    private val directions: Map<ElementId, Pair<Located, Direction>> = buildMap {
        for (located in measures.values) located.measure.directions.forEach { put(it.id, located to it) }
    }
    private val events: Map<ElementId, Pair<Located, Event>> = buildMap {
        for (located in measures.values) {
            located.measure.staves.forEach { staff -> staff.events.forEach { put(it.id, located to it) } }
        }
    }

    /**
     * Where each event starts in its measure, in ticks. A pickup ends where a full measure would, so its beats are
     * counted back from the end: an eighth-note pickup in 4/4 comes after beat 4.
     */
    private val offsets: Map<ElementId, Int> = buildMap {
        for (located in measures.values) {
            located.measure.staves.forEach { staff ->
                val length = staff.events.sumOf { it.duration.ticks }
                var at = if (located.measure.pickup) maxOf(0, located.time.measureTicks - length) else 0
                staff.events.forEach {
                    put(it.id, at)
                    at += it.duration.ticks
                }
            }
        }
    }

    /** Every staff down the score, by name: "Piano, upper staff", "Flute". */
    private val staffNames: List<String> = score.parts.withIndex().flatMap { (i, part) ->
        val name = part.name.trim().ifEmpty { "Part ${i + 1}" }
        (0 until part.staves).map { s -> if (part.staves > 1) "$name, ${Descriptions.staff(s, part.staves)}" else name }
    }

    /** The words sung on each staff, for speaking syllables with their words and reading a verse back. */
    val verses = VerseWords(score)

    /** Where the event [id] is: "beat 2, measure 3". */
    private val where: (ElementId) -> String? = { id -> events[id]?.let { (located, _) -> measure(located, id) } }

    private val parts: Map<ElementId, Pair<Int, Part>> = score.parts.withIndex().associate { (i, p) ->
        p.id to (i to p)
    }

    fun describe(ref: ElementRef): String = when (ref) {
        is ElementRef.NoteRef -> note(ref)
        is ElementRef.GraceRef -> events[ref.eventId]?.second?.let { graceWords(ref, it, where) }.orEmpty()
        is ElementRef.EventRef -> event(ref)
        is ElementRef.AttributeRef -> attribute(ref)
        is ElementRef.StaffRef -> staff(ref)
        is ElementRef.TextRef -> text(ref)
        is ElementRef.BarlineRef -> barline(ref)
        is ElementRef.DirectionRef -> direction(ref)
        is ElementRef.LyricRef -> verses.describe(ref, where).orEmpty()
        is ElementRef.EndingRef -> measures[ref.measureId]?.let { endingWords(it.part, it.index) }.orEmpty()
        is ElementRef.RangeRef -> range(ref)
    }

    /**
     * The measure as numbered in the score: a pickup (an incomplete first measure) is measure 0, so the first full
     * measure is measure 1, as MusicXML and printed scores number them.
     */
    private fun number(located: Located): Int = Descriptions.measureNumber(located.part, located.index)

    /**
     * "measure 3", or for the event [eventId], "beat 2, measure 3": where it is, so two alike in a measure (two
     * quarter rests) are told apart. A rest filling the measure ([measureRest]) has no beat.
     */
    private fun measure(located: Located, eventId: ElementId? = null, measureRest: Boolean = false): String {
        val offset = eventId?.let(offsets::get)
        if (measureRest || offset == null) return "measure ${number(located)}"
        return "${Descriptions.beat(offset, located.time)}, measure ${number(located)}"
    }

    private fun note(ref: ElementRef.NoteRef): String {
        val (located, event) = events[ref.eventId] ?: return ""
        val notes = (event as NoteEvent).notes
        val pitch = Descriptions.pitch(notes[ref.noteIndex].pitch)
        val value = Descriptions.durationValue(event.duration)
        val chord = if (notes.size > 1) ", note ${ref.noteIndex + 1} of ${notes.size} in chord" else ""
        val key = ref.eventId to ref.noteIndex
        val tie = when {
            key in tiedBack && key in tiedForward -> ", tied from the previous note and to the next"
            key in tiedBack -> ", tied from the previous note"
            key in tiedForward -> ", tied to the next note"
            else -> ""
        }
        val marks = ArpeggioNames.words(event.arpeggio) + ArticulationNames.words(event.articulations)
        val slurs = slurWords(slurEnds[ref.eventId] ?: 0, ref.eventId in slurStarts)
        val glide = GlideNames.words(glides[ref.eventId])
        // That it has words, not what they are, so moving note by note isn't slowed by them.
        val sung = if (event.lyrics.isEmpty()) "" else ", with lyrics"
        return "$pitch, $value note$chord$sung$marks$tie$slurs$glide, ${measure(located, ref.eventId)}"
    }

    private fun event(ref: ElementRef.EventRef): String {
        val (located, event) = events[ref.eventId] ?: return ""
        val value = Descriptions.durationValue(event.duration)
        val what = when (event) {
            // A rest filling the measure is drawn as a whole rest whatever the time signature, so musicians call it
            // a measure rest rather than by its length.
            is RestEvent -> (if (event.fullMeasure) "measure rest" else "$value rest") +
                ArticulationNames.words(event.articulations)

            is NoteEvent -> if (event.notes.size == 1) {
                "${Descriptions.pitch(event.notes[0].pitch)}, $value note"
            } else {
                "chord of ${event.notes.joinToString { Descriptions.pitch(it.pitch) }}, $value notes"
            } + (if (event.lyrics.isEmpty()) "" else ", with lyrics") +
                ArpeggioNames.words(event.arpeggio) + ArticulationNames.words(event.articulations) +
                slurWords(slurEnds[event.id] ?: 0, event.id in slurStarts) + GlideNames.words(glides[event.id])
        }
        return "$what, ${measure(located, ref.eventId, (event as? RestEvent)?.fullMeasure == true)}"
    }

    private fun attribute(ref: ElementRef.AttributeRef): String {
        val located = measures[ref.measureId] ?: return ""
        val m = located.measure
        val what = when (ref.kind) {
            AttributeKind.CLEF -> m.staves.getOrNull(ref.staff)?.clef?.let(Descriptions::clef)
            AttributeKind.KEY -> m.key?.let(Descriptions::key)
            AttributeKind.TIME -> m.time?.let(Descriptions::time)
        } ?: return ""
        return "$what, ${measure(located)}"
    }

    /** "Piano, upper staff, measures 1 to 4": which staff a run of symbols is on, and which measures it holds. */
    private fun staff(ref: ElementRef.StaffRef): String {
        val (index, part) = parts[ref.partId] ?: return ""
        val first = measures[ref.firstMeasureId] ?: return ""
        val last = measures[ref.lastMeasureId] ?: return ""
        val name = part.name.trim().ifEmpty { "Part ${index + 1}" }
        val staff = if (part.staves > 1) ", ${Descriptions.staff(ref.staff, part.staves)}" else ""
        val range = if (first.index == last.index) measure(first) else "measures ${number(first)} to ${number(last)}"
        return "$name$staff, $range"
    }

    /** "Title, Nocturne", "Copyright, Words © 2020. Music © 2021": first-page text, with what it is. */
    private fun text(ref: ElementRef.TextRef): String {
        val (what, text) = when (ref.kind) {
            TextKind.TITLE -> "Title" to metadata.title

            TextKind.SUBTITLE -> "Subtitle" to metadata.subtitle

            TextKind.COMPOSER -> "Composer" to metadata.composer

            TextKind.LYRICIST -> "Lyricist" to metadata.lyricist

            // Notices are read one after another, each a sentence.
            TextKind.COPYRIGHT ->
                "Copyright" to
                    metadata.copyright.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString(". ")
        }
        return "$what, ${text.trim()}"
    }

    /** "start repeat, measure 3", "double barline, end of measure 4", "final barline, end of measure 16". */
    private fun barline(ref: ElementRef.BarlineRef): String {
        val located = measures[ref.measureId] ?: return ""
        if (ref.start) return "start repeat, ${measure(located)}"
        val last = located.index == located.part.measures.lastIndex
        val what = when (located.measure.endBarline) {
            Barline.REGULAR -> if (last) "final barline" else return ""
            Barline.DOUBLE -> "double barline"
            Barline.FINAL -> "final barline"
            Barline.REPEAT_END -> "end repeat"
        }
        return "$what, end of ${measure(located)}"
    }

    /**
     * "measures 3 to 5, Piano, upper staff to Flute": which measures a range holds, and which staves, or "all
     * staves".
     */
    private fun range(ref: ElementRef.RangeRef): String {
        val first = measures[ref.anchorMeasureId] ?: return ""
        val last = measures[ref.focusMeasureId] ?: return ""
        val (from, to) = if (first.index <= last.index) first to last else last to first
        val span = if (from.index == to.index) measure(from) else "measures ${number(from)} to ${number(to)}"
        val top = minOf(ref.anchorStaff, ref.focusStaff)
        val bottom = maxOf(ref.anchorStaff, ref.focusStaff)
        val staves = when {
            top == 0 && bottom == staffNames.lastIndex && top != bottom -> "all staves"
            top == bottom -> staffNames.getOrElse(top) { "" }
            else -> "${staffNames.getOrElse(top) { "" }} to ${staffNames.getOrElse(bottom) { "" }}"
        }
        return "$span, $staves"
    }

    /** "forte, beat 1, measure 4"; "crescendo hairpin, beat 1, measure 4, to beat 3, measure 5". */
    private fun direction(ref: ElementRef.DirectionRef): String {
        val (located, direction) = directions[ref.directionId] ?: return ""
        val beat = Descriptions.beat(direction.offset, located.time)
        val end = (direction.content as? DirectionContent.Lasting)?.let { lasting ->
            val end = MeasureTimes.locate(starts, starts[located.index] + direction.offset + lasting.length, true)
            located.part.measures.getOrNull(end.measure)?.id?.let(measures::get)?.let { at ->
                ", to " + hairpinEnd(end, starts, number(at), at.time)
            }
        }
        return "${Descriptions.direction(direction.content)}, $beat, ${measure(located)}${end.orEmpty()}"
    }
}

/**
 * The ending starting at measure [index] of [part]: "first ending, measures 3 to 4", "first and second ending,
 * measure 5".
 */
private fun endingWords(part: Part, index: Int): String {
    val bracket = Endings.of(part.measures).firstOrNull { it.first == index } ?: return ""
    val first = Descriptions.measureNumber(part, bracket.first)
    val span = if (bracket.last == bracket.first) {
        "measure $first"
    } else {
        "measures $first to ${Descriptions.measureNumber(part, bracket.last)}"
    }
    return "${EndingNames.of(bracket.ending)}, $span"
}

/** Where a hairpin ends, at [end] in measure number [number]: "beat 3, measure 5", or "the end of measure 5". */
private fun hairpinEnd(end: Moment, starts: List<Int>, number: Int, time: TimeSignature): String =
    if (end.offset >= starts[end.measure + 1] - starts[end.measure]) {
        "the end of measure $number"
    } else {
        "${Descriptions.beat(end.offset, time)}, measure $number"
    }

/**
 * A grace note before [event], as it's spoken, then [where] its note is: "acciaccatura, D 5, before C 5, beat 1,
 * measure 1".
 */
private fun graceWords(ref: ElementRef.GraceRef, event: Event, where: (ElementId) -> String?): String? {
    val note = event as? NoteEvent ?: return null
    val grace = note.graces.getOrNull(ref.grace) ?: return null
    val pitch = grace.pitches.getOrNull(ref.noteIndex)?.let(Descriptions::pitch) ?: return null
    val size = grace.pitches.size
    val chord = if (size > 1) ", note ${ref.noteIndex + 1} of $size in grace chord" else ""
    val before = if (note.notes.size == 1) {
        Descriptions.pitch(note.notes[0].pitch)
    } else {
        "the chord on ${Descriptions.pitch(note.notes.minBy { it.pitch.midi }.pitch)}"
    }
    return "${GraceNames.of(grace)}, $pitch$chord, before $before, ${where(ref.eventId) ?: return null}"
}
