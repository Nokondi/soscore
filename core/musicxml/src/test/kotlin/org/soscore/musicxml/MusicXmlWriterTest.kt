package org.soscore.musicxml

import java.io.ByteArrayOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.soscore.model.Barline
import org.soscore.model.Clef
import org.soscore.model.Direction
import org.soscore.model.DirectionContent
import org.soscore.model.Duration
import org.soscore.model.DynamicMark
import org.soscore.model.ElementId
import org.soscore.model.Event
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
import org.soscore.model.StaffMeasure
import org.soscore.model.Step
import org.soscore.model.TimeSignature
import org.soscore.model.TimeSymbol

/** The same score with every element identity replaced by a number, in reading order, so scores can be compared. */
internal fun Score.withPlainIds(): Score {
    var n = 0
    fun next() = ElementId("${n++}")
    fun Event.renumbered(): Event = when (this) {
        is NoteEvent -> copy(id = next())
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
    fun `a subtitle without a title stays a subtitle`() {
        val score = Score(ScoreMetadata(subtitle = "Second movement"), emptyList())
        assertEquals(score.metadata, readMusicXml(score.toMusicXml()).score.metadata)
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
        assertEquals(listOf("4", "8"), divisions, "piano: an mf a dotted eighth in needs 16ths; flute: 32nd notes")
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
