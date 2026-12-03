package org.soscore.layout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.soscore.model.Clef
import org.soscore.model.Duration
import org.soscore.model.ElementId
import org.soscore.model.KeySignature
import org.soscore.model.LongScore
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
import org.soscore.model.TimeSymbol

class DescriptionsTest {
    @Test
    fun `pitches are spoken in words`() {
        assertEquals("F sharp 4", Descriptions.pitch(Pitch(Step.F, 4, Pitch.SHARP)))
        assertEquals("B flat 3", Descriptions.pitch(Pitch(Step.B, 3, Pitch.FLAT)))
        assertEquals("C 4", Descriptions.pitch(Pitch(Step.C, 4)))
        assertEquals("E double flat 5", Descriptions.pitch(Pitch(Step.E, 5, Pitch.DOUBLE_FLAT)))
    }

    @Test
    fun `durations include dots`() {
        assertEquals("quarter", Descriptions.durationValue(Duration.QUARTER))
        assertEquals("dotted half", Descriptions.durationValue(Duration(NoteValue.HALF, 1)))
        assertEquals("double-dotted eighth", Descriptions.durationValue(Duration(NoteValue.EIGHTH, 2)))
    }

    @Test
    fun `attributes are described without symbols`() {
        assertEquals("key signature, 1 sharp", Descriptions.key(KeySignature(1)))
        assertEquals("key signature, 3 flats", Descriptions.key(KeySignature(-3)))
        assertEquals("key signature, no sharps or flats", Descriptions.key(KeySignature.C_MAJOR))
        assertEquals("time signature, 6 over 8", Descriptions.time(TimeSignature(6, 8)))
        assertEquals("time signature, common time", Descriptions.time(TimeSignature(4, 4, TimeSymbol.COMMON)))
        assertEquals("bass clef", Descriptions.clef(Clef.BASS))
    }

    @Test
    fun `keys are named in words, and the note A in them is read as the letter`() {
        assertEquals("D major or B minor", KeyNames.of(KeySignature(2)))
        assertEquals("B flat major or G minor", KeyNames.of(KeySignature(-2)))
        assertEquals("C sharp major or A sharp minor", KeyNames.of(KeySignature(7)))
        val zwsp = "​"
        assertEquals("C major or A$zwsp minor", Descriptions.spoken(KeyNames.of(KeySignature.C_MAJOR)))
        assertEquals("A$zwsp flat major or F minor", Descriptions.spoken(KeyNames.of(KeySignature(-4))))
    }

    @Test
    fun `spoken form marks the note A so it is read as a letter, not the word a`() {
        val zwsp = "​"
        assertEquals("A 4", Descriptions.pitch(Pitch(Step.A, 4)))
        assertEquals("A$zwsp 4, quarter note", Descriptions.spoken("A 4, quarter note"))
        assertEquals("Selected A$zwsp flat 3, half note", Descriptions.spoken("Selected A flat 3, half note"))
        assertEquals("chord of D 4, F sharp 4, A$zwsp 4", Descriptions.spoken("chord of D 4, F sharp 4, A 4"))
        // The article stays a word, and other letters are unchanged.
        assertEquals("A note here would be F 5", Descriptions.spoken("A note here would be F 5"))
        assertEquals("treble clef, measure 1", Descriptions.spoken("treble clef, measure 1"))
        // Every accidental and octave: "A 4" and "A flat 4" are read as "uh 4", "uh flat 4".
        for (alter in Pitch.DOUBLE_FLAT..Pitch.DOUBLE_SHARP) {
            for (octave in 0..8) {
                val pitch = Descriptions.pitch(Pitch(Step.A, octave, alter))
                val text = Descriptions.spoken(pitch)
                assertTrue(text.startsWith("A$zwsp "), "'$text' would be read with the word 'a'")
                // Only the invisible character is added, so braille shows the same text as the screen.
                assertEquals(pitch, text.replace(zwsp, ""))
            }
        }
    }

