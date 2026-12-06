package org.soscore.musicxml

import org.soscore.model.Articulation

/** Reads a note's articulations and fermata from its `<notations>`. */
internal object ArticulationReading {
    /**
     * The articulations [n] has, of those SOScore shows; for a rest, its fermata alone. Warns of those left out: other
     * articulations, such as spiccato or breath marks, and articulations on rests; and of fermatas shown differently.
     */
    fun of(m: MeasureReader, n: XmlNode, rest: Boolean): Set<Articulation> {
        val found = mutableSetOf<Articulation>()
        for (notations in n.children("notations")) {
            for (fermata in notations.children("fermata")) {
                found += Articulation.FERMATA
                if (fermata.text !in setOf("", "normal") || fermata.attr("type") == "inverted") {
                    m.part.warn("Square, angled and upside-down fermatas were shown as the usual fermata, above")
                }
            }
            for (mark in notations.children("articulations").flatMap { it.children }) {
                val known = MARKS[mark.name]
                if (known == null) m.part.warn(OTHERS) else found += known
            }
        }
        if (rest && found.any { it != Articulation.FERMATA }) m.part.warn("Articulations on rests were left out")
        return if (rest) found.filterTo(mutableSetOf()) { it == Articulation.FERMATA } else found
    }

    /** MusicXML's names for the articulations SOScore shows. */
    private val MARKS = mapOf(
        "staccato" to Articulation.STACCATO,
        "staccatissimo" to Articulation.STACCATISSIMO,
        "tenuto" to Articulation.TENUTO,
        "accent" to Articulation.ACCENT,
        "strong-accent" to Articulation.MARCATO,
    )

    private const val OTHERS =
        "Articulations other than staccato, staccatissimo, tenuto, accent and marcato, such as " +
            "breath marks, were left out"

    /** The names [articulation] is written with, inside `<articulations>`; a fermata is written apart. */
    fun name(articulation: Articulation): String? = MARKS.entries.firstOrNull { it.value == articulation }?.key
}
