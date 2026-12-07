package org.soscore.musicxml

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import org.soscore.model.Articulation
import org.soscore.model.Barline
import org.soscore.model.Clef
import org.soscore.model.DirectionContent
import org.soscore.model.Duration
import org.soscore.model.DynamicMark
import org.soscore.model.ElementId
import org.soscore.model.Ending
import org.soscore.model.Event
import org.soscore.model.KeyMode
import org.soscore.model.KeySignature
import org.soscore.model.Note
import org.soscore.model.NoteEvent
import org.soscore.model.NoteValue
import org.soscore.model.Pitch
import org.soscore.model.Placement
import org.soscore.model.RestEvent
import org.soscore.model.Score
import org.soscore.model.Slur
import org.soscore.model.Slurs
import org.soscore.model.Step
import org.soscore.model.TimeSignature
import org.soscore.model.TimeSymbol
import org.soscore.model.Tuplet

class MusicXmlReaderTest {

    private fun read(xml: String): ImportResult {
        var n = 0
        return MusicXmlReader(newId = { ElementId("e${n++}") }).read(xml.byteInputStream())
    }

    /** A one-part score-partwise document with [measures] (each the inside of a `<measure>`). */
    private fun doc(vararg measures: String, partList: String = PART_LIST, header: String = ""): String = """
        <?xml version="1.0" encoding="UTF-8" standalone="no"?>
        <!DOCTYPE score-partwise PUBLIC "-//Recordare//DTD MusicXML 4.0 Partwise//EN"
            "http://www.musicxml.org/dtds/partwise.dtd">
        <score-partwise version="4.0">
          $header
          $partList
          <part id="P1">
            ${measures.mapIndexed { i, m -> "<measure number=\"${i + 1}\">$m</measure>" }.joinToString("\n")}
          </part>
        </score-partwise>
    """.trim()

    private fun note(step: String, octave: Int, type: String, duration: Int, extra: String = "") =
        "<note><pitch><step>$step</step><octave>$octave</octave></pitch><duration>$duration</duration>" +
            "<voice>1</voice><type>$type</type>$extra</note>"

    private fun rest(type: String, duration: Int, extra: String = "") =
        "<note><rest/><duration>$duration</duration><voice>1</voice><type>$type</type>$extra</note>"

    private fun attributes(inner: String = "", divisions: Int = 1) =
        "<attributes><divisions>$divisions</divisions>$inner</attributes>"

