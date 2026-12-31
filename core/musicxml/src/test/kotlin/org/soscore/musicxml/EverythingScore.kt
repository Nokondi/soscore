package org.soscore.musicxml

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
import org.soscore.model.Event
import org.soscore.model.Glide
import org.soscore.model.Grace
import org.soscore.model.KeyMode
import org.soscore.model.KeySignature
import org.soscore.model.Lyric
import org.soscore.model.Measure
import org.soscore.model.Note
import org.soscore.model.NoteEvent
import org.soscore.model.NoteValue
import org.soscore.model.Part
import org.soscore.model.Pitch
import org.soscore.model.Placement
import org.soscore.model.RestEvent
import org.soscore.model.Score
import org.soscore.model.ScoreMetadata
import org.soscore.model.StaffMeasure
import org.soscore.model.Step
import org.soscore.model.Syllabic
import org.soscore.model.TimeSignature
import org.soscore.model.TimeSymbol
import org.soscore.model.Tuplet

/**
 * A score with every kind of content the model holds, on a grand staff and a single staff: all four clefs, a
 * pickup, key, time and mode changes, chords, dots, ties, accidentals, a measure rest, repeats, double and final
 * barlines, dynamics, text, a tempo mark, triplets with and without a bracket, a slur, an arpeggio, a glissando,
 * grace notes, pedal marks, and all the metadata. Used by the writer tests and the sample export.
 */
internal class EverythingScore {
    private var n = 0
    private fun id() = ElementId("x${n++}")
    private fun note(step: Step, octave: Int, d: Duration = Duration.QUARTER, alter: Int = 0, tied: Boolean = false) =
        NoteEvent(id(), listOf(Note(Pitch(step, octave, alter), tied)), d)
    private fun rest(d: Duration = Duration.QUARTER) = RestEvent(id(), d)
    private fun measureRest() = RestEvent(id(), Duration.WHOLE, fullMeasure = true)

    /** A [value] in a triplet of eighths. */
    private fun triplet(value: NoteValue) = Duration(value, tuplet = Tuplet.triplet(NoteValue.EIGHTH))

    /** Every kind of content the model holds, on a grand staff and a single staff. */
    fun build(): Score {
        val md =
            ScoreMetadata(
                "Nocturne",
                "No. 2",
                "A. Composer",
                "B. Lyricist",
                "Words © 2020 B. Lyricist\nMusic © 2021 A. Composer",
            )
        return Score(md, listOf(piano(), flute()))
    }

    private fun piano(): Part = Part(
        id(),
        "Piano",
        listOf(pianoPickup(), pianoRepeat(), pianoAltoAndTenor()),
        abbreviation = "Pno.",
        staves = 2,
    )

    private fun pianoPickup() = Measure(
        id(),
        listOf(StaffMeasure(listOf(note(Step.G, 4)), Clef.TREBLE), StaffMeasure(listOf(note(Step.G, 2)), Clef.BASS)),
        key = KeySignature(-3, KeyMode.MINOR),
        time = TimeSignature(1, 4),
        pickup = true,
    )

