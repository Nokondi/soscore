package org.soscore.musicxml

import kotlin.test.Test
import kotlin.test.assertEquals
import org.soscore.model.Arpeggio
import org.soscore.model.DirectionContent
import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.Glide
import org.soscore.model.Grace
import org.soscore.model.NoteEvent
import org.soscore.model.NoteValue
import org.soscore.model.Pitch
import org.soscore.model.Score
import org.soscore.model.Step

/** Reading arpeggios, glissandos and slides from MusicXML. */
class MarkingsReadingTest {
    private fun read(xml: String): ImportResult {
        var n = 0
        return MusicXmlReader(newId = { ElementId("e${n++}") }).read(xml.byteInputStream())
    }

    /** A one-part score-partwise document with [measures] (each the inside of a `<measure>`). */
    private fun doc(vararg measures: String): String = """
        <?xml version="1.0" encoding="UTF-8" standalone="no"?>
        <score-partwise version="4.0">
          <part-list><score-part id="P1"><part-name>Piano</part-name></score-part></part-list>
          <part id="P1">
            ${measures.mapIndexed { i, m -> """<measure number="${i + 1}">$m</measure>""" }.joinToString("\n")}
          </part>
        </score-partwise>
    """.trim()

    private fun note(step: String, octave: Int, type: String, duration: Int, extra: String = "") =
        "<note><pitch><step>$step</step><octave>$octave</octave></pitch><duration>$duration</duration>" +
            "<voice>1</voice><type>$type</type>$extra</note>"

    private fun Score.staff(measure: Int): List<Event> = parts[0].measures[measure].staves[0].events