    @Test
    fun `no description contains symbols a screen reader would mispronounce`() {
        val pitches = Step.entries.flatMap { s -> (Pitch.DOUBLE_FLAT..Pitch.DOUBLE_SHARP).map { Pitch(s, 4, it) } }
        for (p in pitches) {
            val text = Descriptions.pitch(p)
            assertTrue(text.none { it in "#♯♭♮/" }, "'$text' contains a symbol")
        }
    }
}

private fun note(id: String, step: Step, octave: Int, d: Duration = Duration.QUARTER) =
    NoteEvent(ElementId(id), listOf(Note(Pitch(step, octave))), d)

class ScoreDescriberTest {
    private val chord = NoteEvent(
        ElementId("chord"),
        listOf(Note(Pitch(Step.D, 4)), Note(Pitch(Step.F, 4, Pitch.SHARP)), Note(Pitch(Step.A, 4))),
        Duration.QUARTER,
    )
    private val rest = RestEvent(ElementId("rest"), Duration(NoteValue.HALF, 1))
    private val single = NoteEvent(ElementId("single"), listOf(Note(Pitch(Step.B, 4, Pitch.FLAT))), Duration.EIGHTH)
    private val m1 = Measure.singleStaff(
        ElementId("m1"),
        listOf(chord, rest),
        clef = Clef.TREBLE,
        key = KeySignature(2),
        time = TimeSignature(4, 4),
    )
    private val m2 = Measure.singleStaff(ElementId("m2"), listOf(single))
    private val score = Score(ScoreMetadata(), listOf(Part(ElementId("p"), "Piano", listOf(m1, m2))))
    private val describer = ScoreDescriber(score)

    @Test
    fun `chord notes say where they are in the chord`() {
        assertEquals(
            "F sharp 4, quarter note, note 2 of 3 in chord, beat 1, measure 1",
            describer.describe(ElementRef.NoteRef(chord.id, 1)),
        )
    }

    @Test
    fun `single notes and rests`() {
        assertEquals("B flat 4, eighth note, beat 1, measure 2", describer.describe(ElementRef.NoteRef(single.id, 0)))
        assertEquals("dotted half rest, beat 2, measure 1", describer.describe(ElementRef.EventRef(rest.id)))
        val measureRest = RestEvent(ElementId("mr"), Duration.WHOLE, fullMeasure = true)
        val s =
            Score(
                ScoreMetadata(),
                listOf(Part(ElementId("p"), "Piano", listOf(m1, m2.withEvents(listOf(measureRest))))),
            )
        assertEquals("measure rest, measure 2", ScoreDescriber(s).describe(ElementRef.EventRef(measureRest.id)))
    }

    @Test
    fun `attributes name their measure`() {
        assertEquals(
            "key signature, 2 sharps, measure 1",
            describer.describe(ElementRef.AttributeRef(m1.id, AttributeKind.KEY)),
        )
        assertEquals("treble clef, measure 1", describer.describe(ElementRef.AttributeRef(m1.id, AttributeKind.CLEF)))
    }

    @Test
    fun `navigation visits everything once in reading order`() {
        val layout = ScoreLayouter().layout(score)
        val order = layout.navigationOrder
        val expected = listOf(
            // Each staff's run on a line starts with its label.
            ElementRef.StaffRef(ElementId("p"), 0, m1.id, m2.id),
            ElementRef.AttributeRef(m1.id, AttributeKind.CLEF),
            ElementRef.AttributeRef(m1.id, AttributeKind.KEY),
            ElementRef.AttributeRef(m1.id, AttributeKind.TIME),
            // Chord notes bottom to top.
            ElementRef.NoteRef(chord.id, 0),
            ElementRef.NoteRef(chord.id, 1),
            ElementRef.NoteRef(chord.id, 2),
            ElementRef.EventRef(rest.id),
            ElementRef.NoteRef(single.id, 0),
            // The score's last barline is a final one, which can be selected.
            ElementRef.BarlineRef(m2.id, start = false),
        )
        assertEquals(expected, order)
        // Every navigable element can be described.
        for (ref in order) assertTrue(describer.describe(ref).isNotBlank(), "no description for $ref")
    }

