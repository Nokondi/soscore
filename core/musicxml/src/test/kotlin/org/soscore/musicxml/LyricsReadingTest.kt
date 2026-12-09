package org.soscore.musicxml

import kotlin.test.Test
import kotlin.test.assertEquals
import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.Lyric
import org.soscore.model.NoteEvent
import org.soscore.model.RestEvent
import org.soscore.model.Score
import org.soscore.model.Syllabic

/** Reading lyrics from MusicXML, and writing them back. */
class LyricsReadingTest {
    private fun read(xml: String): ImportResult {
        var n = 0
        return MusicXmlReader(newId = { ElementId("e${n++}") }).read(xml.byteInputStream())
    }

    /** A one-part document with one measure of [notes], in quarters. */
    private fun doc(notes: String): String = """
        <?xml version="1.0" encoding="UTF-8" standalone="no"?>
        <score-partwise version="4.0">
          <part-list><score-part id="P1"><part-name>Voice</part-name></score-part></part-list>
          <part id="P1"><measure number="1"><attributes><divisions>1</divisions></attributes>$notes</measure></part>
        </score-partwise>
    """.trim()

    private fun note(step: String, extra: String = "", chord: Boolean = false) =
        "<note>${if (chord) "<chord/>" else ""}<pitch><step>$step</step><octave>4</octave></pitch>" +
            "<duration>1</duration><voice>1</voice><type>quarter</type>$extra</note>"

    private fun lyric(text: String, syllabic: String? = null, number: String? = "1", inner: String = "") =
        """<lyric${number?.let { " number=\"$it\"" }.orEmpty()}>""" +
            syllabic?.let { "<syllabic>$it</syllabic>" }.orEmpty() + "<text>$text</text>$inner</lyric>"

    private val Score.events: List<Event> get() = parts[0].measures[0].staves[0].events

    private val Score.lyrics: List<List<Lyric>> get() = events.map { (it as? NoteEvent)?.lyrics.orEmpty() }

    @Test
    fun `syllables are read with where they fall in their word, and a held one with its extender`() {
        val result = read(
            doc(
                note("C", lyric("Glo", "begin")) + note("D", lyric("ri", "middle")) +
                    note("E", lyric("a", "end", inner = "<extend/>")) +
                    note("F", """<lyric number="1"><extend type="stop"/></lyric>"""),
            ),
        )
        assertEquals(emptyList(), result.warnings)
        assertEquals(
            listOf(
                listOf(Lyric(1, "Glo", Syllabic.FIRST)),
                listOf(Lyric(1, "ri", Syllabic.MIDDLE)),
                listOf(Lyric(1, "a", Syllabic.LAST, held = true)),
                emptyList(),
            ),
            result.score.lyrics,
        )
    }

    @Test
    fun `verses keep their numbers, a named one takes the next free, and a chord's lyrics are on it whole`() {
        val result = read(
            doc(
                note("C", lyric("one", number = "2") + lyric("uno")) +
                    note("E", lyric("ein", number = "3"), chord = true) +
                    note("D", lyric("two", "single", number = "chorus") + lyric("due", number = null)) +
                    note("E", lyric("three", number = "chorus")) + note("F"),
            ),
        )
        assertEquals(emptyList(), result.warnings)
        assertEquals(
            listOf(
                listOf(Lyric(1, "uno"), Lyric(2, "one"), Lyric(3, "ein")),
                listOf(Lyric(1, "due"), Lyric(4, "two")),
                listOf(Lyric(4, "three")),
                emptyList(),
            ),
            result.score.lyrics,
        )
    }

    @Test
    fun `a verse named before one numbered doesn't take its number, and is numbered after it`() {
        val result = read(
            doc(
                note("C", lyric("Ref", number = "chorus")) + note("D", lyric("one", number = "1")) + note("E") +
                    note("F"),
            ),
        )
        assertEquals(emptyList(), result.warnings)
        assertEquals(
            listOf(listOf(Lyric(2, "Ref")), listOf(Lyric(1, "one")), emptyList(), emptyList()),
            result.score.lyrics,
        )
    }

    @Test
    fun `an elision is kept as its words with a space, and lyrics above the staff, on rests and grace notes noted`() {
        val elision = lyric("ma", "begin", inner = "<elision/><syllabic>end</syllabic><text>a</text>")
        val above = """<lyric number="1" placement="above"><text>up</text></lyric>"""
        val rest = "<note><rest/><duration>1</duration><voice>1</voice><type>quarter</type>${lyric("no")}</note>"
        val grace = "<note><grace/><pitch><step>G</step><octave>4</octave></pitch><voice>1</voice>" +
            "<type>eighth</type>${lyric("gr")}</note>"
        val result = read(doc(note("C", elision) + note("D", above) + rest + grace + note("E")))
        assertEquals(
            listOf(LyricReading.ELISION, LyricReading.ABOVE, LyricReading.ON_RESTS, LyricReading.ON_GRACES),
            result.warnings.map { it.what },
        )
        assertEquals(listOf(Lyric(1, "ma a", Syllabic.WHOLE)), (result.score.events[0] as NoteEvent).lyrics)
        assertEquals(listOf(Lyric(1, "up")), (result.score.events[1] as NoteEvent).lyrics)
        assert(result.score.events[2] is RestEvent)
        assertEquals(emptyList(), (result.score.events[3] as NoteEvent).lyrics)
    }

    @Test
    fun `lyrics are written back as they were read, a verse's name kept`() {
        val named = """<lyric number="1" name="chorus"><syllabic>begin</syllabic><text>Al</text></lyric>"""
        val first = read(
            doc(
                note("C", named) + note("D", lyric("le", "middle") + lyric("and", "single", "2"), chord = false) +
                    note("E", lyric("lu", "end", inner = "<extend/>")) + note("F"),
            ),
        ).score
        val xml = first.toMusicXml()
        val again = readMusicXml(xml)
        assertEquals(emptyList(), again.warnings)
        assertEquals(first.lyrics, again.score.lyrics)
        assertEquals("chorus", (again.score.events[0] as NoteEvent).lyrics.single().name)
        assert("<extend/>" in xml || "<extend />" in xml) { xml }
    }

    @Test
    fun `an extender's stop is kept on the note it stops on, and written back`() {
        val stop = """<lyric number="1"><extend type="stop"/></lyric>"""
        val first = read(
            doc(note("C", lyric("Ah", inner = "<extend/>")) + note("D", stop) + note("E") + note("F")),
        )
        assertEquals(emptyList(), first.warnings)
        val ends = first.score.events.map { (it as NoteEvent).extenderEnds }
        assertEquals(listOf(emptySet(), setOf(1), emptySet(), emptySet()), ends)
        val xml = first.score.toMusicXml()
        val again = readMusicXml(xml)
        assertEquals(emptyList(), again.warnings)
        assertEquals(ends, again.score.events.map { (it as NoteEvent).extenderEnds })
        assert("""<extend type="stop" />""" in xml || """<extend type="stop"/>""" in xml) { xml }
    }
}
