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
    /** Whether `xml:space="preserve"` applies here, set on this element or inherited from one around it. */
    val preserveSpace: Boolean = false,
) {
    /** The element's own text, trimmed: for numbers, names and keywords, where whitespace never matters. */
    val text: String = text.trim()

    /**
     * The element's own text as words to show: trimmed, unless the file asks for its whitespace to be kept with
     * `xml:space="preserve"`, as in `<words xml:space="preserve">  dolce</words>`.
     */
    val words: String = if (preserveSpace) text else this.text

    fun child(name: String): XmlNode? = children.firstOrNull { it.name == name }

    fun children(name: String): List<XmlNode> = children.filter { it.name == name }

    fun has(name: String): Boolean = children.any { it.name == name }

    /** Text of the child [name], or null if there is none. */
    fun childText(name: String): String? = child(name)?.text

    /** Words of the child [name] (see [words]), or null if there is none. */
    fun childWords(name: String): String? = child(name)?.words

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
         *
         * [preserveSpace] is whether `xml:space="preserve"` is in effect from the elements around this one, which
         * aren't part of the tree (see [preservesSpace]).
         */
        fun read(
            parser: XmlPullParser,
            preserveSpace: Boolean = false,
            maxElements: Int = MAX_ELEMENTS_PER_TREE,
        ): XmlNode {
            parser.require(XmlPullParser.START_TAG, null, null)
            // The elements still open, innermost last.
            val open = ArrayDeque<Builder>()
            open.addLast(Builder(parser, preserveSpace))
            var count = 1
            while (true) {
                when (parser.next()) {
                    XmlPullParser.START_TAG -> {
                        if (++count > maxElements) throw MusicXmlException(TOO_LARGE)
                        open.addLast(Builder(parser, open.last().preserveSpace))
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

        /**
         * Whether `xml:space="preserve"` is in effect for the element the parser is on (a START_TAG): its own
         * `xml:space` if it has one, or [inherited] from the elements around it.
         */
        fun preservesSpace(parser: XmlPullParser, inherited: Boolean): Boolean =
            when (parser.getAttributeValue(null, XML_SPACE)) {
                "preserve" -> true
                "default" -> false
                else -> inherited
            }

        /** The attribute's name as the parser reports it, with namespace processing off. */
        private const val XML_SPACE = "xml:space"

        /** Far more than any real measure or part list holds, and at most a few tens of megabytes as a tree. */
        const val MAX_ELEMENTS_PER_TREE = 100_000

        private const val TOO_LARGE =
            "The file can't be opened: part of it is far larger or more deeply nested than any score."
    }

    /** An element being read: its start tag, and its children and text so far. */
    private class Builder(parser: XmlPullParser, inherited: Boolean) {
        val name: String = parser.name
        val preserveSpace = preservesSpace(parser, inherited)
        val attributes = (0 until parser.attributeCount).associate {
            parser.getAttributeName(it) to parser.getAttributeValue(it)
        }
        val children = mutableListOf<XmlNode>()
        val text = StringBuilder()

        fun build() = XmlNode(name, attributes, children, text.toString(), preserveSpace)
    }
}

/** A file that can't be read as MusicXML. The message is plain words, fit to show to the user. */
class MusicXmlException(message: String, cause: Throwable? = null) : Exception(message, cause)
