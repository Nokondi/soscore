package org.soscore.musicxml

import org.soscore.model.ChordNote
import org.soscore.model.DirectionContent

/**
 * [c] as `<harmony>`: its root, kind (with the text the file gave it, if any), inversion, bass and degrees, in
 * MusicXML's order,
 * then [offset] into the note it's written before, in the file's units, and its [staff] (counted from 1), if given.
 */
internal fun Xml.harmony(c: DirectionContent.ChordSymbol, placement: String?, offset: Int, staff: Int?) =
    tag("harmony", "placement" to placement) {
        c.root?.let { note("root", it) }
        text("kind", KIND_NAMES.getValue(c.kind), "text" to c.text)
        if (c.inversion > 0) text("inversion", c.inversion)
        c.bass?.let { note("bass", it) }
        for (d in c.degrees) {
            tag("degree") {
                text("degree-value", d.value)
                text("degree-alter", d.alter)
                text("degree-type", d.change.name.lowercase())
            }
        }
        if (offset != 0) text("offset", offset)
        staff?.let { text("staff", it) }
    }

/** A chord symbol's root or bass, as `<root>` or `<bass>` ([name]) with its step and any alter. */
private fun Xml.note(name: String, n: ChordNote) = tag(name) {
    text("$name-step", n.step.name)
    if (n.alter != 0) text("$name-alter", n.alter)
}

private val KIND_NAMES = HarmonyReading.KINDS.entries.associate { (name, kind) -> kind to name }
