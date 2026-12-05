package org.soscore.musicxml

import org.soscore.model.Duration
import org.soscore.model.Tuplet

/** Reads the tuplet a `<note>` is in, from its `<time-modification>`. */
internal object TupletReading {
    /**
     * The tuplet `<time-modification>` [t] puts note [n] in: its actual notes in the time of its normal ones, of its
     * normal type, or the note's own. Null if it's [plain], or one SOScore can't show: one whose notes don't come to
     * whole ticks, such as a septuplet, or whose normal notes are dotted.
     */
    fun tuplet(n: XmlNode, t: XmlNode): Tuplet? {
        val actual = t.childText("actual-notes")?.trim()?.toIntOrNull() ?: return null
        val normal = t.childText("normal-notes")?.trim()?.toIntOrNull() ?: return null
        val unit = NoteReading.NOTE_TYPES[t.childText("normal-type") ?: n.childText("type")] ?: return null
        if (t.has("normal-dot")) return null
        val tuplet = runCatching { Tuplet(actual, normal, unit) }.getOrNull() ?: return null
        val value = NoteReading.NOTE_TYPES[n.childText("type")] ?: unit
        return tuplet.takeIf { runCatching { Duration(value, n.children("dot").size, it) }.isSuccess }
    }

    /** Whether [n] is in a tuplet SOScore can't show (see [tuplet]). */
    fun unshown(n: XmlNode): Boolean {
        val t = n.child("time-modification") ?: return false
        return tuplet(n, t) == null && !plain(t)
    }

    /** Whether `<time-modification>` [t] leaves the note as it is: as many actual notes as normal ones. */
    private fun plain(t: XmlNode): Boolean {
        val actual = t.childText("actual-notes")?.trim()?.toIntOrNull()
        return actual != null && actual == t.childText("normal-notes")?.trim()?.toIntOrNull()
    }
}
