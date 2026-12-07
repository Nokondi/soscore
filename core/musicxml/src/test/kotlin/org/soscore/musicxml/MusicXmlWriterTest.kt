package org.soscore.musicxml

import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.soscore.model.Arpeggio
import org.soscore.model.Articulation
import org.soscore.model.Barline
import org.soscore.model.Clef
import org.soscore.model.Direction
import org.soscore.model.DirectionContent
import org.soscore.model.Duration
import org.soscore.model.DynamicMark
import org.soscore.model.ElementId
import org.soscore.model.Ending
import org.soscore.model.Event
import org.soscore.model.Glide
import org.soscore.model.KeyMode
import org.soscore.model.KeySignature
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
import org.soscore.model.Slurs
import org.soscore.model.StaffMeasure
import org.soscore.model.StemDirection
import org.soscore.model.Step
import org.soscore.model.TimeSignature
import org.soscore.model.TimeSymbol
import org.soscore.model.Tuplet

/** The same score with every element identity replaced by a number, in reading order, so scores can be compared. */
internal fun Score.withPlainIds(): Score {
    var n = 0
    fun next() = ElementId("${n++}")
    // Events are numbered in order, as below, so a slur's end can be found by its number before it's reached.
    val numbers = HashMap<ElementId, ElementId>()
    var counted = 0
    for (part in parts) {
        counted++
        for (m in part.measures) {
            counted++
            for (s in m.staves) s.events.forEach { numbers[it.id] = ElementId("${counted++}") }
            counted += m.directions.size
        }
    }
    fun Event.renumbered(): Event = when (this) {
        is NoteEvent -> copy(id = next(), slurTo = slurTo?.let { numbers[it] ?: it })
        is RestEvent -> copy(id = next())
    }
    return copy(
        parts = parts.map { part ->
            part.copy(
                id = next(),
                measures = part.measures.map { m ->
                    m.copy(
                        id = next(),
                        staves = m.staves.map { s -> s.copy(events = s.events.map { it.renumbered() }) },
                        directions = m.directions.map { it.copy(id = next()) },
                    )
                },
            )
        },
    )
}

internal fun Score.toMusicXml(): String = ByteArrayOutputStream().also {
    MusicXmlWriter().write(this, it)
}.toString(Charsets.UTF_8)

internal fun readMusicXml(xml: String): ImportResult = MusicXmlReader().read(xml.byteInputStream())

class MusicXmlWriterTest {
    private var n = 0
    private fun id() = ElementId("x${n++}")
    private fun note(step: Step, octave: Int, d: Duration = Duration.QUARTER, alter: Int = 0, tied: Boolean = false) =
        NoteEvent(id(), listOf(Note(Pitch(step, octave, alter), tied)), d)
    private fun rest(d: Duration = Duration.QUARTER) = RestEvent(id(), d)
    private fun measureRest() = RestEvent(id(), Duration.WHOLE, fullMeasure = true)

    private fun everything(): Score = EverythingScore().build()

    @Test
    fun `everything in the model survives writing and reading back`() {
        val original = everything()
        val result = readMusicXml(original.toMusicXml())
        assertEquals(emptyList(), result.warnings)
        assertEquals(original.withPlainIds(), result.score.withPlainIds())
    }

    @Test
    fun `reading, writing and reading again gives the same score`() {
        val first = readMusicXml(everything().toMusicXml()).score
        val second = readMusicXml(first.toMusicXml()).score
        assertEquals(first.withPlainIds(), second.withPlainIds())
    }

    @Test
    fun `a note tied over a barline is written without its accidental, the next one with it`() {
        val fSharp = note(Step.F, 4, Duration.WHOLE, alter = 1, tied = true)
        val measures = listOf(
            Measure.singleStaff(id(), listOf(fSharp), Clef.TREBLE, KeySignature.C_MAJOR, TimeSignature(4, 4)),
            Measure.singleStaff(
                id(),
                listOf(note(Step.F, 4, Duration.HALF, alter = 1), note(Step.F, 4, Duration.HALF, alter = 1)),
            ),
        )
        val xml = Score(ScoreMetadata(), listOf(Part(id(), "Oboe", measures))).toMusicXml()
        // The same notes soscore draws a sharp on: the first F sharp, and the one after the tied-over note.
        assertEquals(2, Regex("<accidental>sharp</accidental>").findAll(xml).count())
        val notes = xml.split("<note>").drop(1)
        assertTrue("<accidental>" in notes[0] && "<accidental>" !in notes[1] && "<accidental>" in notes[2])
    }

