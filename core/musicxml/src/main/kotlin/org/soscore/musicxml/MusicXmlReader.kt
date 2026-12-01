package org.soscore.musicxml

import java.io.IOException
import java.io.InputStream
import org.soscore.model.ElementId
import org.soscore.model.Score
import org.soscore.model.ScoreMetadata
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import org.xmlpull.v1.XmlPullParserFactory

/**
 * Reads uncompressed MusicXML (`score-partwise`) into a [Score].
 *
 * Content outside soscore's v1 scope is left out and listed in [ImportResult.warnings], so the score stays
 * readable. Page layout (fonts, positions, system breaks) is ignored without a warning, because soscore lays
 * the score out itself. The file's DOCTYPE is never fetched.
 *
 * @param newId makes the identities of new elements; tests pass a counter so results can be compared.
 */
class MusicXmlReader(private val newId: () -> ElementId = ElementId::random) {

    /** Reads [input]. Throws [MusicXmlException], with a message for the user, if it can't be read. */
    fun read(input: InputStream): ImportResult = try {
        val parser = XmlPullParserFactory.newInstance().newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(input, null)
        readDocument(parser)
    } catch (e: XmlPullParserException) {
        // The parser's own message is technical; it stays attached as the cause for logs.
        throw MusicXmlException("The file is damaged or isn't MusicXML.", e)
    } catch (e: IOException) {
        throw MusicXmlException("The file couldn't be read.", e)
    }

    /** Moves to the root element and checks that it is a partwise score. */
    private fun toRoot(parser: XmlPullParser) {
        while (parser.next() != XmlPullParser.START_TAG) {
            if (parser.eventType == XmlPullParser.END_DOCUMENT) throw MusicXmlException("The file is empty.")
        }
        val problem = when (parser.name) {
            "score-partwise" -> return
            "score-timewise" -> "This MusicXML file is arranged by time (score-timewise), which soscore can't open yet."
            else -> "This file isn't MusicXML."
        }
        throw MusicXmlException(problem)
    }

    private fun readDocument(parser: XmlPullParser): ImportResult {
        toRoot(parser)
        val warnings = WarningCollector()
        val header = Header()
        val parts = mutableListOf<PartReader>()
        while (XmlNode.nextChild(parser)) {
            when (parser.name) {
                "part" -> parts += readPart(parser, header, warnings)
                else -> header.add(XmlNode.read(parser))
            }
        }
        return ImportResult(Score(header.metadata(), parts.map { it.build() }), warnings.toList())
    }

    /** Streams one `<part>`, a measure at a time. */
    private fun readPart(parser: XmlPullParser, header: Header, warnings: WarningCollector): PartReader {
        val id = parser.getAttributeValue(null, "id")
        val info = header.partInfo[id]
        val reader = PartReader(newId(), info?.name ?: "", info?.abbreviation ?: "", newId, warnings)
        while (XmlNode.nextChild(parser)) {
            val node = XmlNode.read(parser)
            if (node.name == "measure") reader.readMeasure(node)
        }
        return reader
    }

    /** Everything before the parts: titles, creators and the list of parts. */
    private class Header {
        class PartInfo(val name: String, val abbreviation: String)

        var workTitle: String? = null
        var movementTitle: String? = null
        val creators = mutableMapOf<String, MutableList<String>>()
        val partInfo = mutableMapOf<String, PartInfo>()

        fun add(node: XmlNode) {
            when (node.name) {
                "work" -> workTitle = node.childText("work-title")

                "movement-title" -> movementTitle = node.text

                "identification" -> for (c in node.children("creator")) {
                    creators.getOrPut(c.attr("type") ?: "") { mutableListOf() } += c.text
                }

                "part-list" -> for (p in node.children("score-part")) {
                    val id = p.attr("id") ?: continue
                    partInfo[id] = PartInfo(p.childText("part-name") ?: "", p.childText("part-abbreviation") ?: "")
                }
            }
        }

        /**
         * The work title is the title. A movement title is the subtitle when there's also a work title, and the
         * title when there isn't.
         */
        fun metadata(): ScoreMetadata {
            val title = workTitle.orEmpty().ifEmpty { movementTitle.orEmpty() }
            val subtitle = if (workTitle.isNullOrEmpty()) "" else movementTitle.orEmpty()
            return ScoreMetadata(
                title = title,
                subtitle = subtitle,
                composer = creators["composer"].orEmpty().joinToString(", "),
                lyricist = creators["lyricist"].orEmpty().joinToString(", "),
            )
        }
    }
}
