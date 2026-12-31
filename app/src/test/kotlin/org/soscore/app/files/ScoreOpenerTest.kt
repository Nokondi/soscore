package org.soscore.app.files

import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

class ScoreOpenerTest {
    private val opener = ScoreOpener()

    private fun score(measure: String) = """
        <?xml version="1.0" encoding="UTF-8"?>
        <score-partwise version="4.0">
          <work><work-title>Etude</work-title></work>
          <part-list><score-part id="P1"><part-name>Flute</part-name></score-part></part-list>
          <part id="P1"><measure number="1">$measure</measure></part>
        </score-partwise>
    """.trim()

    private val wholeNote = "<attributes><divisions>1</divisions></attributes>" +
        "<note><pitch><step>C</step><octave>5</octave></pitch><duration>4</duration><type>whole</type></note>"

    @Test
    fun `a file is read and laid out`() {
        val result = opener.open("Etude.musicxml") { score(wholeNote).byteInputStream() }
        val opened = assertIs<OpenResult.Opened>(result)
        assertEquals("Etude", opened.score.metadata.title)
        assertEquals(1, opened.layout.pages.size)
        assertEquals(emptyList(), opened.warnings)
    }

    @Test
    fun `what was left out comes back in plain words`() {
        val figures = "<figured-bass><figure><figure-number>6</figure-number></figure></figured-bass>"
        val opened =
            assertIs<OpenResult.Opened>(opener.open("Etude.musicxml") { score(figures + wholeNote).byteInputStream() })
        assertEquals(1, opened.warnings.size)
        assertTrue(opened.warnings.single().startsWith("Figured bass was left out"), opened.warnings.single())
    }

    @Test
    fun `a file that isn't MusicXML gets a plain message`() {
        val failed =
            assertIs<OpenResult.Failed>(opener.open("photo.jpg") { byteArrayOf(-1, -40, -1, -32).inputStream() })
        assertEquals("photo.jpg", failed.name)
        assertTrue(failed.message.isNotBlank() && "Exception" !in failed.message, failed.message)
    }

    @Test
    fun `a file that can't be read gets a plain message, not the system's`() {
        val failed = assertIs<OpenResult.Failed>(opener.open("gone.mxl") { throw IOException("ENOENT (No such file)") })
        assertEquals("The file couldn't be read. It may have been moved or deleted.", failed.message)
    }

    @Test
    fun `the name is looked up by the opener, and a provider that fails to give it doesn't stop the file opening`() {
        var asked = false
        val named = object : PickedFile {
            override fun name() = "Etude.musicxml".also { asked = true }

            override fun open() = score(wholeNote).byteInputStream()
        }
        assertEquals("Etude.musicxml", assertIs<OpenResult.Opened>(opener.open(named)).name)
        assertTrue(asked)

        val nameless = object : PickedFile {
            override fun name(): String = throw SecurityException("Permission Denial")

            override fun open() = score(wholeNote).byteInputStream()
        }
        assertEquals("the file", assertIs<OpenResult.Opened>(opener.open(nameless)).name)
    }

    @Test
    fun `a file that can be found again but not written keeps where it is`() {
        val readOnly = object : PickedFile {
            override fun name() = "Etude.musicxml"

            override fun open() = score(wholeNote).byteInputStream()

            override fun uri() = "content://files/etude"
        }
        val opened = assertIs<OpenResult.Opened>(opener.open(readOnly))
        assertNull(opened.file)
        assertEquals("content://files/etude", opened.source)
    }
}