    @Test
    fun `every stem is written as it's drawn, and only a set one that differs from the rule is read back`() {
        // C 6 in the treble clef: the rule points its stem down. B 4 is the middle line: down too. G 4: up.
        val high = note(Step.C, 6).copy(stem = StemDirection.UP)
        val events = listOf(high, note(Step.B, 4), note(Step.G, 4).copy(stem = StemDirection.UP), note(Step.D, 5))
        val measure = Measure.singleStaff(id(), events, Clef.TREBLE, KeySignature.C_MAJOR, TimeSignature(4, 4))
        val xml = Score(ScoreMetadata(), listOf(Part(id(), "Oboe", listOf(measure)))).toMusicXml()
        val written = Regex("<stem>([a-z]+)</stem>").findAll(xml).map { it.groupValues[1] }.toList()
        assertEquals(listOf("up", "down", "up", "down"), written)
        val read = readMusicXml(xml).score.parts[0].measures[0].staves[0].events.map { (it as NoteEvent).stem }
        // The C 6 differs from the rule, so it stays set; the G 4 was set the rule's way, so it's left to the rule.
        assertEquals(listOf(StemDirection.UP, null, null, null), read)
    }

    @Test
    fun `a whole note has no stem written`() {
        val measure = Measure.singleStaff(
            id(),
            listOf(note(Step.C, 5, Duration.WHOLE)),
            Clef.TREBLE,
            time = TimeSignature(4, 4),
        )
        val xml = Score(ScoreMetadata(), listOf(Part(id(), "Oboe", listOf(measure)))).toMusicXml()
        assertTrue("<stem>" !in xml)
    }

    @Test
    fun `beams are written as soscore draws them`() {
        val events = listOf(
            note(Step.C, 5, Duration(NoteValue.EIGHTH, 1)),
            note(Step.D, 5, Duration.SIXTEENTH),
            note(Step.E, 5, Duration.QUARTER),
        )
        val m = Measure.singleStaff(id(), events, Clef.TREBLE, KeySignature.C_MAJOR, TimeSignature(2, 4))
        val xml = Score(ScoreMetadata(), listOf(Part(id(), "Flute", listOf(m)))).toMusicXml()
        val beams = Regex("""<beam number="(\d)">([a-z ]+)</beam>""").findAll(xml).map {
            it.groupValues[1] + " " + it.groupValues[2]
        }.toList()
        assertEquals(listOf("1 begin", "1 end", "2 backward hook"), beams)
        // MusicXML puts <beam> after <staff> and before <notations>, in a note's last elements.
        val notes = xml.split("<note>").drop(1)
        assertTrue("<beam" !in notes[2], "the quarter note isn't beamed")
    }

    @Test
    fun `tuplets are written with their ratio on each note, and marked where each starts and stops`() {
        val eighths = Tuplet.triplet(NoteValue.EIGHTH)
        val events = listOf(Step.C, Step.D, Step.E).map { note(it, 5, Duration(NoteValue.EIGHTH, tuplet = eighths)) } +
            note(Step.F, 5, Duration(NoteValue.QUARTER, tuplet = eighths)) +
            RestEvent(id(), Duration(NoteValue.EIGHTH, tuplet = eighths))
        val m = Measure.singleStaff(id(), events, Clef.TREBLE, KeySignature.C_MAJOR, TimeSignature(2, 4))
        val xml = Score(ScoreMetadata(), listOf(Part(id(), "Flute", listOf(m)))).toMusicXml()
        val notes = xml.split("<note>").drop(1)
        assertTrue(notes.all { "<actual-notes>3</actual-notes><normal-notes>2</normal-notes>" in it.squeezed() })
        // The quarter is in a triplet of eighths, so its normal type is said; the eighths' is their own.
        assertTrue("<normal-type>eighth</normal-type>" in notes[3])
        assertTrue("<normal-type>" !in notes[0])
        val marks = notes.map { n -> Regex("""<tuplet type="(\w+)"[^>]*>""").findAll(n).map { it.value }.toList() }
        assertEquals(
            listOf(
                listOf("""<tuplet type="start" number="1" bracket="no" />"""),
                emptyList(),
                listOf("""<tuplet type="stop" number="1" />"""),
                listOf("""<tuplet type="start" number="1" bracket="yes" />"""),
                listOf("""<tuplet type="stop" number="1" />"""),
            ),
            marks,
        )
        assertTrue("<divisions>3</divisions>" in xml, "a triplet eighth is one unit of three to a quarter")
        val read = readMusicXml(xml).score.parts[0].measures[0].staves[0].events
        assertEquals(events.map { it.duration }, read.map { it.duration })
    }

