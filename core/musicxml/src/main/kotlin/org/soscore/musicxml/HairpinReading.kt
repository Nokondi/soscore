package org.soscore.musicxml

import org.soscore.model.DirectionContent
import org.soscore.model.ElementId
import org.soscore.model.MeasureTimes
import org.soscore.model.Part
import org.soscore.model.Score
import org.soscore.model.ScoreMetadata

/**
 * Pairs a part's `<wedge>` starts and stops by staff and number, as its measures are read (a part's staves are
 * written one after the other, so a number may be in use on each at once), then gives each hairpin its length
 * ([applied]). A wedge start is read as a hairpin straight away, in its place among the directions, its length
 * filled in once the part is read.
 */
internal class HairpinReading(private val part: PartReader) {
    /** Where a hairpin starts or stops: measure [measure], by index, [offset] ticks in. */
    private class At(val measure: Int, val offset: Int)

    private val open = mutableMapOf<String, Pair<ElementId, At>>()
    private val ends = mutableMapOf<ElementId, Pair<At, At>>()

    /**
     * Reads one `<wedge>` on [staff] in measure [measure] (by index) at [offset]: a start's hairpin and its ID, or
     * null. A stop on no staff that has one open stops one open on another.
     */
    fun read(wedge: XmlNode, staff: Int, measure: Int, offset: Int): Pair<ElementId, DirectionContent.Hairpin>? {
        val number = "$staff/${wedge.attr("number") ?: "1"}"
        return when (wedge.attr("type")) {
            "crescendo", "diminuendo" -> {
                val id = part.newId()
                open[number]?.let { part.warn(UNENDED) }
                open[number] = id to At(measure, offset)
                id to DirectionContent.Hairpin(wedge.attr("type") == "crescendo", 1)
            }

            "stop" -> {
                // The whole number after the staff: a stop numbered 1 doesn't stop one numbered 11.
                val wanted = number.substringAfter("/")
                val key = number.takeIf { it in open } ?: open.keys.firstOrNull { it.substringAfter("/") == wanted }
                val (id, start) = key?.let(open::remove) ?: return null.also { part.warn(UNENDED) }
                ends[id] = start to At(measure, offset)
                null
            }

            else -> null
        }
    }

    /** [built] with each hairpin's length, and those without an end, or ending where they start, left out. */
    fun applied(built: Part): Part {
        if (open.isNotEmpty()) part.warn(UNENDED)
        val starts = MeasureTimes.starts(Score(ScoreMetadata(), listOf(built)))
        fun tick(at: At) = starts[at.measure.coerceAtMost(starts.lastIndex)] + at.offset
        return built.copy(
            measures = built.measures.map { m ->
                m.copy(
                    directions = m.directions.mapNotNull { d ->
                        val hairpin = d.content as? DirectionContent.Hairpin ?: return@mapNotNull d
                        val (start, end) = ends[d.id] ?: return@mapNotNull null
                        val length = tick(end) - tick(start)
                        if (length <= 0) {
                            part.warn(UNENDED)
                            null
                        } else {
                            d.copy(content = hairpin.copy(length = length))
                        }
                    },
                )
            },
        )
    }

    private companion object {
        const val UNENDED = "Hairpins without an end were left out"
    }
}
