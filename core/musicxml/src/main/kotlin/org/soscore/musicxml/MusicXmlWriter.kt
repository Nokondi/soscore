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
 * Accidentals are written where soscore draws them. Beams are not written yet: they come with Phase 2's
 * beaming rules, and until then other apps show flags.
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
        if (md.title.isNotEmpty() || md.subtitle.isNotEmpty()) tag("work") { text("work-title", md.title) }
        if (md.subtitle.isNotEmpty()) text("movement-title", md.subtitle)
        tag("identification") {
            if (md.composer.isNotEmpty()) text("creator", md.composer, "type" to "composer")
            if (md.lyricist.isNotEmpty()) text("creator", md.lyricist, "type" to "lyricist")
            // All notices in one <rights>, a line each. MusicXML allows one <rights> per notice, but MuseScore 4
            // keeps only the last of several.
            md.copyright.lines().map { it.trim() }.filter { it.isNotEmpty() }.takeIf { it.isNotEmpty() }
                ?.let { text("rights", it.joinToString("\n")) }
            tag("encoding") { text("software", "soscore") }
        }
        TitlePage.write(this, md)
        tag("part-list") {
            score.parts.forEachIndexed { i, part ->
                tag("score-part", "id" to partId(i)) {
                    text("part-name", part.name)
                    if (part.abbreviation.isNotEmpty()) text("part-abbreviation", part.abbreviation)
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
