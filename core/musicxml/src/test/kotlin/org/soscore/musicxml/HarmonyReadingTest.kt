package org.soscore.musicxml

import kotlin.test.Test
import kotlin.test.assertEquals
import org.soscore.model.ChordDegree
import org.soscore.model.ChordKind
import org.soscore.model.ChordNote
import org.soscore.model.DegreeChange
import org.soscore.model.DirectionContent
import org.soscore.model.ElementId
import org.soscore.model.Score
import org.soscore.model.Step

/** Reading chord symbols (`<harmony>`) from MusicXML, and writing them back. */
class HarmonyReadingTest {
    private fun read(xml: String): ImportResult {
        var n = 0
        return MusicXmlReader(newId = { ElementId("e${n++}") }).read(xml.byteInputStream())
    }

    /** A one-part document with one measure of [content]: chord symbols and four quarter notes. */
    private fun doc(content: String): String = """
        <?xml version="1.0" encoding="UTF-8" standalone="no"?>
        <score-partwise version="4.0">
          <part-list><score-part id="P1"><part-name>Guitar</part-name></score-part></part-list>
          <part id="P1"><measure number="1"><attributes><divisions>1</divisions></attributes>$content</measure></part>
        </score-partwise>
    """.trim()

    private val note = "<note><pitch><step>C</step><octave>4</octave></pitch><duration>1</duration>" +
        "<voice>1</voice><type>quarter</type></note>"

    private fun harmony(inner: String, attributes: String = "") = "<harmony$attributes>$inner</harmony>"

    private fun root(step: String, alter: Int? = null) =
        "<root><root-step>$step</root-step>${alter?.let { "<root-alter>$it</root-alter>" }.orEmpty()}</root>"

    private val Score.chords get() = parts[0].measures[0].directions.map { it.offset to it.content }

    @Test
    fun `a chord symbol is read at its moment, with its root, kind, degrees, bass and inversion`() {
        val bbm7b5 = harmony(
            root("B", -1) + """<kind text="m7">minor-seventh</kind><bass><bass-step>F</bass-step></bass>""" +
                "<degree><degree-value>5</degree-value><degree-alter>-1</degree-alter>" +
                "<degree-type>alter</degree-type></degree>",
        )
        val c9 = harmony(root("C") + "<kind>dominant-ninth</kind><inversion>1</inversion>")
        val noChord = harmony("""<kind text="N.C.">none</kind>""")
        val result = read(doc(bbm7b5 + note + note + c9 + note + noChord + note))
        assertEquals(emptyList(), result.warnings)
        val q = 960
        assertEquals(
            listOf(
                0 to DirectionContent.ChordSymbol(
                    ChordNote(Step.B, -1),
                    ChordKind.MINOR_SEVENTH,
                    "m7",
                    listOf(ChordDegree(5, -1, DegreeChange.ALTER)),
                    ChordNote(Step.F),
                ),
                2 * q to DirectionContent.ChordSymbol(ChordNote(Step.C), ChordKind.DOMINANT_NINTH, inversion = 1),
                3 * q to DirectionContent.ChordSymbol(null, ChordKind.NONE, "N.C."),
            ),
            result.score.chords,
        )
    }

    @Test
    fun `chord symbols are written back as they were read`() {
        val all = ChordKind.entries.filter { it != ChordKind.NONE }.joinToString("") { kind ->
            val name = HarmonyReading.KINDS.entries.first { it.value == kind }.key
            harmony(root("G", 1) + "<kind>$name</kind>")
        }
        val added = harmony(
            root("D") + "<kind>major</kind><degree><degree-value>9</degree-value><degree-alter>0</degree-alter>" +
                "<degree-type>add</degree-type></degree><degree><degree-value>3</degree-value>" +
                "<degree-alter>0</degree-alter><degree-type>subtract</degree-type></degree>",
        )
        val first = read(doc(all + added + note + note + note + note)).score
        val again = readMusicXml(first.toMusicXml())
        assertEquals(emptyList(), again.warnings)
        assertEquals(first.chords, again.score.chords)
        assertEquals(ChordKind.entries.size, first.chords.size)
    }

    @Test
    fun `what SOScore can't show yet is left out, each with a notice`() {
        val frame = harmony(root("C") + "<kind>major</kind><frame><frame-strings>6</frame-strings></frame>")
        val hidden = harmony(root("D") + "<kind>major</kind>", """ print-object="no"""")
        val numeral = harmony("<numeral><numeral-root>5</numeral-root></numeral><kind>major</kind>")
        val poly = harmony(root("E") + "<kind>major</kind>" + root("C") + "<kind>minor</kind>")
        val result = read(doc(frame + hidden + numeral + poly + note + note + note + note))
        assertEquals(
            listOf(HarmonyReading.FRAMES, HarmonyReading.HIDDEN, HarmonyReading.NUMERALS, HarmonyReading.POLYCHORDS),
            result.warnings.map { it.what },
        )
        // The fretboard's chord symbol is kept, and the polychord's first chord.
        assertEquals(
            listOf(
                DirectionContent.ChordSymbol(ChordNote(Step.C), ChordKind.MAJOR),
                DirectionContent.ChordSymbol(ChordNote(Step.E), ChordKind.MAJOR),
            ),
            result.score.chords.map { it.second },
        )
    }
}
