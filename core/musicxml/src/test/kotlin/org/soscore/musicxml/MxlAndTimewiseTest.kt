package org.soscore.musicxml

import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import org.soscore.model.Clef
import org.soscore.model.Duration
import org.soscore.model.ElementId
import org.soscore.model.KeySignature
import org.soscore.model.Measure
import org.soscore.model.Note
import org.soscore.model.NoteEvent
import org.soscore.model.Part
import org.soscore.model.Pitch
import org.soscore.model.Score
import org.soscore.model.ScoreMetadata
import org.soscore.model.Step

class MxlTest {
    private fun score(): Score {
        var n = 0
        fun id() = ElementId("${n++}")
        val c = NoteEvent(id(), listOf(Note(Pitch(Step.C, 5))), Duration.WHOLE)
        return Score(
            ScoreMetadata("Small"),
            listOf(Part(id(), "Oboe", listOf(Measure.singleStaff(id(), listOf(c), Clef.TREBLE, KeySignature.C_MAJOR)))),
        )
    }

    private fun zip(vararg files: Pair<String, String>): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            for ((name, text) in files) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
    }.toByteArray()

    private fun container(path: String) =
        """<container><rootfiles><rootfile full-path="$path" media-type="application/vnd.recordare.musicxml+xml"/>
           </rootfiles></container>"""

    @Test
    fun `a compressed score reads back the same`() {
        val bytes = ByteArrayOutputStream().also { MusicXmlWriter().writeCompressed(score(), it) }.toByteArray()
        val back = MusicXmlReader().read(bytes.inputStream())
        assertEquals(score().withPlainIds(), back.score.withPlainIds())
    }

    @Test
    fun `the archive starts with an uncompressed mimetype, then the container`() {
        val bytes = ByteArrayOutputStream().also { MusicXmlWriter().writeCompressed(score(), it) }.toByteArray()
        ZipInputStream(bytes.inputStream()).use { zip ->
            val first = zip.nextEntry!!
            assertEquals("mimetype", first.name)
            assertEquals(ZipEntry.STORED, first.method)
            assertEquals("application/vnd.recordare.musicxml", zip.readBytes().toString(Charsets.US_ASCII))
            assertEquals("META-INF/container.xml", zip.nextEntry!!.name)
            assertEquals("score.musicxml", zip.nextEntry!!.name)
        }
    }

    @Test
    fun `the container says which file is the score`() {
        val other = score().copy(metadata = ScoreMetadata("Not this one")).toMusicXml()
        val bytes = zip(
            "META-INF/container.xml" to container("music/Real.xml"),
            "music/Decoy.xml" to other,
            "music/Real.xml" to score().toMusicXml(),
        )
        assertEquals("Small", MusicXmlReader().read(bytes.inputStream()).score.metadata.title)
    }

    @Test
    fun `an archive without a container uses its score file`() {
        val bytes = zip("readme.txt" to "hello", "Song.musicxml" to score().toMusicXml())
        assertEquals("Small", MusicXmlReader().read(bytes.inputStream()).score.metadata.title)
    }

    @Test
    fun `archives that unpack too large, or hold no score, are refused with a plain message`() {
        val big = zip("Song.musicxml" to score().toMusicXml())
        val tooLarge =
            assertFailsWith<MusicXmlException> { MusicXmlReader(maxUnzippedBytes = 100).read(big.inputStream()) }
        assertEquals("This compressed file unpacks to more than SOScore can open.", tooLarge.message)

        val empty =
            assertFailsWith<MusicXmlException> { MusicXmlReader().read(zip("readme.txt" to "hi").inputStream()) }
        assertEquals("This compressed MusicXML file has no score in it.", empty.message)

        val damaged = big.copyOf(big.size / 2)
        assertFailsWith<MusicXmlException> { MusicXmlReader().read(damaged.inputStream()) }
    }
}

class TimewiseTest {
    @Test
    fun `a timewise score reads the same as its partwise form`() {
        val partList = """<part-list>
            <score-part id="P1"><part-name>Violin</part-name></score-part>
            <score-part id="P2"><part-name>Cello</part-name></score-part>
          </part-list>"""
        val attrs = { clef: String ->
            "<attributes><divisions>1</divisions><clef><sign>$clef</sign></clef></attributes>"
        }
        val note = { step: String, octave: Int ->
            "<note><pitch><step>$step</step><octave>$octave</octave></pitch>" +
                "<duration>4</duration><type>whole</type></note>"
        }
        val partwise = """<?xml version="1.0"?><score-partwise><movement-title>Duo</movement-title>$partList
            <part id="P1"><measure number="1">${attrs("G")}${note("E", 5)}</measure>
              <measure number="2">${note("D", 5)}</measure></part>
            <part id="P2"><measure number="1">${attrs("F")}${note("C", 3)}</measure>
              <measure number="2">${note("G", 2)}</measure></part>
            </score-partwise>"""
        // The same music, measure by measure, with the cello first in each measure.
        val timewise = """<?xml version="1.0"?><score-timewise><movement-title>Duo</movement-title>$partList
            <measure number="1"><part id="P2">${attrs("F")}${note("C", 3)}</part>
              <part id="P1">${attrs("G")}${note("E", 5)}</part></measure>
            <measure number="2"><part id="P1">${note("D", 5)}</part><part id="P2">${note("G", 2)}</part></measure>
            </score-timewise>"""
        val fromPartwise = readMusicXml(partwise)
        val fromTimewise = readMusicXml(timewise)
        assertEquals(listOf("Violin", "Cello"), fromTimewise.score.parts.map { it.name }, "in part-list order")
        assertEquals(fromPartwise.score.withPlainIds(), fromTimewise.score.withPlainIds())
        assertEquals(emptyList(), fromTimewise.warnings)
    }
}