    private fun time(beats: Int, beatType: Int, symbol: String? = null): String {
        val attribute = symbol?.let { """ symbol="$it"""" }.orEmpty()
        return "<time$attribute><beats>$beats</beats><beat-type>$beatType</beat-type></time>"
    }

    private fun Score.staff(measure: Int, staff: Int = 0): List<Event> = parts[0].measures[measure].staves[staff].events

    private fun Event.pitches(): List<Pitch> = (this as NoteEvent).notes.map { it.pitch }

    @Test
    fun `reads titles, creators and part names`() {
        val header = """
            <work><work-title>Sonata</work-title></work>
            <movement-title>Allegro</movement-title>
            <identification>
              <creator type="composer">C. Composer</creator>
              <creator type="lyricist">L. Lyricist</creator>
              <encoding><software>Somewhere</software></encoding>
            </identification>
        """
        val partList = """<part-list><score-part id="P1"><part-name>Flute</part-name>
            <part-abbreviation>Fl.</part-abbreviation></score-part></part-list>"""
        val score = read(doc(rest("whole", 4), partList = partList, header = header)).score
        assertEquals("Sonata", score.metadata.title)
        assertEquals("Allegro", score.metadata.subtitle)
        assertEquals("C. Composer", score.metadata.composer)
        assertEquals("L. Lyricist", score.metadata.lyricist)
        assertEquals("Flute", score.parts[0].name)
        assertEquals("Fl.", score.parts[0].abbreviation)

        val movementOnly = read(doc(rest("whole", 4), header = "<movement-title>Étude</movement-title>")).score
        assertEquals("Étude", movementOnly.metadata.title)
        assertEquals("", movementOnly.metadata.subtitle)
    }

    @Test
    fun `a part's first MIDI instrument is kept, counted from 0, and a part without one has none`() {
        val partList = """<part-list><score-part id="P1"><part-name>Flute</part-name>
            <score-instrument id="P1-I1"><instrument-name>Flute</instrument-name></score-instrument>
            <score-instrument id="P1-I2"><instrument-name>Piccolo</instrument-name></score-instrument>
            <midi-instrument id="P1-I1"><midi-channel>1</midi-channel><midi-program>74</midi-program></midi-instrument>
            <midi-instrument id="P1-I2"><midi-program>73</midi-program></midi-instrument>
            </score-part></part-list>"""
        assertEquals(73, read(doc(rest("whole", 4), partList = partList)).score.parts[0].midiProgram)
        assertEquals(null, read(doc(rest("whole", 4))).score.parts[0].midiProgram)
        // A number out of General MIDI's range is let go.
        val wrong = partList.replace(">74<", ">200<").replace(">73<", ">0<")
        assertEquals(null, read(doc(rest("whole", 4), partList = wrong)).score.parts[0].midiProgram)
    }

    @Test
    fun `reads notes, chords, dots, accidentals, ties and rests`() {
        val m = """
            ${attributes("<key><fifths>2</fifths></key>${time(4, 4)}<clef><sign>G</sign><line>2</line></clef>", 2)}
            ${note("F", 4, "quarter", 3, "<dot/>").replace("<step>F</step>", "<step>F</step><alter>1</alter>")}
            ${note("A", 4, "eighth", 1, "<tie type=\"start\"/>")}
            ${note("A", 4, "quarter", 2)}
            ${note("C", 5, "quarter", 2, "").replace("<note>", "<note><chord/>")}
            ${rest("quarter", 2)}
        """
        val result = read(doc(m))
        val measure = result.score.parts[0].measures[0]
        assertEquals(KeySignature(2), measure.key)
        assertEquals(TimeSignature(4, 4), measure.time)
        assertEquals(Clef.TREBLE, measure.staves[0].clef)

        val events = result.score.staff(0)
        assertEquals(4, events.size)
        assertEquals(Duration(NoteValue.QUARTER, dots = 1), events[0].duration)
        assertEquals(listOf(Pitch(Step.F, 4, Pitch.SHARP)), events[0].pitches())
        assertEquals(Note(Pitch(Step.A, 4), tiedToNext = true), (events[1] as NoteEvent).notes.single())
        assertEquals(listOf(Pitch(Step.A, 4), Pitch(Step.C, 5)), events[2].pitches())
        assertEquals(RestEvent(events[3].id, Duration.QUARTER), events[3])
        assertEquals(TimeSignature(4, 4).measureTicks, measure.ticks)
        assertEquals(emptyList(), result.warnings)
    }

    @Test
    fun `clef, key and time are recorded only where they change`() {
        val attrs = """<attributes><divisions>1</divisions><key><fifths>-3</fifths><mode>minor</mode></key>
            <time symbol="common"><beats>4</beats><beat-type>4</beat-type></time>
            <clef><sign>F</sign><line>4</line></clef></attributes>"""
        val score = read(doc(attrs + rest("whole", 4), attrs + rest("whole", 4))).score
        val (first, second) = score.parts[0].measures
        assertEquals(KeySignature(-3, KeyMode.MINOR), first.key)
        assertEquals(TimeSignature.COMMON, first.time)
        assertEquals(Clef.BASS, first.staves[0].clef)
        assertEquals(null, second.key)
        assertEquals(null, second.time)
        assertEquals(null, second.staves[0].clef)
    }

    @Test
    fun `a grand staff puts each note on its staff`() {
        val m = """
            <attributes><divisions>1</divisions><staves>2</staves>
              <clef number="1"><sign>G</sign><line>2</line></clef><clef number="2"><sign>F</sign><line>4</line></clef>
            </attributes>
            ${note("E", 5, "half", 2, "<staff>1</staff>")}${note("D", 5, "half", 2, "<staff>1</staff>")}
            <backup><duration>4</duration></backup>
            ${note("C", 3, "whole", 4, "<staff>2</staff>").replace("<voice>1</voice>", "<voice>5</voice>")}
        """
        val score = read(doc(m)).score
        assertEquals(2, score.parts[0].staves)
        val staves = score.parts[0].measures[0].staves
        assertEquals(listOf(Clef.TREBLE, Clef.BASS), staves.map { it.clef })
        assertEquals(listOf(Pitch(Step.E, 5), Pitch(Step.D, 5)), staves[0].events.flatMap { it.pitches() })
        assertEquals(listOf(Pitch(Step.C, 3)), staves[1].events.flatMap { it.pitches() })
    }

    @Test
    fun `a grand staff with an empty staff gets a measure rest there`() {
        val m = attributes("<staves>2</staves>") + note("C", 5, "whole", 4, "<staff>1</staff>")
        val staves = read(doc(m)).score.parts[0].measures[0].staves
        assertEquals(listOf(Clef.TREBLE, Clef.BASS), staves.map { it.clef }, "the first measure always has clefs")
        assertEquals(RestEvent(staves[1].events[0].id, Duration.WHOLE, fullMeasure = true), staves[1].events.single())
    }

    @Test
    fun `measure rests fill the measure whatever the time`() {
        val threeFour = attributes(time(3, 4))
        val score = read(
            doc(
                threeFour + """<note><rest measure="yes"/><duration>3</duration><type>whole</type></note>""",
                "<note><rest/><duration>3</duration><voice>1</voice></note>",
            ),
        ).score
        for (i in 0..1) {
            val rest = score.staff(i).single() as RestEvent
            assertTrue(rest.fullMeasure, "measure ${i + 1}")
        }
    }

    @Test
    fun `an incomplete first measure is a pickup`() {
        val xml = doc(attributes() + note("G", 4, "quarter", 1), note("C", 5, "whole", 4))
            .replace("""<measure number="1">""", """<measure number="0" implicit="yes">""")
        val measures = read(xml).score.parts[0].measures
        assertTrue(measures[0].pickup)
        assertEquals(1, measures[0].staves[0].events.size, "a pickup isn't filled out with rests")
        assertEquals(false, measures[1].pickup)
    }

    @Test
    fun `reads dynamics, text and tempo marks`() {
        val m = """
            <attributes><divisions>2</divisions></attributes>
            <direction placement="above"><direction-type><words>Allegro</words></direction-type>
              <direction-type>
                <metronome><beat-unit>quarter</beat-unit><per-minute>120</per-minute></metronome>
              </direction-type>
              <sound tempo="120"/></direction>
            <direction placement="below"><direction-type><dynamics><f/></dynamics></direction-type></direction>
            ${note("C", 5, "half", 4)}
            <direction><direction-type><words>dolce</words></direction-type><offset>1</offset></direction>
            ${note("C", 5, "half", 4)}
        """
        val directions = read(doc(m)).score.parts[0].measures[0].directions
        assertEquals(
            listOf(
                DirectionContent.Tempo("Allegro", Duration.QUARTER, 120),
                DirectionContent.Dynamic(DynamicMark.F),
                DirectionContent.Text("dolce"),
            ),
            directions.map { it.content },
        )
        assertEquals(listOf(0, 0, 2400), directions.map { it.offset }, "dolce is a half note plus an eighth in")
        assertEquals(listOf(Placement.ABOVE, Placement.BELOW, null), directions.map { it.placement })
    }

    @Test
    fun `reads repeats, double and final barlines`() {
        val left = """<barline location="left"><bar-style>heavy-light</bar-style>
            <repeat direction="forward"/></barline>"""
        val right = { style: String, repeat: String ->
            """<barline location="right"><bar-style>$style</bar-style>$repeat</barline>"""
        }
        val measures = read(
            doc(
                "<attributes><divisions>1</divisions></attributes>" + left + rest("whole", 4) +
                    right("light-heavy", "<repeat direction=\"backward\"/>"),
                rest("whole", 4) + right("light-light", ""),
                rest("whole", 4) + right("light-heavy", ""),
                rest("whole", 4),
            ),
        ).score.parts[0].measures
        assertEquals(listOf(true, false, false, false), measures.map { it.startRepeat })
        assertEquals(
            listOf(Barline.REPEAT_END, Barline.DOUBLE, Barline.FINAL, Barline.REGULAR),
            measures.map { it.endBarline },
        )
    }

    @Test
    fun `other voices are left out, with a warning`() {
        val m = """
            <attributes><divisions>1</divisions></attributes>
            ${note("F", 5, "half", 2)}${note("G", 5, "half", 2)}
            <backup><duration>4</duration></backup>
            ${note("C", 4, "whole", 4).replace("<voice>1</voice>", "<voice>2</voice>")}
        """
        val result = read(doc(m))
        assertEquals(listOf(Pitch(Step.F, 5), Pitch(Step.G, 5)), result.score.staff(0).flatMap { it.pitches() })
        assertEquals(
            listOf(
                "Second and later voices on a staff were left out, and only the first voice was kept: " +
                    "Piano, measure 1.",
            ),
            result.warnings.map { it.message },
        )
    }

    private fun modification(actual: Int, normal: Int, normalType: String? = null) =
        "<time-modification><actual-notes>$actual</actual-notes><normal-notes>$normal</normal-notes>" +
            normalType?.let { "<normal-type>$it</normal-type>" }.orEmpty() + "</time-modification>"

    @Test
    fun `triplets and other tuplets are read, each note in its tuplet`() {
        val triplet = modification(3, 2)
        val m = """
            <attributes><divisions>15</divisions></attributes>
            ${listOf("C", "D", "E").joinToString("") { note(it, 5, "eighth", 5, triplet) }}
            ${note("F", 5, "quarter", 10, modification(3, 2, "eighth"))}${rest("eighth", 5, triplet)}
            ${List(5) { note("G", 5, "16th", 3, modification(5, 4)) }.joinToString("")}
            ${note("A", 5, "quarter", 15)}
        """
        val result = read(doc(m))
        assertEquals(emptyList(), result.warnings)
        val eighths = Tuplet.triplet(NoteValue.EIGHTH)
        assertEquals(
            List(3) { Duration(NoteValue.EIGHTH, tuplet = eighths) } +
                Duration(NoteValue.QUARTER, tuplet = eighths) +
                Duration(NoteValue.EIGHTH, tuplet = eighths) +
                List(5) { Duration(NoteValue.SIXTEENTH, tuplet = Tuplet(5, 4, NoteValue.SIXTEENTH)) } +
                Duration.QUARTER,
            result.score.staff(0).map { it.duration },
        )
        assertEquals(TimeSignature.FOUR_FOUR.measureTicks, result.score.parts[0].measures[0].ticks)
    }

    @Test
    fun `tuplets SOScore can't show, such as septuplets, are replaced by rests, with a warning`() {
        val septuplet = modification(7, 4)
        val m = """
            <attributes><divisions>7</divisions></attributes>
            ${List(7) { note("C", 5, "16th", 1, septuplet) }.joinToString("")}
            ${note("D", 5, "quarter", 7)}${note("E", 5, "half", 14)}
        """
        val result = read(doc(m))
        val events = result.score.staff(0)
        // A septuplet's notes don't land on whole ticks, so its time is filled with rests, as near as can be.
        assertTrue(events.takeWhile { it is RestEvent }.isNotEmpty(), "rests in the septuplet's time")
        assertEquals(
            listOf(Pitch(Step.D, 5), Pitch(Step.E, 5)),
            events.dropWhile { it is RestEvent }.flatMap { it.pitches() },
        )
        assertEquals(
            listOf("Tuplets SOScore can't show yet, such as septuplets, were replaced by rests: Piano, measure 1."),
            result.warnings.map { it.message },
        )
    }

    @Test
    fun `endings are read from where they start to where they stop, with their numbers`() {
        fun barline(location: String, inner: String) = """<barline location="$location">$inner</barline>"""
        val m1 = attributes() + note("C", 5, "whole", 4)
        val m2 = barline("left", """<ending number="1, 2" type="start"/>""") + note("D", 5, "whole", 4) +
            barline("right", """<bar-style>light-heavy</bar-style><repeat direction="backward"/>""") +
            barline("right", """<ending number="1, 2" type="stop"/>""")
        val m3 = barline("left", """<ending number="3" type="start"/>""") + note("E", 5, "whole", 4) +
            barline("right", """<ending number="3" type="discontinue"/>""")
        val m4 = note("F", 5, "whole", 4)
        val result = read(doc(m1, m2, m3, m4))
        assertEquals(emptyList(), result.warnings)
        val measures = result.score.parts[0].measures
        assertEquals(listOf(null, Ending(listOf(1, 2)), Ending(listOf(3)), null), measures.map { it.ending })
        assertEquals(Barline.REPEAT_END, measures[1].endBarline, "a barline with only an ending keeps the repeat")
    }

    private fun wedge(type: String, number: Int = 1) =
        """<direction><direction-type><wedge type="$type" number="$number"/></direction-type></direction>"""

    @Test
    fun `hairpins are read from their start to their stop, across barlines, by number`() {
        // A crescendo from beat 2 of measure 1 to beat 2 of measure 2, and a diminuendo, number 2, inside it.
        val m1 = attributes() + note("C", 5, "quarter", 1) + wedge("crescendo") + note("D", 5, "quarter", 1) +
            wedge("diminuendo", 2) + note("E", 5, "quarter", 1) + wedge("stop", 2) + note("F", 5, "quarter", 1)
        val m2 = note("G", 5, "quarter", 1) + wedge("stop") + note("A", 5, "half", 2) +
            "<direction><direction-type><dynamics><sfz/><fp/><ppp/><fff/><sf/><rfz/></dynamics>" +
            "</direction-type></direction>" +
            note("B", 5, "quarter", 1)
        val result = read(doc(m1, m2))
        assertEquals(emptyList(), result.warnings)
        val directions = result.score.parts[0].measures[0].directions
        val q = Duration.QUARTER.ticks
        assertEquals(listOf(q, 2 * q), directions.map { it.offset })
        assertEquals(
            listOf(DirectionContent.Hairpin(true, 4 * q), DirectionContent.Hairpin(false, q)),
            directions.map { it.content },
        )
        val marks = result.score.parts[0].measures[1].directions.map { (it.content as DirectionContent.Dynamic).mark }
        assertEquals(
            listOf(DynamicMark.SFZ, DynamicMark.FP, DynamicMark.PPP, DynamicMark.FFF, DynamicMark.SF, DynamicMark.RFZ),
            marks,
        )
    }

    @Test
    fun `a stop on another staff stops the hairpin with its whole number, 1 not 11`() {
        fun wedge(type: String, number: Int, staff: Int) =
            wedge(type, number).replace("</direction-type>", "</direction-type><staff>$staff</staff>")
        // Number 11 on the upper staff, and number 1 on the lower; the stop for 1 is on the upper staff.
        val m = attributes("<staves>2</staves>") + wedge("crescendo", 11, 1) + note("C", 5, "quarter", 1) +
            wedge("diminuendo", 1, 2) + note("D", 5, "quarter", 1) + wedge("stop", 1, 1) +
            note("E", 5, "quarter", 1) + wedge("stop", 11, 1) + note("F", 5, "quarter", 1)
        val result = read(doc(m))
        assertEquals(emptyList(), result.warnings)
        val q = Duration.QUARTER.ticks
        val directions = result.score.parts[0].measures[0].directions
        assertEquals(
            listOf(
                Triple(0, 0, DirectionContent.Hairpin(true, 3 * q)),
                Triple(1, q, DirectionContent.Hairpin(false, q)),
            ),
            directions.map { Triple(it.staff, it.offset, it.content) },
        )
    }

    @Test
    fun `a hairpin without a stop is left out with a warning`() {
        val m = attributes() + wedge("crescendo") + note("C", 5, "whole", 4)
        val result = read(doc(m))
        assertEquals(emptyList(), result.score.parts[0].measures[0].directions)
        assertEquals(listOf("Hairpins without an end were left out"), result.warnings.map { it.what })
    }

    private fun marks(vararg names: String, fermata: Boolean = false) = "<notations>" +
        (if (names.isEmpty()) "" else "<articulations>${names.joinToString("") { "<$it/>" }}</articulations>") +
        (if (fermata) "<fermata type=\"upright\"/>" else "") + "</notations>"

    @Test
    fun `articulations and fermatas are read onto their note, a chord's from any of its notes`() {
        // The reader takes a chord's notes by their <chord/>, wherever it is.
        val chord = note("C", 4, "half", 2, marks("staccato")) +
            note("E", 4, "half", 2, "<chord/>" + marks("strong-accent", fermata = true))
        val m = attributes() + note("D", 5, "quarter", 1, marks("tenuto", "accent", "staccatissimo")) +
            rest("quarter", 1, marks(fermata = true)) + chord
        val result = read(doc(m))
        assertEquals(emptyList(), result.warnings)
        val (d, rest, c) = result.score.staff(0)
        assertEquals(setOf(Articulation.TENUTO, Articulation.ACCENT, Articulation.STACCATISSIMO), d.articulations)
        assertEquals(setOf(Articulation.FERMATA), rest.articulations)
        assertEquals(setOf(Articulation.STACCATO, Articulation.MARCATO, Articulation.FERMATA), c.articulations)
    }

    @Test
    fun `other articulations, and articulations on rests, are left out with a warning`() {
        val m = attributes() + note("D", 5, "half", 2, marks("spiccato", "accent")) +
            rest("half", 2, marks("staccato", fermata = true))
        val result = read(doc(m))
        val (d, rest) = result.score.staff(0)
        assertEquals(setOf(Articulation.ACCENT), d.articulations)
        assertEquals(setOf(Articulation.FERMATA), rest.articulations)
        assertEquals(
            listOf(
                "Articulations other than staccato, staccatissimo, tenuto, accent and marcato, such as breath marks, " +
                    "were left out",
                "Articulations on rests were left out",
            ),
            result.warnings.map { it.what },
        )
    }

    private fun slur(type: String, number: Int = 1) = """<notations><slur type="$type" number="$number"/></notations>"""

    @Test
    fun `slurs are read onto the note they start from, across barlines, paired by number`() {
        val m1 = attributes() + note("C", 5, "half", 2, slur("start")) + note("D", 5, "half", 2)
        // A second slur, number 2, starts where the first ends: an elision.
        val m2 = note("E", 5, "half", 2, slur("stop") + slur("start", 2)) + note("F", 5, "half", 2, slur("stop", 2))
        val result = read(doc(m1, m2))
        assertEquals(emptyList(), result.warnings)
        val (c, d) = result.score.staff(0).map { it as NoteEvent }
        val (e, f) = result.score.staff(1).map { it as NoteEvent }
        assertEquals(e.id, c.slurTo)
        assertEquals(null, d.slurTo)
        assertEquals(f.id, e.slurTo)
        assertEquals(listOf(Slur(c.id, e.id), Slur(e.id, f.id)), Slurs.of(result.score.parts[0], 0))
    }

    @Test
    fun `a slur stop with no start is warned of, but not one each chord note marks`() {
        // A stop with no slur open: the slur's start is missing.
        val missing = read(doc(attributes() + note("C", 5, "half", 2) + note("D", 5, "half", 2, slur("stop"))))
        assertEquals(
            listOf(
                "Slurs between staves, on rests, crossing another slur, or without a start or end were left out: " +
                    "Piano, measure 1.",
            ),
            missing.warnings.map { it.message },
        )
        // A slur to a chord whose notes each mark its stop is one slur, without a warning.
        val chord = attributes() + note("C", 5, "half", 2, slur("start")) + note("E", 5, "half", 2, slur("stop")) +
            note("G", 5, "half", 2, "<chord/>" + slur("stop"))
        val result = read(doc(chord))
        assertEquals(emptyList(), result.warnings)
        val (c, e) = result.score.staff(0).map { it.id }
        assertEquals(listOf(Slur(c, e)), Slurs.of(result.score.parts[0], 0))
    }

    @Test
    fun `slurs may nest, but those crossing another, or on rests, are left out with a warning`() {
        // C to F, with D to E inside it; E to G would cross C to F; G to the rest is on a rest.
        val m = attributes() + note("C", 5, "eighth", 1, slur("start")) + note("D", 5, "eighth", 1, slur("start", 2)) +
            note("E", 5, "eighth", 1, slur("stop", 2) + slur("start", 3)) + note("F", 5, "eighth", 1, slur("stop")) +
            note("G", 5, "eighth", 1, slur("stop", 3) + slur("start")) + rest("eighth", 1, slur("stop")) +
            rest("quarter", 2)
        val result = read(doc(m))
        val ids = result.score.staff(0).map { it.id }
        assertEquals(listOf(Slur(ids[0], ids[3]), Slur(ids[1], ids[2])), Slurs.of(result.score.parts[0], 0))
        assertEquals(null, (result.score.staff(0)[2] as NoteEvent).slurTo, "a slur not shown isn't kept")
        assertEquals(
            listOf(
                "Slurs between staves, on rests, crossing another slur, or without a start or end were left out: " +
                    "Piano, measure 1.",
            ),
            result.warnings.map { it.message },
        )
    }

    @Test
    fun `markings outside the v1 scope are reported once per kind, with where they were`() {
        val trill = "<notations><ornaments><trill-mark/></ornaments></notations>"
        val measures = (1..8).map { note("C", 5, "whole", 4, trill) }.toTypedArray()
        measures[0] = "<attributes><divisions>1</divisions></attributes>" + measures[0]
        val partList = """<part-list><score-part id="P1"><part-name>Oboe</part-name></score-part></part-list>"""
        val result = read(doc(*measures, partList = partList))
        assertEquals(
            listOf("Ornaments, such as trills, were left out: Oboe, measures 1, 2, 3, 4, 5 and 3 more."),
            result.warnings.map { it.message },
        )
    }

    @Test
    fun `a clef change partway through a measure moves to the next measure`() {
        val m1 = """<attributes><divisions>1</divisions></attributes>${note("C", 5, "half", 2)}
            <attributes><clef><sign>F</sign><line>4</line></clef></attributes>${note("C", 3, "half", 2)}"""
        val result = read(doc(m1, note("C", 3, "whole", 4)))
        val measures = result.score.parts[0].measures
        assertEquals(Clef.TREBLE, measures[0].staves[0].clef)
        assertEquals(Clef.BASS, measures[1].staves[0].clef)
        assertEquals(1, result.warnings.size)
    }

    @Test
    fun `files that aren't MusicXML give a plain message`() {
        val notXml = assertFailsWith<MusicXmlException> { read("<html><body>hi</body></html>") }
        assertEquals("This file isn't MusicXML.", notXml.message)
        val damaged = assertFailsWith<MusicXmlException> { read(doc(rest("whole", 4)).dropLast(40)) }
        assertTrue(damaged.message!!.startsWith("The file"), damaged.message)
        assertFailsWith<MusicXmlException> { read("") }
    }

    @Test
    fun `a huge gap is refused before it is filled with rests`() {
        // With divisions 1, this forward is a million quarter notes: 250,000 whole rests if filled.
        val gap = "<forward><duration>1000000</duration></forward>"
        val e = assertFailsWith<MusicXmlException> { read(doc(attributes() + note("C", 4, "quarter", 1) + gap)) }
        assertEquals("The file can't be opened: measure 1 of Piano is far longer than any real measure.", e.message)
        // Many forwards that are each allowed, but add up to too much, are refused too.
        val steps = "<forward><duration>200</duration></forward>".repeat(2)
        assertFailsWith<MusicXmlException> { read(doc(attributes() + steps)) }
        // So are durations that aren't numbers, which would otherwise crash.
        val notANumber = "<forward><duration>NaN</duration></forward>"
        val nan = assertFailsWith<MusicXmlException> { read(doc(attributes() + notANumber)) }
        assertTrue(nan.message!!.startsWith("The file is damaged"), nan.message)
    }

    @Test
    fun `numbers that aren't numbers give a plain message, not a crash`() {
        // toDoubleOrNull accepts NaN and Infinity, which would crash rounding or make every length zero.
        val cases = listOf(
            "a length" to rest("whole", 4).replace("<duration>4<", "<duration>NaN<"),
            "a length" to "<forward><duration>Infinity</duration></forward>",
            "an accidental" to note("C", 4, "whole", 4).replace("<step>C</step>", "<step>C</step><alter>NaN</alter>"),
            "a note-length setting" to "<attributes><divisions>Infinity</divisions></attributes>",
            "a length" to
                "<direction><direction-type><words>x</words></direction-type><offset>NaN</offset></direction>",
        )
        for ((what, measure) in cases) {
            val e = assertFailsWith<MusicXmlException>(measure) { read(doc(attributes() + measure)) }
            assertEquals("The file is damaged: measure 1 of Piano has $what that isn't a number.", e.message)
        }
    }

    @Test
    fun `octaves that don't exist are moved into range`() {
        val result = read(doc(attributes() + note("C", 2_000_000_000, "whole", 4)))
        assertEquals(Pitch(Step.C, 9), result.score.staff(0).single().pitches().single())
        assertEquals("Notes in octaves that don't exist were moved into range", result.warnings.single().what)
    }

    @Test
    fun `the longest measure allowed still reads, and backing up past the start is harmless`() {
        val longest = note("C", 4, "quarter", 1) + "<forward><duration>255</duration></forward>"
        val measure = read(doc(attributes() + longest)).score.parts[0].measures[0]
        assertEquals(PartReader.MAX_MEASURE_TICKS, measure.ticks, "a quarter note, then rests to 64 whole notes")
        // Some files back up further than the measure is long; the cursor stops at the start.
        val backup = "<backup><duration>1000000000</duration></backup>"
        val result = read(doc(attributes() + note("C", 4, "whole", 4) + backup + note("E", 4, "whole", 4, "<chord/>")))
        assertEquals(Duration.WHOLE.ticks, result.score.parts[0].measures[0].ticks)
    }

    @Test
    fun `whitespace in words is kept where the file asks, on the element or one around it`() {
        fun words(attributes: String = "") = "<direction><direction-type><words$attributes>  dolce</words>" +
            "</direction-type></direction>"
        fun text(xml: String) =
            (read(xml).score.parts[0].measures[0].directions.single().content as DirectionContent.Text).text

        assertEquals("dolce", text(doc(attributes() + words())), "trimmed by default")
        assertEquals("  dolce", text(doc(attributes() + words(""" xml:space="preserve""""))))
        // Inherited from the part, or from the root, which are outside the tree read for each measure.
        val inPart = doc(
            attributes() + words(),
        ).replace("""<part id="P1">""", """<part id="P1" xml:space="preserve">""")
        assertEquals("  dolce", text(inPart))
        val inRoot = doc(attributes() + words())
            .replace("""<score-partwise version="4.0">""", """<score-partwise version="4.0" xml:space="preserve">""")
        assertEquals("  dolce", text(inRoot))
        // An element can switch back to the default.
        assertEquals("dolce", text(inPart.replace("<words>", """<words xml:space="default">""")))
        // Numbers and names are read trimmed whatever xml:space says.
        val spaced = inPart.replace("<divisions>1</divisions>", "<divisions> 1 </divisions>")
            .replace("</attributes>", "</attributes>" + rest("whole", 4).replace("<duration>4<", "<duration> 4 <"))
        assertEquals(Duration.WHOLE, read(spaced).score.staff(0).single().duration)
    }

    @Test
    fun `deeply nested tags don't exhaust the stack`() {
        // Thousands of nested tags inside a marking soscore doesn't keep: read without recursion, then left out.
        fun nested(depth: Int) = "<x>".repeat(depth) + "</x>".repeat(depth)
        val result = read(doc(attributes() + rest("whole", 4) + nested(50_000)))
        assertTrue(result.warnings.single().message.startsWith("Other markings were left out"))
        // Beyond what any measure holds, nested or not, the file is refused with a plain message.
        val tooDeep = assertFailsWith<MusicXmlException> { read(doc(attributes() + nested(200_000))) }
        assertTrue(tooDeep.message!!.startsWith("The file can't be opened"), tooDeep.message)
        val tooWide = assertFailsWith<MusicXmlException> { read(doc(attributes() + "<x/>".repeat(200_000))) }
        assertEquals(tooDeep.message, tooWide.message)
    }

    @Test
    fun `a score with too many elements is refused`() {
        val measures = Array(10) { rest("whole", 4) }
        var n = 0
        val reader = MusicXmlReader(newId = { ElementId("e${n++}") }, maxElements = 15)
        val e = assertFailsWith<MusicXmlException> { reader.read(doc(*measures).byteInputStream()) }
        assertTrue(e.message!!.startsWith("The file is too large to open"), e.message)
        // The same score opens with room to spare: a part, and a measure and a rest for each of 10 measures.
        n = 0
        MusicXmlReader(newId = { ElementId("e${n++}") }, maxElements = 21).read(doc(*measures).byteInputStream())
    }

    @Test
    fun `cut time and odd symbols`() {
        val cut = attributes(time(2, 2, "cut"))
        assertEquals(
            TimeSignature(2, 2, TimeSymbol.CUT),
            read(doc(cut + rest("whole", 4))).score.parts[0].measures[0].time,
        )
        val wrong = attributes(time(3, 4, "common"))
        assertEquals(TimeSignature(3, 4), read(doc(wrong + rest("half", 2, "<dot/>"))).score.parts[0].measures[0].time)
    }

    @Test
    fun `a time signature with an absurd number of beats is left out`() {
        val result = read(doc(attributes(time(100_000_000, 4)) + note("C", 4, "quarter", 1)))
        assertEquals(null, result.score.parts[0].measures[0].time)
        assertTrue(result.warnings.any { it.message.startsWith("Unusual time signatures") }, result.warnings.toString())
    }

    @Test
    fun `losses that leave no other trace are still reported`() {
        val header = """<identification><creator type="composer">C</creator><creator type="arranger">A</creator>
            <rights>© Someone</rights></identification>"""
        val m1 = attributes() + note("C", 5, "whole", 4, "<accidental>quarter-sharp</accidental>") +
            """<barline location="right"><bar-style>light-heavy</bar-style><repeat direction="backward" times="3"/></barline>"""
        val composite =
            attributes("<time><beats>3</beats><beat-type>8</beat-type><beats>2</beats><beat-type>8</beat-type></time>")
        val result = read(doc(m1, composite + rest("whole", 4), header = header, partList = NAMELESS_PART))
        assertEquals(null, result.score.parts[0].measures[1].time, "a composite time isn't read as its first part")
        assertEquals("© Someone", result.score.metadata.copyright)
        assertEquals(
            listOf(
                "Credits other than composer and lyricist, such as arranger, were left out.",
                "Accidentals other than sharps, flats and naturals, such as quarter-tone signs, were left out: " +
                    "measure 1.",
                "Repeat counts, such as play 3 times, were left out: measure 1.",
                "Unusual time signatures, such as 3+2/8 or no time signature, were left out: measure 2.",
            ),
            result.warnings.map { it.message },
            "a part with no name is left out of the message",
        )
    }

    private companion object {
        const val NAMELESS_PART = """<part-list><score-part id="P1"><part-name></part-name></score-part></part-list>"""
        const val PART_LIST = """<part-list><score-part id="P1"><part-name>Piano</part-name></score-part></part-list>"""
    }
}