    @Test
    fun `an arpeggio is read onto its chord from any of its notes, with its direction`() {
        fun arpeggiate(direction: String? = null) =
            "<notations><arpeggiate${direction?.let { """ direction="$it"""" }.orEmpty()}/></notations>"
        val plain = note("C", 4, "quarter", 1) + note("E", 4, "quarter", 1, "<chord/>" + arpeggiate())
        val up = note("C", 4, "quarter", 1, arpeggiate("up")) + note("G", 4, "quarter", 1, "<chord/>")
        val down =
            note("D", 4, "half", 2, arpeggiate("down")) + note("F", 4, "half", 2, "<chord/>" + arpeggiate("down"))
        val result = read(doc(ATTRIBUTES + plain + up + down))
        assertEquals(emptyList(), result.warnings)
        val arpeggios = result.score.staff(0).map { (it as NoteEvent).arpeggio }
        assertEquals(listOf(Arpeggio.PLAIN, Arpeggio.UP, Arpeggio.DOWN), arpeggios)
    }

    private fun glide(name: String, type: String, number: Int = 1, line: String? = null): String {
        val style = line?.let { """ line-type="$it"""" }.orEmpty()
        return """<notations><$name type="$type" number="$number"$style/></notations>"""
    }

    @Test
    fun `glissandos and slides are read onto the note they start from, going on to the next, across barlines`() {
        val m1 = ATTRIBUTES + note("C", 4, "half", 2, glide("glissando", "start")) +
            note("G", 4, "half", 2, glide("glissando", "stop") + glide("slide", "start"))
        val m2 = note("E", 4, "whole", 4, glide("slide", "stop"))
        val result = read(doc(m1, m2))
        assertEquals(emptyList(), result.warnings)
        val (c, g) = result.score.staff(0).map { it as NoteEvent }
        assertEquals(Glide.GLISSANDO, c.glide)
        assertEquals(Glide.SLIDE, g.glide)
        assertEquals(null, (result.score.staff(1).single() as NoteEvent).glide)
    }

    @Test
    fun `a glide that doesn't go on to the next note is left out, and another kind of line drawn as the usual one`() {
        val m = ATTRIBUTES + note("C", 4, "quarter", 1, glide("glissando", "start")) + note("D", 4, "quarter", 1) +
            note("E", 4, "quarter", 1, glide("glissando", "stop")) +
            note("F", 4, "quarter", 1, glide("slide", "start", line = "dashed"))
        val m2 = note("G", 4, "whole", 4, glide("slide", "stop", line = "dashed"))
        val result = read(doc(m, m2))
        assertEquals(listOf(null, null, null, Glide.SLIDE), result.score.staff(0).map { (it as NoteEvent).glide })
        assertEquals(
            listOf(
                "Glissandos and slides with another kind of line, such as dashed, were drawn with their usual line",
                "Glissandos and slides that don't go on to the next note were left out",
            ),
            result.warnings.map { it.what },
        )
    }

    @Test
    fun `grace notes are read onto the note they go before, a grace chord whole, and after-graces left out`() {
        fun grace(step: String, slash: Boolean, extra: String = "") =
            "<note><grace${if (slash) " slash=\"yes\"" else ""}/>$extra<pitch><step>$step</step><octave>5</octave>" +
                "</pitch><voice>1</voice><type>16th</type></note>"
        val m = ATTRIBUTES + grace("D", slash = true) + note("C", 5, "half", 2) + grace("E", slash = false) +
            grace("G", slash = false, extra = "<chord/>") + note("C", 5, "half", 2) + grace("F", slash = true)
        val result = read(doc(m))
        val (first, second) = result.score.staff(0).map { it as NoteEvent }
        assertEquals(listOf(Grace(listOf(Pitch(Step.D, 5)), NoteValue.SIXTEENTH, slashed = true)), first.graces)
        assertEquals(
            listOf(Grace(listOf(Pitch(Step.E, 5), Pitch(Step.G, 5)), NoteValue.SIXTEENTH, slashed = false)),
            second.graces,
        )
        assertEquals(
            listOf("Grace notes after a note, or before a rest, were left out"),
            result.warnings.map {
                it.what
            },
        )
    }

    @Test
    fun `pedals are read from going down to coming up, a change ending one and starting the next`() {
        fun pedal(type: String, extra: String = "") =
            """<direction><direction-type><pedal type="$type"$extra/></direction-type></direction>"""
        val m = ATTRIBUTES + pedal("start", """ line="yes" sign="no"""") + note("C", 3, "half", 2) +
            pedal("change") + note("D", 3, "half", 2) + pedal("stop")
        val result = read(doc(m))
        assertEquals(emptyList(), result.warnings)
        val q = org.soscore.model.Duration.QUARTER.ticks
        assertEquals(
            listOf(
                0 to DirectionContent.Pedal(2 * q, line = true, sign = false),
                // Without line or sign, MusicXML's defaults: Ped. and *, no line.
                2 * q to DirectionContent.Pedal(2 * q, line = false, sign = true),
            ),
            result.score.parts[0].measures[0].directions.map { it.offset to it.content },
        )
        val unended = read(doc(ATTRIBUTES + pedal("start") + note("C", 3, "whole", 4)))
        assertEquals(listOf("Pedal marks without an end were left out"), unended.warnings.map { it.what })
    }

    @Test
    fun `a pedal's line and sign default as MusicXML says, a line meaning no sign unless one is asked for`() {
        fun pedalOf(attributes: String): DirectionContent? {
            val start = """<direction><direction-type><pedal type="start"$attributes/></direction-type></direction>"""
            val stop = """<direction><direction-type><pedal type="stop"/></direction-type></direction>"""
            return read(doc(ATTRIBUTES + start + note("C", 3, "whole", 4) + stop))
                .score.parts[0].measures[0].directions.single().content
        }
        val whole = org.soscore.model.Duration.WHOLE.ticks
        assertEquals(DirectionContent.Pedal(whole, line = false, sign = true), pedalOf(""))
        assertEquals(DirectionContent.Pedal(whole, line = true, sign = false), pedalOf(""" line="yes""""))
        assertEquals(DirectionContent.Pedal(whole, line = true, sign = true), pedalOf(""" line="yes" sign="yes""""))
        assertEquals(DirectionContent.Pedal(whole, line = false, sign = true), pedalOf(""" line="no" sign="yes""""))
        // Neither asked for: drawn with Ped. and *, so it's still seen.
        assertEquals(DirectionContent.Pedal(whole, line = false, sign = true), pedalOf(""" sign="no""""))
    }

    private companion object {
        const val ATTRIBUTES = "<attributes><divisions>1</divisions></attributes>"
    }
}
