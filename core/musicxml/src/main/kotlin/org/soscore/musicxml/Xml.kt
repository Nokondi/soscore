package org.soscore.musicxml

import org.xmlpull.v1.XmlSerializer

/** Nested element writing on top of [XmlSerializer]. Null attribute values are left out. */
internal class Xml(private val s: XmlSerializer) {
    fun tag(name: String, vararg attributes: Pair<String, String?>, body: Xml.() -> Unit = {}) {
        s.startTag(null, name)
        for ((key, value) in attributes) if (value != null) s.attribute(null, key, value)
        body()
        s.endTag(null, name)
    }

    /** An element holding only [value] as text. */
    fun text(name: String, value: Any, vararg attributes: Pair<String, String?>) = tag(name, *attributes) {
        s.text(value.toString())
    }

    /**
     * An element holding words to show, such as a title or a text direction. Where a line of [value] starts or
     * ends with whitespace, `xml:space="preserve"` asks readers to keep it, since they may otherwise trim it.
     */
    fun words(name: String, value: String, vararg attributes: Pair<String, String?>) {
        val keep = value.lines().any { it != it.trim() }
        text(name, value, *attributes, XML_SPACE to "preserve".takeIf { keep })
    }

    private companion object {
        const val XML_SPACE = "xml:space"
    }
}
