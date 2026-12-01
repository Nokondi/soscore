package org.soscore.musicxml

import org.xmlpull.v1.XmlPullParser

/**
 * A small, read-only XML element tree. The reader streams through the file and builds one of these for each
 * self-contained piece (a measure, the part list), so a large score is never held as one big tree.
 */
internal class XmlNode(
    val name: String,
    val attributes: Map<String, String>,
    val children: List<XmlNode>,
    text: String,
) {
    /** The element's own text, trimmed. */
    val text: String = text.trim()

    fun child(name: String): XmlNode? = children.firstOrNull { it.name == name }

    fun children(name: String): List<XmlNode> = children.filter { it.name == name }

    fun has(name: String): Boolean = children.any { it.name == name }

    /** Text of the child [name], or null if there is none. */
    fun childText(name: String): String? = child(name)?.text

    fun attr(name: String): String? = attributes[name]

    companion object {
        /**
         * Moves to the next child element of the element the parser is in. Returns true on its START_TAG, or false
         * on the parent's END_TAG. Throws if the file ends first, as a cut-off file does.
         */
        fun nextChild(parser: XmlPullParser): Boolean {
            while (true) {
                when (parser.next()) {
                    XmlPullParser.START_TAG -> return true

                    XmlPullParser.END_TAG -> return false

                    XmlPullParser.END_DOCUMENT -> throw MusicXmlException(
                        "The file ends too soon. It may be damaged or cut off.",
                    )
                }
            }
        }

        /**
         * Reads the element the parser is on (a START_TAG) and everything inside it, ending on its END_TAG.
         *
         * Built with a loop rather than recursion, so deeply nested tags can't exhaust the stack. Throws if the
         * element holds more than [maxElements] elements in all, however they are nested, which bounds the memory
         * one tree can take: real measures hold a few thousand at most.
         */
        fun read(parser: XmlPullParser, maxElements: Int = MAX_ELEMENTS_PER_TREE): XmlNode {
            parser.require(XmlPullParser.START_TAG, null, null)
            // The elements still open, innermost last.
            val open = ArrayDeque<Builder>()
            open.addLast(Builder(parser))
            var count = 1
            while (true) {
                when (parser.next()) {
                    XmlPullParser.START_TAG -> {
                        if (++count > maxElements) throw MusicXmlException(TOO_LARGE)
                        open.addLast(Builder(parser))
                    }

                    XmlPullParser.TEXT -> open.last().text.append(parser.text)

                    XmlPullParser.END_TAG -> {
                        val node = open.removeLast().build()
                        if (open.isEmpty()) return node
                        open.last().children += node
                    }

                    XmlPullParser.END_DOCUMENT -> throw MusicXmlException(
                        "The file ends too soon. It may be damaged or cut off.",
                    )
                }
            }
        }

        /** Far more than any real measure or part list holds, and at most a few tens of megabytes as a tree. */
        const val MAX_ELEMENTS_PER_TREE = 100_000

        private const val TOO_LARGE =
            "The file can't be opened: part of it is far larger or more deeply nested than any score."
    }

    /** An element being read: its start tag, and its children and text so far. */
    private class Builder(parser: XmlPullParser) {
        val name: String = parser.name
        val attributes = (0 until parser.attributeCount).associate {
            parser.getAttributeName(it) to parser.getAttributeValue(it)
        }
        val children = mutableListOf<XmlNode>()
        val text = StringBuilder()

        fun build() = XmlNode(name, attributes, children, text.toString())
    }
}

/** A file that can't be read as MusicXML. The message is plain words, fit to show to the user. */
class MusicXmlException(message: String, cause: Throwable? = null) : Exception(message, cause)