    @Test
    fun `slurs are written on the notes they start and stop on, an elided one with the other number`() {
        val e = note(Step.E, 5, Duration.QUARTER)
        val f = note(Step.F, 5, Duration.QUARTER)
        val d = note(Step.D, 5, Duration.QUARTER).copy(slurTo = e.id)
        val c = note(Step.C, 5, Duration.QUARTER).copy(slurTo = d.id)
        val chained = e.copy(slurTo = f.id)
        val m = Measure.singleStaff(
            id(),
            listOf(c, d, chained, f),
            Clef.TREBLE,
            KeySignature.C_MAJOR,
            TimeSignature(4, 4),
        )
        val score = Score(ScoreMetadata(), listOf(Part(id(), "Flute", listOf(m))))
        val notes = score.toMusicXml().split("<note>").drop(1)
        val marks = notes.map { n ->
            Regex("""<slur type="(\w+)" number="(\d)"""").findAll(n).map { it.value }.toList()
        }
        // C to D, then D to E, then E to F: each slur starting where one ends takes the other number.
        assertEquals(
            listOf(
                listOf("""<slur type="start" number="1""""),
                listOf("""<slur type="stop" number="1"""", """<slur type="start" number="2""""),
                listOf("""<slur type="stop" number="2"""", """<slur type="start" number="1""""),
                listOf("""<slur type="stop" number="1""""),
            ),
            marks,
        )
        val read = readMusicXml(score.toMusicXml()).score.parts[0]
        assertEquals(3, Slurs.of(read, 0).size)
    }

    @Test
    fun `articulations are written on a chord's first note, and a rest's fermata on the rest`() {
        val chord = NoteEvent(
            id(),
            listOf(Note(Pitch(Step.C, 4)), Note(Pitch(Step.E, 4))),
            Duration.HALF,
            articulations = setOf(Articulation.ACCENT, Articulation.STACCATO, Articulation.FERMATA),
        )
        val rest = RestEvent(id(), Duration.HALF, articulations = setOf(Articulation.FERMATA))
        val m = Measure.singleStaff(id(), listOf(chord, rest), Clef.TREBLE, KeySignature.C_MAJOR, TimeSignature(4, 4))
        val xml = Score(ScoreMetadata(), listOf(Part(id(), "Flute", listOf(m)))).toMusicXml().squeezed()
        val notes = xml.split("<note>").drop(1)
        assertTrue(
            "<articulations><staccato /><accent /></articulations><fermata type=\"upright\" />" in notes[0],
            notes[0],
        )
        assertTrue("<articulations>" !in notes[1] && "<fermata" !in notes[1], "only on the chord's first note")
        assertTrue("<notations><fermata type=\"upright\" /></notations>" in notes[2], notes[2])
    }

    @Test
    fun `an arpeggio is written on every note of its chord, with its direction, and read back`() {
        fun chord(arpeggio: Arpeggio) = NoteEvent(
            id(),
            listOf(Note(Pitch(Step.C, 4)), Note(Pitch(Step.E, 4)), Note(Pitch(Step.G, 4))),
            Duration.QUARTER,
            arpeggio = arpeggio,
        )
        val events = listOf(chord(Arpeggio.PLAIN), chord(Arpeggio.UP), chord(Arpeggio.DOWN), note(Step.C, 5))
        val m = Measure.singleStaff(id(), events, Clef.TREBLE, KeySignature.C_MAJOR, TimeSignature(4, 4))
        val score = Score(ScoreMetadata(), listOf(Part(id(), "Piano", listOf(m))))
        val notes = score.toMusicXml().squeezed().split("<note>").drop(1)
        assertTrue(notes.take(3).all { "<arpeggiate />" in it }, "on every note of the plain one")
        assertTrue(notes.slice(3..5).all { "<arpeggiate direction=\"up\" />" in it })
        assertTrue(notes.slice(6..8).all { "<arpeggiate direction=\"down\" />" in it })
        assertTrue("<arpeggiate" !in notes[9], "not on a note without one")
        val read = readMusicXml(score.toMusicXml())
        assertEquals(emptyList(), read.warnings)
        val arpeggios = read.score.parts[0].measures[0].staves[0].events.map { (it as NoteEvent).arpeggio }
        assertEquals(listOf(Arpeggio.PLAIN, Arpeggio.UP, Arpeggio.DOWN, null), arpeggios)
    }

    @Test
    fun `glides are written from note to note, a chord's numbered from its lowest note up, and read back`() {
        val chord = NoteEvent(
            id(),
            listOf(Note(Pitch(Step.E, 4)), Note(Pitch(Step.C, 4))),
            Duration.HALF,
            glide = Glide.GLISSANDO,
        )
        val to = NoteEvent(id(), listOf(Note(Pitch(Step.G, 4)), Note(Pitch(Step.C, 5))), Duration.QUARTER)
        val slide = note(Step.D, 5).copy(glide = Glide.SLIDE)
        val m = Measure.singleStaff(
            id(),
            listOf(chord, to, slide),
            Clef.TREBLE,
            KeySignature.C_MAJOR,
            TimeSignature(4, 4),
        )
        val m2 = Measure.singleStaff(id(), listOf(note(Step.A, 4, Duration.WHOLE)))
        val score = Score(ScoreMetadata(), listOf(Part(id(), "Violin", listOf(m, m2))))
        val notes = score.toMusicXml().squeezed().split("<note>").drop(1)
        // E 4 is the chord's higher note, so its glide is the second, to C 5.
        assertTrue("""<glissando type="start" number="2" line-type="wavy" />""" in notes[0], notes[0])
        assertTrue("""<glissando type="start" number="1" line-type="wavy" />""" in notes[1], notes[1])
        assertTrue("""<glissando type="stop" number="1"""" in notes[2], notes[2])
        assertTrue("""<glissando type="stop" number="2"""" in notes[3], notes[3])
        assertTrue("""<slide type="start" number="1" line-type="solid" />""" in notes[4], notes[4])
        assertTrue("""<slide type="stop" number="1"""" in notes[5], "across the barline")
        val read = readMusicXml(score.toMusicXml())
        assertEquals(emptyList(), read.warnings)
        val glides = read.score.parts[0].measures.flatMap { it.staves[0].events }.map { (it as NoteEvent).glide }
        assertEquals(listOf(Glide.GLISSANDO, null, Glide.SLIDE, null), glides)
    }

    @Test
    fun `an ending is written on the barlines where it starts and stops, open where the music runs on`() {
        fun m(ending: List<Int>?, barline: Barline = Barline.REGULAR) =
            Measure.singleStaff(id(), listOf(note(Step.C, 5, Duration.WHOLE)))
                .copy(ending = ending?.let(::Ending), endBarline = barline)
        val first = m(null).copy(staves = listOf(StaffMeasure(listOf(note(Step.C, 5, Duration.WHOLE)), Clef.TREBLE)))
        val measures = listOf(first, m(listOf(1), Barline.REPEAT_END), m(listOf(2)), m(null, Barline.FINAL))
        val xml = Score(ScoreMetadata(), listOf(Part(id(), "Flute", measures))).toMusicXml().squeezed()
        val written = xml.split("<measure ").drop(1)
        assertTrue("""<ending number="1" type="start" />""" in written[1], written[1])
        assertTrue("""<ending number="1" type="stop" /><repeat direction="backward" />""" in written[1], written[1])
        assertTrue("""<ending number="2" type="start" />""" in written[2], written[2])
        assertTrue("""<barline location="right"><ending number="2" type="discontinue" /></barline>""" in written[2])
        val read = readMusicXml(xml).score.parts[0].measures.map { it.ending }
        assertEquals(listOf(null, Ending(listOf(1)), Ending(listOf(2)), null), read)
    }

    @Test
    fun `a hairpin is written as a wedge where it starts and a stop where it ends, in a later measure too`() {
        val q = Duration.QUARTER.ticks
        val m1 = Measure.singleStaff(
            id(),
            List(4) { note(Step.C, 5, Duration.QUARTER) },
            Clef.TREBLE,
            KeySignature.C_MAJOR,
            TimeSignature(4, 4),
        ).copy(directions = listOf(Direction(id(), q, DirectionContent.Hairpin(false, 7 * q))))
        val m2 = Measure.singleStaff(id(), List(4) { note(Step.D, 5, Duration.QUARTER) })
        val score = Score(ScoreMetadata(), listOf(Part(id(), "Flute", listOf(m1, m2))))
        val measures = score.toMusicXml().squeezed().split("<measure ").drop(1)
        assertTrue("""<wedge type="diminuendo" number="1" />""" in measures[0], measures[0])
        // It stops at the end of measure 2, after its last note.
        assertTrue(measures[1].substringAfterLast("</note>").contains("""<wedge type="stop" number="1" />"""))
        val read = readMusicXml(score.toMusicXml()).score.parts[0].measures[0].directions.single()
        assertEquals(DirectionContent.Hairpin(false, 7 * q), read.content)
    }

    private fun String.squeezed() = replace(Regex(""">\s+<"""), "><")

    @Test
    fun `a subtitle without a title stays a subtitle`() {
        val score = Score(ScoreMetadata(subtitle = "Second movement"), emptyList())
        assertEquals(score.metadata, readMusicXml(score.toMusicXml()).score.metadata)
    }

    @Test
    fun `copyright notices go in one rights element, a line each`() {
        // MuseScore 4 keeps only the last of several <rights>, so every line goes in one.
        // Blank lines between and after notices are dropped.
        val copyright = listOf("Words © 2020 B. Lyricist", "", "Music © 2021 A. Composer", "").joinToString("\n")
        val score = Score(ScoreMetadata(copyright = copyright), emptyList())
        val xml = score.toMusicXml()
        val rights = Regex("<rights>(.*?)</rights>", RegexOption.DOT_MATCHES_ALL).findAll(xml).toList()
        assertEquals(listOf("Words © 2020 B. Lyricist\nMusic © 2021 A. Composer"), rights.map { it.groupValues[1] })
        assertEquals("Words © 2020 B. Lyricist\nMusic © 2021 A. Composer", readMusicXml(xml).score.metadata.copyright)
    }

    @Test
    fun `whitespace around words is kept, and marked so other readers keep it too`() {
        val dolce = Direction(id(), 0, DirectionContent.Text("  dolce "))
        val score = Score(
            ScoreMetadata(title = " Nocturne", copyright = "  Words © 2020\nMusic © 2021"),
            listOf(
                Part(
                    id(),
                    "Violin ",
                    listOf(
                        Measure.singleStaff(id(), listOf(measureRest()), Clef.TREBLE, KeySignature.C_MAJOR)
                            .copy(directions = listOf(dolce)),
                    ),
                ),
            ),
        )
        val xml = score.toMusicXml()
        assertTrue("""<words xml:space="preserve">  dolce </words>""" in xml, xml)
        assertTrue("""<work-title xml:space="preserve"> Nocturne</work-title>""" in xml, xml)
        assertEquals(score.withPlainIds(), readMusicXml(xml).score.withPlainIds())
        // Words without extra whitespace aren't marked.
        assertTrue("<part-name>Piano</part-name>" in everything().toMusicXml())
    }

    @Test
    fun `a part's MIDI instrument is written, counted from 1, and read back`() {
        val violin = Part(
            ElementId("p"),
            "Violin",
            listOf(Measure.singleStaff(ElementId("m"), listOf(measureRest()), Clef.TREBLE)),
            midiProgram = 40,
        )
        val score = Score(ScoreMetadata(), listOf(violin))
        val xml = score.toMusicXml()
        assertTrue("<midi-program>41</midi-program>" in xml, xml)
        assertTrue("""<score-instrument id="P1-I1">""" in xml, xml)
        assertTrue("<instrument-name>Violin</instrument-name>" in xml, xml)
        assertEquals(40, readMusicXml(xml).score.parts.single().midiProgram)
        // A part without one is written without.
        assertTrue("midi-instrument" !in everything().toMusicXml())
    }

    @Test
    fun `the first page's text is written as positioned credits`() {
        // Other apps lay out the first page from credits. Without them, MuseScore and Dorico each drop a title.
        val xml = everything().toMusicXml()
        val credits = Regex(
            """<credit-type>([a-z]+)</credit-type>\s*<credit-words default-x="(\d+)" default-y="(\d+)"[^>]*>""",
        ).findAll(xml).associate { it.groupValues[1] to (it.groupValues[2].toInt() to it.groupValues[3].toInt()) }
        assertEquals(listOf("title", "subtitle", "composer", "lyricist", "rights"), credits.keys.toList())
        val (titleX, titleY) = credits.getValue("title")
        assertEquals(titleX, credits.getValue("subtitle").first, "title and subtitle share a centre")
        assertTrue(titleY > credits.getValue("subtitle").second, "the subtitle is below the title")
        assertTrue(credits.getValue("lyricist").first < titleX && titleX < credits.getValue("composer").first)
        assertTrue(credits.getValue("rights").second < credits.getValue("composer").second, "copyright at the foot")
        assertTrue("<page-height>" in xml && """<credit page="1">""" in xml)
        // The header says the same, so the credits read back without warnings or changes.
        assertEquals(emptyList(), readMusicXml(xml).warnings)
    }

    @Test
    fun `an empty title page writes no credits`() {
        assertTrue("<credit" !in Score(ScoreMetadata(), emptyList()).toMusicXml())
    }

    @Test
    fun `a tempo mark with only text comes back as text`() {
        val tempo = Direction(id(), 0, DirectionContent.Tempo("Allegro"))
        val score = Score(
            ScoreMetadata(),
            listOf(
                Part(
                    id(),
                    "Violin",
                    listOf(
                        Measure.singleStaff(id(), listOf(measureRest()), Clef.TREBLE).copy(directions = listOf(tempo)),
                    ),
                ),
            ),
        )
        val content = readMusicXml(score.toMusicXml()).score.parts[0].measures[0].directions.single().content
        assertEquals(DirectionContent.Text("Allegro"), content)
    }

    @Test
    fun `the file is MusicXML 4 with the smallest divisions and the accidentals soscore draws`() {
        val xml = everything().toMusicXml()
        assertTrue(xml.startsWith("<?xml version="), xml.take(80))
        assertTrue("""<!DOCTYPE score-partwise PUBLIC "-//Recordare//DTD MusicXML 4.0 Partwise//EN"""" in xml)
        assertTrue("""<score-partwise version="4.0">""" in xml)
        val divisions = Regex("""<divisions>(\d+)</divisions>""").findAll(xml).map { it.groupValues[1] }.toList()
        assertEquals(
            listOf("4", "24"),
            divisions,
            "piano: an mf a dotted eighth in needs 16ths; flute: 32nd notes and triplet eighths, a third of a 32nd",
        )
        // In C minor (3 flats) the chord's E flat needs no sign. In E major (4 sharps) the G natural needs one, once,
        // and so does the F double sharp. The flute's B natural in C minor needs one.
        assertEquals(
            listOf("natural", "double-sharp", "natural"),
            Regex("<accidental>([a-z-]+)</accidental>").findAll(xml).map {
                it.groupValues[1]
            }.toList(),
        )
        assertTrue("""<measure number="0" implicit="yes">""" in xml)
        assertEquals(2, Regex("""<tie type="stop" ?/>""").findAll(xml).count())
    }
}