    @Test
    fun `chord navigation is bottom to top whatever order the notes are stored in`() {
        val reversed = chord.copy(notes = chord.notes.reversed())
        val s = score.copy(parts = listOf(Part(ElementId("p"), "Piano", listOf(m1.withEvents(listOf(reversed))))))
        val notes = ScoreLayouter().layout(s).navigationOrder.filterIsInstance<ElementRef.NoteRef>()
        // Index 2 is now the D (lowest), index 0 the A (highest).
        assertEquals(listOf(2, 1, 0), notes.map { it.noteIndex })
    }

    @Test
    fun `several staves are read staff by staff, each starting with its label`() {
        val piano = Part(
            ElementId("piano"),
            "Piano",
            listOf(
                Measure(
                    ElementId("pm1"),
                    listOf(
                        StaffMeasure(listOf(note("rh1", Step.E, 5), note("rh2", Step.F, 5)), Clef.TREBLE),
                        StaffMeasure(listOf(note("lh1", Step.C, 3, Duration.HALF)), Clef.BASS),
                    ),
                    key = KeySignature(-1),
                    time = TimeSignature(2, 4),
                ),
            ),
            staves = 2,
        )
        val flute = Part(
            ElementId("flute"),
            "Flute",
            listOf(
                Measure.singleStaff(ElementId("fm1"), listOf(note("fl1", Step.A, 5, Duration.HALF)), Clef.TREBLE)
                    .copy(key = KeySignature(-1), time = TimeSignature(2, 4)),
            ),
        )
        val s = Score(ScoreMetadata(), listOf(piano, flute))
        val order = ScoreLayouter().layout(s).navigationOrder
        val describe = ScoreDescriber(s)::describe
        assertEquals(
            listOf(
                "Piano, upper staff, measure 1",
                "treble clef, measure 1",
                "key signature, 1 flat, measure 1",
                "time signature, 2 over 4, measure 1",
                "E 5, quarter note, beat 1, measure 1",
                "F 5, quarter note, beat 2, measure 1",
                "final barline, end of measure 1",
                "Piano, lower staff, measure 1",
                "bass clef, measure 1",
                "key signature, 1 flat, measure 1",
                "time signature, 2 over 4, measure 1",
                "C 3, half note, beat 1, measure 1",
                "final barline, end of measure 1",
                "Flute, measure 1",
                "treble clef, measure 1",
                "key signature, 1 flat, measure 1",
                "time signature, 2 over 4, measure 1",
                "A 5, half note, beat 1, measure 1",
                "final barline, end of measure 1",
            ),
            order.map(describe),
        )
        // The lower staff's clef and key are its own elements, not repeats of the upper staff's.
        assertEquals(order.size, order.distinct().size)
    }

    @Test
    fun `a pickup is measure 0, so the first full measure is measure 1`() {
        val pickup = Measure.singleStaff(ElementId("pickup"), listOf(single), Clef.TREBLE).copy(pickup = true)
        val s = Score(ScoreMetadata(), listOf(Part(ElementId("p"), "Oboe", listOf(pickup, m1))))
        val describe = ScoreDescriber(s)::describe
        assertEquals("B flat 4, eighth note, after beat 4, measure 0", describe(ElementRef.NoteRef(single.id, 0)))
        assertEquals("dotted half rest, beat 2, measure 1", describe(ElementRef.EventRef(rest.id)))
        assertEquals("Oboe, measures 0 to 1", describe(ElementRef.StaffRef(ElementId("p"), 0, pickup.id, m1.id)))
    }

