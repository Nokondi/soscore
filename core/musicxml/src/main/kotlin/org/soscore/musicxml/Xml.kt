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
}