    private fun pianoRepeat(): Measure {
        val chord = NoteEvent(
            id(),
            listOf(Note(Pitch(Step.C, 4)), Note(Pitch(Step.E, 4, Pitch.FLAT)), Note(Pitch(Step.G, 4))),
            Duration.HALF,
            articulations = setOf(Articulation.TENUTO, Articulation.MARCATO, Articulation.FERMATA),
            arpeggio = Arpeggio.UP,
            lyrics = listOf(Lyric(1, "lu", Syllabic.LAST)),
        )
        // A slur from the dotted quarter over the eighth to the chord; an acciaccatura before it, and a grace chord.
        val graces = listOf(
            Grace(listOf(Pitch(Step.D, 5))),
            // In the key, so they need no accidental.
            Grace(listOf(Pitch(Step.B, 4, Pitch.FLAT), Pitch(Step.D, 5)), NoteValue.SIXTEENTH, slashed = false),
        )
        // Words in two verses: a word of three syllables, and one held over the notes after it.
        val words = listOf(Lyric(1, "Hal", Syllabic.FIRST), Lyric(2, "Oh", held = true, name = "refrain"))
        val start =
            note(Step.C, 5, Duration(NoteValue.QUARTER, 1)).copy(slurTo = chord.id, graces = graces, lyrics = words)
        // It glides on to the chord.
        val staccato = note(Step.D, 5, Duration.EIGHTH)
            .copy(
                articulations = setOf(Articulation.STACCATO, Articulation.ACCENT),
                glide = Glide.GLISSANDO,
                lyrics = listOf(Lyric(1, "le", Syllabic.MIDDLE)),
                // Verse 2's held word, on the note before, is held over this one only.
                extenderEnds = setOf(2),
            )
        val top = listOf(start, staccato, chord)
        val held = measureRest().copy(articulations = setOf(Articulation.FERMATA))
        return Measure(
            id(),
            listOf(StaffMeasure(top), StaffMeasure(listOf(held))),
            time = TimeSignature.COMMON,
            startRepeat = true,
            endBarline = Barline.REPEAT_END,
            ending = Ending(listOf(1, 2)),
            directions = listOf(
                Direction(id(), 0, DirectionContent.Tempo("Adagio", Duration.QUARTER, 60), placement = Placement.ABOVE),
                slashChord(),
                Direction(id(), 0, DirectionContent.Dynamic(DynamicMark.PP), staff = 1),
                Direction(id(), 0, DirectionContent.Pedal(1920), staff = 1),
                // In time order: sfz, a diminuendo above the lower staff, and a crescendo on into the next measure.
                Direction(id(), 960, DirectionContent.Dynamic(DynamicMark.SFZ)),
                Direction(id(), 960, DirectionContent.Hairpin(false, 960), staff = 1, placement = Placement.ABOVE),
                Direction(id(), 1920, DirectionContent.Text("cresc."), placement = Placement.BELOW),
                Direction(id(), 1920, DirectionContent.Hairpin(true, 2880)),
                // Pedals on the lower staff, changed halfway: Ped. and a line, then a line alone.
                Direction(id(), 1920, DirectionContent.Pedal(1920, line = true, sign = false), staff = 1),
                // No chord, from beat 4.
                Direction(id(), 2880, DirectionContent.ChordSymbol(null, ChordKind.NONE), placement = Placement.ABOVE),
            ),
        )
    }

    /** A chord symbol on beat 1: a slash chord with an altered fifth, its kind written as the file wrote it. */
    private fun slashChord() = Direction(
        id(),
        0,
        DirectionContent.ChordSymbol(
            ChordNote(Step.B, Pitch.FLAT),
            ChordKind.MINOR_SEVENTH,
            "m7",
            listOf(ChordDegree(5, -1, DegreeChange.ALTER)),
            ChordNote(Step.F),
        ),
        placement = Placement.ABOVE,
    )

    private fun pianoAltoAndTenor(): Measure {
        // E major has G sharp, so G natural needs a sign, once: it carries through the measure.
        val top = listOf(
            note(Step.G, 4, Duration(NoteValue.HALF, 2), Pitch.NATURAL, tied = true),
            note(Step.G, 4, Duration.EIGHTH).copy(articulations = setOf(Articulation.STACCATISSIMO)),
        )
        val bottom = listOf(rest(Duration.HALF), rest(Duration.QUARTER), note(Step.F, 3, alter = Pitch.DOUBLE_SHARP))
        return Measure(
            id(),
            listOf(StaffMeasure(top, Clef.ALTO), StaffMeasure(bottom, Clef.TENOR)),
            key = KeySignature(4),
            endBarline = Barline.DOUBLE,
            directions = listOf(Direction(id(), 720, DirectionContent.Dynamic(DynamicMark.MF))),
        )
    }

    private fun flute(): Part = Part(
        id(),
        "Flute",
        listOf(
            Measure.singleStaff(
                id(),
                listOf(note(Step.B, 5)),
                Clef.TREBLE,
                KeySignature(-3, KeyMode.MINOR),
                TimeSignature(1, 4),
            )
                .copy(pickup = true),
            Measure.singleStaff(
                id(),
                listOf(note(Step.C, 6, Duration.SIXTEENTH), note(Step.D, 6, Duration.THIRTY_SECOND, tied = true)) +
                    listOf(
                        note(Step.D, 6, Duration.THIRTY_SECOND),
                        rest(Duration(NoteValue.EIGHTH, 1)),
                    ) +
                    // A beamed triplet, drawn without a bracket, and one with a rest, drawn with one.
                    listOf(Step.C, Step.D, Step.G).map { note(it, 6, triplet(NoteValue.EIGHTH)) } +
                    listOf(
                        note(Step.F, 6, triplet(NoteValue.QUARTER)),
                        rest(triplet(NoteValue.EIGHTH)),
                        rest(Duration(NoteValue.EIGHTH, 1)),
                    ),
                time = TimeSignature(2, 2, TimeSymbol.CUT),
            ),
            Measure.singleStaff(
                id(),
                listOf(measureRest()),
                key = KeySignature(4),
            ).copy(endBarline = Barline.FINAL),
        ),
    )
}