    @Test
    fun `reminder clefs on later lines are not visited twice`() {
        val measures = (1..40).map {
            Measure.singleStaff(ElementId("m$it"), listOf(RestEvent(ElementId("r$it"), Duration.WHOLE)))
        }
        val first = measures[0].withClef(Clef.BASS).copy(time = TimeSignature(4, 4))
        val s = Score(ScoreMetadata(), listOf(Part(ElementId("p"), "Cello", listOf(first) + measures.drop(1))))
        val layout = ScoreLayouter().layout(s)
        assertTrue(layout.pages.sumOf { it.systems.size } > 1)
        assertEquals(1, layout.navigationOrder.count { it is ElementRef.AttributeRef && it.kind == AttributeKind.CLEF })
        // Each later line's clef is a reminder; the first is not.
        val clefs = layout.pages.flatMapIndexed { p, page ->
            page.hitTargets.withIndex().filter { (_, t) ->
                (t.ref as? ElementRef.AttributeRef)?.kind ==
                    AttributeKind.CLEF
            }
                .map { (i, _) -> layout.isReminder(p, i) }
        }
        assertEquals(listOf(false) + List(clefs.size - 1) { true }, clefs)
    }

    @Test
    fun `two alike in a measure are told apart by their beat`() {
        val rests = listOf("r1", "r2").map { RestEvent(ElementId(it), Duration.QUARTER) }
        val notes = listOf(note("n1", Step.G, 4), note("n2", Step.G, 4))
        val m = Measure.singleStaff(ElementId("m"), rests + notes, Clef.TREBLE).copy(time = TimeSignature.FOUR_FOUR)
        val describe = ScoreDescriber(Score(ScoreMetadata(), listOf(Part(ElementId("p"), "Oboe", listOf(m)))))
        assertEquals(
            listOf("quarter rest, beat 1, measure 1", "quarter rest, beat 2, measure 1"),
            rests.map { describe.describe(ElementRef.EventRef(it.id)) },
        )
        assertEquals(
            listOf("G 4, quarter note, beat 3, measure 1", "G 4, quarter note, beat 4, measure 1"),
            notes.map { describe.describe(ElementRef.NoteRef(it.id, 0)) },
        )
    }

    @Test
    fun `a grand staff's name, drawn between its staves, is inside its upper staff's label`() {
        val piano = Part(
            ElementId("piano"),
            "Piano",
            listOf(
                Measure(
                    ElementId("pm1"),
                    listOf(
                        StaffMeasure(listOf(note("rh", Step.E, 5, Duration.WHOLE)), Clef.TREBLE),
                        StaffMeasure(listOf(note("lh", Step.C, 3, Duration.WHOLE)), Clef.BASS),
                    ),
                ),
            ),
            staves = 2,
        )
        val page = ScoreLayouter().layout(Score(ScoreMetadata(), listOf(piano))).pages.first()
        val name = page.items.filterIsInstance<LayoutItem.TextItem>().single { it.text == "Piano" }
        val labels = page.hitTargets.filter { it.ref is ElementRef.StaffRef }.map { it.bounds }
        assertEquals(2, labels.size)
        val upper = labels.minBy { it.top }
        val lower = labels.maxBy { it.top }
        // The name's baseline, and the top of its letters, are within the upper staff's label.
        assertTrue(name.y in upper.top..upper.bottom && name.y - name.size * 0.7f in upper.top..upper.bottom)
        assertTrue(name.x in upper.left..upper.right)
        // The labels don't overlap, so a touch on either staff finds its own.
        assertTrue(upper.bottom <= lower.top)
    }

    @Test
    fun `every target is numbered through the score, page after page, and found again by its number`() {
        val layout = ScoreLayouter().layout(LongScore.create(MANY_MEASURES))
        assertTrue(layout.pages.size > 1)
        val numbers = layout.pages.flatMapIndexed { p, page ->
            page.hitTargets.indices.map { i ->
                layout.targetNumber(p, i).also { assertEquals(p to i, layout.targetAt(it)) }
            }
        }
        assertEquals(numbers.indices.toList(), numbers)
        assertEquals(null, layout.targetAt(-1))
        assertEquals(null, layout.targetAt(numbers.size))
    }
}

/** Enough measures for several pages. */
private const val MANY_MEASURES = 60
