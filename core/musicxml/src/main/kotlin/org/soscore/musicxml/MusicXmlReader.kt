package org.soscore.musicxml

import java.io.IOException
import java.io.InputStream
import org.soscore.model.ElementId
import org.soscore.model.Part
import org.soscore.model.Score
import org.soscore.model.ScoreMetadata
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import org.xmlpull.v1.XmlPullParserFactory

/**
 * Reads MusicXML into a [Score]: plain (`.musicxml`, `.xml`) or compressed (`.mxl`), arranged by part
 * (`score-partwise`) or by measure (`score-timewise`). The kind of file is worked out from its contents.
 *
 * Content outside soscore's v1 scope is left out and listed in [ImportResult.warnings], so the score stays
 * readable. Page layout (fonts, positions, system breaks) is ignored without a warning, because soscore lays
 * the score out itself. The file's DOCTYPE is never fetched.
 *
 * @param newId makes the identities of new elements; tests pass a counter so results can be compared.
 * @param maxUnzippedBytes the most a compressed file may unpack to.
 * @param maxElements the most parts, measures, notes, rests and directions a score may have. Gaps in a file are
 *   filled with rests, so a small file can describe far more elements than its size suggests; this keeps the
 *   score within memory whatever the file says.
 */
class MusicXmlReader(
    private val newId: () -> ElementId = ElementId::random,
    private val maxUnzippedBytes: Long = DEFAULT_MAX_UNZIPPED_BYTES,
    private val maxElements: Int = DEFAULT_MAX_ELEMENTS,
) {

    /** Reads [input]. Throws [MusicXmlException], with a message for the user, if it can't be read. */
    fun read(input: InputStream): ImportResult = try {
        val buffered = input.buffered()
        buffered.mark(MAGIC_LENGTH)
        val head = ByteArray(MAGIC_LENGTH)
        // Not readNBytes(): it needs Android 13, and soscore runs on Android 8.
        var got = 0
        while (got < MAGIC_LENGTH) {
            val n = buffered.read(head, got, MAGIC_LENGTH - got)
            if (n < 0) break
            got += n
        }
        buffered.reset()
        val xml = if (Mxl.isZip(head)) Mxl.scoreBytes(buffered, maxUnzippedBytes).inputStream() else buffered
        val parser = XmlPullParserFactory.newInstance().newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(xml, null)
        readDocument(parser)
    } catch (e: XmlPullParserException) {
        // The parser's own message is technical; it stays attached as the cause for logs.
        throw MusicXmlException("The file is damaged or isn't MusicXML.", e)
    } catch (e: IOException) {
        throw MusicXmlException("The file couldn't be read.", e)
    }

    /** Moves to the root element. Returns whether the score is timewise; throws if it isn't MusicXML. */
    private fun toRoot(parser: XmlPullParser): Boolean {
        while (parser.next() != XmlPullParser.START_TAG) {
            if (parser.eventType == XmlPullParser.END_DOCUMENT) throw MusicXmlException("The file is empty.")
        }
        return when (parser.name) {
            "score-partwise" -> false
            "score-timewise" -> true
            else -> throw MusicXmlException("This file isn't MusicXML.")
        }
    }

    private fun readDocument(parser: XmlPullParser): ImportResult {
        val timewise = toRoot(parser)
        // xml:space carries down from the root and each <part>, which aren't in the trees read below.
        val rootSpace = XmlNode.preservesSpace(parser, inherited = false)
        val warnings = WarningCollector()
        val header = Header()
        // Parts by their id in the file, in the order first seen.
        val parts = LinkedHashMap<String, PartReader>()
        // Every element gets an identity here, so this is where they are counted.
        var elements = 0
        val countedId = {
            if (++elements > maxElements) {
                throw MusicXmlException(
                    "The file is too large to open: it has more notes and rests than SOScore can hold.",
                )
            }
            newId()
        }
        fun part(id: String) = parts.getOrPut(id) {
            val info = header.partInfo[id]
            PartReader(countedId(), info?.name ?: "", info?.abbreviation ?: "", countedId, warnings, info?.midiProgram)
        }
        while (XmlNode.nextChild(parser)) {
            when {
                !timewise && parser.name == "part" -> {
                    val reader = part(parser.getAttributeValue(null, "id") ?: "")
                    readPart(parser, reader, XmlNode.preservesSpace(parser, rootSpace))
                }

                timewise && parser.name == "measure" -> readTimewiseMeasure(XmlNode.read(parser, rootSpace), ::part)

                else -> header.add(XmlNode.read(parser, rootSpace), warnings)
            }
        }
        // Parts in the order of the part list, then any the list left out.
        val ordered = header.partInfo.keys.mapNotNull(parts::get) + parts.filterKeys { it !in header.partInfo }.values
        return ImportResult(Score(header.metadata(), ordered.map { it.build() }), warnings.toList())
    }

    /** Streams one partwise `<part>`, a measure at a time. [preserveSpace] is the part's `xml:space`. */
    private fun readPart(parser: XmlPullParser, reader: PartReader, preserveSpace: Boolean) {
        while (XmlNode.nextChild(parser)) {
            val node = XmlNode.read(parser, preserveSpace)
            if (node.name == "measure") reader.readMeasure(node)
        }
    }

    /**
     * A timewise `<measure>` holds a `<part>` for each part. Each is read as that part's measure, which is
     * what the partwise form would have: the measure's number and attributes, and the part's contents.
     */
    private fun readTimewiseMeasure(measure: XmlNode, part: (String) -> PartReader) {
        for (p in measure.children("part")) {
            part(p.attr("id") ?: "").readMeasure(XmlNode("measure", measure.attributes, p.children, ""))
        }
    }

    /** Everything before the parts: titles, creators and the list of parts. */
    private class Header {
        /** A part's name, abbreviation, and General MIDI instrument (from 0), if it gives one. */
        class PartInfo(val name: String, val abbreviation: String, val midiProgram: Int?)

        var workTitle: String? = null
        var movementTitle: String? = null
        val creators = mutableMapOf<String, MutableList<String>>()
        val partInfo = mutableMapOf<String, PartInfo>()
        val rights = mutableListOf<String>()

        fun add(node: XmlNode, warnings: WarningCollector) {
            when (node.name) {
                "work" -> workTitle = node.childWords("work-title")

                "movement-title" -> movementTitle = node.words

                "identification" -> addIdentification(node, warnings)

                "part-list" -> for (p in node.children("score-part")) {
                    val id = p.attr("id") ?: continue
                    // MusicXML counts General MIDI instruments from 1. A part with several keeps the first.
                    val program = p.children("midi-instrument").firstNotNullOfOrNull {
                        it.childWords("midi-program")?.trim()?.toIntOrNull()?.minus(1)
                    }?.takeIf { it in 0..Part.MAX_MIDI_PROGRAM }
                    partInfo[id] = PartInfo(
                        p.childWords("part-name") ?: "",
                        p.childWords("part-abbreviation") ?: "",
                        program,
                    )
                }
            }
        }

        private fun addIdentification(node: XmlNode, warnings: WarningCollector) {
            for (c in node.children("creator")) {
                // A poet is the lyricist by another name.
                val type = c.attr("type")?.let { if (it == "poet") "lyricist" else it }
                if (type !in KEPT_CREATORS) warnings.add(OTHER_CREDITS)
                creators.getOrPut(type ?: "") { mutableListOf() } += c.words
            }
            // Notices come one per <rights>, several lines in one, or both. Each line is trimmed unless the file
            // asks for its whitespace to be kept.
            rights += node.children("rights").flatMap { r ->
                r.words.lines().map { if (r.preserveSpace) it else it.trim() }
            }.filter { it.isNotBlank() }
        }

        /**
         * The work title is the title. A movement title is the subtitle when there's also a work title, and the
         * title when there isn't.
         */
        fun metadata(): ScoreMetadata {
            val title = workTitle ?: movementTitle.orEmpty()
            val subtitle = if (workTitle == null) "" else movementTitle.orEmpty()
            return ScoreMetadata(
                title = title,
                subtitle = subtitle,
                composer = creators["composer"].orEmpty().joinToString(", "),
                lyricist = creators["lyricist"].orEmpty().joinToString(", "),
                copyright = rights.joinToString("\n"),
            )
        }
    }

    private companion object {
        val KEPT_CREATORS = setOf("composer", "lyricist")
        const val OTHER_CREDITS = "Credits other than composer and lyricist, such as arranger, were left out"

        /** Enough of the start of a file to tell a zip from XML. */
        const val MAGIC_LENGTH = 4

        /** Compressed scores are rarely more than a few megabytes unpacked. */
        const val DEFAULT_MAX_UNZIPPED_BYTES = 64L * 1024 * 1024

        /**
         * Meant to be generous for real scores while bounding memory: at a few hundred bytes per element, the
         * score stays under about 150 MB. An estimate, to revisit once large scores are measured on a device.
         */
        const val DEFAULT_MAX_ELEMENTS = 500_000
    }
}
