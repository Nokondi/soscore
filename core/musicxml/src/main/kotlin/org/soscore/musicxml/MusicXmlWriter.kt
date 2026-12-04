package org.soscore.musicxml

import java.io.OutputStream
import org.soscore.model.Score
import org.xmlpull.v1.XmlPullParserFactory

/**
 * Writes a [Score] as MusicXML 4.0 (`score-partwise`), UTF-8 and indented: plain, or compressed as `.mxl`.
 *
 * Everything in the model is written, and reading the file back with [MusicXmlReader] gives the same score
 * (apart from element identities), with one exception: a tempo mark with text but no metronome mark is
 * written as plain text, because MusicXML can only mark text as a tempo by giving its speed.
 * Accidentals and beams are written as soscore draws them ([org.soscore.model.AccidentalState],
 * [org.soscore.model.Beaming]), so other apps show the same.
 */
class MusicXmlWriter {

    /** Writes [score] as compressed MusicXML (`.mxl`). */
    fun writeCompressed(score: Score, output: OutputStream) = Mxl.write(output) { write(score, it) }

    /** Writes [score] as plain MusicXML (`.musicxml`). */
    fun write(score: Score, output: OutputStream) {
        val serializer = XmlPullParserFactory.newInstance().newSerializer()
        serializer.setOutput(output, Charsets.UTF_8.name())
        // Indenting is optional in XmlPull; without it the file is still valid, just harder to read.
        runCatching { serializer.setFeature(INDENT, true) }
        serializer.startDocument(Charsets.UTF_8.name(), false)
        serializer.docdecl(DOCTYPE)
        val xml = Xml(serializer)
        xml.tag("score-partwise", "version" to VERSION) {
            header(score)
            score.parts.forEachIndexed { i, part -> PartWriter(this, part, partId(i)).write() }
        }
        serializer.endDocument()
        serializer.flush()
    }

    private fun Xml.header(score: Score) {
        val md = score.metadata
        // A work title, even an empty one, tells readers the movement title is a subtitle.
        if (md.title.isNotEmpty() || md.subtitle.isNotEmpty()) tag("work") { words("work-title", md.title) }
        if (md.subtitle.isNotEmpty()) words("movement-title", md.subtitle)
        tag("identification") {
            if (md.composer.isNotEmpty()) words("creator", md.composer, "type" to "composer")
            if (md.lyricist.isNotEmpty()) words("creator", md.lyricist, "type" to "lyricist")
            // All notices in one <rights>, a line each. MusicXML allows one <rights> per notice, but MuseScore 4
            // keeps only the last of several.
            md.copyright.lines().filter { it.isNotBlank() }.takeIf { it.isNotEmpty() }
                ?.let { words("rights", it.joinToString("\n")) }
            tag("encoding") { text("software", "SOScore") }
        }
        TitlePage.write(this, md)
        tag("part-list") {
            score.parts.forEachIndexed { i, part ->
                tag("score-part", "id" to partId(i)) {
                    words("part-name", part.name)
                    if (part.abbreviation.isNotEmpty()) words("part-abbreviation", part.abbreviation)
                    // The instrument it's played with: MusicXML counts General MIDI's from 1.
                    part.midiProgram?.let { program ->
                        val instrument = "${partId(i)}-I1"
                        tag("score-instrument", "id" to instrument) { words("instrument-name", part.name) }
                        tag("midi-instrument", "id" to instrument) { text("midi-program", (program + 1).toString()) }
                    }
                }
            }
        }
    }

    private fun partId(index: Int) = "P${index + 1}"

    private companion object {
        const val VERSION = "4.0"
        const val INDENT = "http://xmlpull.org/v1/doc/features.html#indent-output"
        const val DOCTYPE = """ score-partwise PUBLIC "-//Recordare//DTD MusicXML 4.0 Partwise//EN" """ +
            """"http://www.musicxml.org/dtds/partwise.dtd""""
    }
}
