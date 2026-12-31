package org.soscore.musicxml

import kotlin.math.roundToInt
import org.soscore.model.ChordDegree
import org.soscore.model.ChordKind
import org.soscore.model.ChordNote
import org.soscore.model.DegreeChange
import org.soscore.model.Direction
import org.soscore.model.DirectionContent
import org.soscore.model.Pitch
import org.soscore.model.Placement
import org.soscore.model.Step

/**
 * Reads `<harmony>`: a chord symbol, at its moment on its staff, as a direction is. What SOScore can't show yet is
 * left out, each with a notice: a fretboard diagram (the chord symbol is kept), a Roman numeral or function in place
 * of a root, a hidden chord symbol, and the second chord of a polychord.
 */
internal object HarmonyReading {

    fun read(m: MeasureReader, h: XmlNode) {
        val part = m.part
        if (h.attr("print-object") == "no") return part.warn(HIDDEN)
        if (h.has("frame")) part.warn(FRAMES)
        if (h.children("kind").size > 1) part.warn(POLYCHORDS)
        val chord = chord(m, h) ?: return
        val staff = ((h.childText("staff")?.toIntOrNull() ?: 1) - 1).takeIf { it in 0 until part.staves } ?: 0
        val offset = maxOf(0, m.cursor + part.ticks(h.childText("offset")))
        val placement = when (h.attr("placement")) {
            "above" -> Placement.ABOVE
            "below" -> Placement.BELOW
            else -> null
        }
        m.directions += Direction(part.newId(), offset, chord, staff, placement)
    }

    /** The first chord [h] names, or null, with a notice, where it has no root SOScore can read. */
    private fun chord(m: MeasureReader, h: XmlNode): DirectionContent.ChordSymbol? {
        val kindNode = h.child("kind")
        val kind = kindNode?.text?.trim()?.let(KINDS::get) ?: ChordKind.OTHER
        val root = h.child("root")?.let { note(m, it.childText("root-step"), it.childText("root-alter")) }
        if (kind != ChordKind.NONE && root == null) {
            m.part.warn(if (h.has("numeral") || h.has("function")) NUMERALS else UNREADABLE)
            return null
        }
        // Only a polychord's first chord: its degrees and bass come before the next <root>.
        val first = h.children.takeWhile { it !== h.children("kind").getOrNull(1) }
        val degrees = first.filter { it.name == "degree" }.mapNotNull(::degree)
        val bass = first.firstOrNull {
            it.name == "bass"
        }?.let { note(m, it.childText("bass-step"), it.childText("bass-alter")) }
        val text = kindNode?.attr("text")?.takeIf { it.isNotEmpty() }
        val inversion = first.firstOrNull { it.name == "inversion" }?.text?.trim()?.toIntOrNull()?.coerceAtLeast(0) ?: 0
        return DirectionContent.ChordSymbol(
            root.takeIf {
                kind != ChordKind.NONE
            },
            kind,
            text,
            degrees,
            bass,
            inversion,
        )
    }

    private fun note(m: MeasureReader, step: String?, alter: String?): ChordNote? {
        val letter = Step.entries.firstOrNull { it.name == step?.trim() } ?: return null
        val semitones = m.part.number(alter, "a chord symbol's sharp or flat") ?: 0.0
        return ChordNote(letter, semitones.roundToInt().coerceIn(Pitch.DOUBLE_FLAT, Pitch.DOUBLE_SHARP))
    }

    private fun degree(d: XmlNode): ChordDegree? {
        val value = d.childText("degree-value")?.trim()?.toIntOrNull() ?: return null
        val alter = d.childText("degree-alter")?.trim()?.toDoubleOrNull()?.roundToInt() ?: 0
        val change = when (d.childText("degree-type")?.trim()) {
            "alter" -> DegreeChange.ALTER
            "subtract" -> DegreeChange.SUBTRACT
            else -> DegreeChange.ADD
        }
        return ChordDegree(value, alter, change)
    }

    /** MusicXML's names for the kinds of chord. */
    val KINDS: Map<String, ChordKind> = ChordKind.entries.associateBy { kind ->
        when (kind) {
            ChordKind.NEAPOLITAN -> "Neapolitan"
            ChordKind.ITALIAN -> "Italian"
            ChordKind.FRENCH -> "French"
            ChordKind.GERMAN -> "German"
            ChordKind.TRISTAN -> "Tristan"
            else -> kind.name.lowercase().replace('_', '-')
        }
    }

    const val HIDDEN = "Hidden chord symbols were left out"
    const val FRAMES = "Fretboard diagrams were left out, and their chord symbols kept"
    const val POLYCHORDS = "Polychords were shown as their first chord"
    const val NUMERALS = "Chord symbols written as Roman numerals or functions were left out"
    const val UNREADABLE = "Chord symbols SOScore couldn't read were left out"
}
