package org.soscore.musicxml

import org.soscore.model.Clef
import org.soscore.model.KeyMode
import org.soscore.model.KeySignature
import org.soscore.model.TimeSignature
import org.soscore.model.TimeSymbol

/** Reads `<attributes>`: divisions, staves, clefs, key and time. */
internal object AttributesReading {

    fun read(m: MeasureReader, a: XmlNode) {
        val part = m.part
        part.number(a.childText("divisions"), "a note-length setting")?.takeIf { it > 0 }?.let { part.divisions = it }
        a.childText("staves")?.toIntOrNull()?.let(part::setStaves)
        if (a.has("transpose")) part.warn(TRANSPOSE)
        if (a.has("clef") || a.has("key") || a.has("time")) readChanges(m, a)
    }

    /**
     * Clef, key and time changes. At the start of the measure they belong to it; partway through, they are held
     * for the start of the next measure, which is where soscore can show them.
     */
    private fun readChanges(m: MeasureReader, a: XmlNode) {
        val part = m.part
        val now = m.atStart
        if (!now) part.warn(MID_MEASURE)
        for (c in a.children("clef")) {
            val staff = (c.attr("number")?.toIntOrNull() ?: 1) - 1
            if (staff !in 0 until part.staves) continue
            val clef = clef(m, c)
            if (now) m.changeClef(staff, clef) else part.pending.clefs[staff] = clef
        }
        a.children("key").firstOrNull()?.let { key(m, it) }?.let { if (now) m.changeKey(it) else part.pending.key = it }
        a.children("time").firstOrNull()?.let { time(m, it) }?.let {
            if (now) m.changeTime(it) else part.pending.time = it
        }
    }

    private fun clef(m: MeasureReader, c: XmlNode): Clef {
        val sign = c.childText("sign")
        val line = c.childText("line")?.toIntOrNull() ?: DEFAULT_LINES[sign]
        val clef = CLEFS[sign to line]
        when {
            clef == null -> m.part.warn(UNSUPPORTED_CLEF)
            (c.childText("clef-octave-change")?.toIntOrNull() ?: 0) != 0 -> m.part.warn(OCTAVE_CLEF)
        }
        return clef ?: Clef.TREBLE
    }

    private fun key(m: MeasureReader, k: XmlNode): KeySignature? {
        val fifths = k.childText("fifths")?.toIntOrNull()
        if (fifths == null || fifths !in -KeySignature.MAX_ACCIDENTALS..KeySignature.MAX_ACCIDENTALS) {
            m.part.warn("Unusual key signatures were left out")
            return null
        }
        val mode = when (k.childText("mode")) {
            null, "major", "none" -> KeyMode.MAJOR
            "minor" -> KeyMode.MINOR
            else -> KeyMode.MAJOR.also { m.part.warn("Keys in modes such as Dorian were read as major keys") }
        }
        return KeySignature(fifths, mode)
    }

    private fun time(m: MeasureReader, t: XmlNode): TimeSignature? {
        val beats = t.childText("beats")?.toIntOrNull()
        val beatType = t.childText("beat-type")?.toIntOrNull()
        val symbol = when (t.attr("symbol")) {
            "common" -> TimeSymbol.COMMON
            "cut" -> TimeSymbol.CUT
            else -> TimeSymbol.NUMBERS
        }
        // Several beats/beat-type pairs (3/8 + 2/8) are a composite time signature, which v1 doesn't have.
        val composite = t.children("beats").size > 1
        val time = if (beats == null || beatType == null || composite) {
            null
        } else {
            // A common or cut symbol on a time it doesn't stand for: keep the numbers.
            runCatching { TimeSignature(beats, beatType, symbol) }.getOrNull()
                ?: runCatching { TimeSignature(beats, beatType) }.getOrNull()
        }
        if (time == null) m.part.warn(UNUSUAL_TIME)
        return time
    }

    /** MusicXML clef sign and staff line for each supported clef. */
    private val CLEFS = mapOf(
        ("G" to 2) to Clef.TREBLE,
        ("F" to 4) to Clef.BASS,
        ("C" to 3) to Clef.ALTO,
        ("C" to 4) to Clef.TENOR,
    )

    /** The line a sign sits on when the file doesn't say. */
    private val DEFAULT_LINES = mapOf("G" to 2, "F" to 4, "C" to 3)

    private const val TRANSPOSE = "Transposition settings were left out; notes are shown at written pitch"
    private const val MID_MEASURE =
        "Clef, key and time changes partway through a measure were moved to the next measure"
    private const val UNSUPPORTED_CLEF =
        "Clefs SOScore doesn't support yet, such as percussion clefs, were shown as treble clefs"
    private const val OCTAVE_CLEF = "Octave clefs, such as treble 8va bassa, were shown without the octave mark"
    private const val UNUSUAL_TIME = "Unusual time signatures, such as 3+2/8 or no time signature, were left out"
}
