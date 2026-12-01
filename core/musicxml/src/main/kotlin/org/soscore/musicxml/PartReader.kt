package org.soscore.musicxml

import kotlin.math.roundToInt
import org.soscore.model.Clef
import org.soscore.model.Duration
import org.soscore.model.ElementId
import org.soscore.model.KeySignature
import org.soscore.model.Measure
import org.soscore.model.Part
import org.soscore.model.TimeSignature

/** Clef, key and time changes found partway through a measure, held for the start of the next one. */
internal class PendingChanges {
    val clefs = arrayOfNulls<Clef>(Part.MAX_STAVES)
    var key: KeySignature? = null
    var time: TimeSignature? = null

    val isEmpty: Boolean get() = clefs.all { it == null } && key == null && time == null

    fun clear() {
        clefs.fill(null)
        key = null
        time = null
    }
}

/**
 * Reads the measures of one `<part>`, keeping what carries over from one measure to the next: divisions, the
 * number of staves, and the clef, key and time in effect.
 */
internal class PartReader(
    private val id: ElementId,
    val name: String,
    private val abbreviation: String,
    val newId: () -> ElementId,
    private val warnings: WarningCollector,
) {
    /** MusicXML `<divisions>`: duration units per quarter note. */
    var divisions = 1.0

    /** Number of staves, fixed by the first measure. */
    var staves = 1
        private set

    /** The clef of each staff, and the key and time, as last set. Null until first set. */
    val clefs = arrayOfNulls<Clef>(Part.MAX_STAVES)
    var key: KeySignature? = null
    var time: TimeSignature? = null

    /** Changes from partway through the previous measure, applied at the start of the next. */
    val pending = PendingChanges()

    val measures = mutableListOf<Measure>()

    /** True while reading the first measure, where the number of staves can be set. */
    val isFirstMeasure: Boolean get() = measures.isEmpty()

    /** The measure number being read, as printed in the file, for warnings. */
    var measureNumber = ""

    fun warn(what: String) = warnings.add(what, name, measureNumber)

    fun setStaves(count: Int) {
        if (!isFirstMeasure) {
            if (count != staves) warn("Changes to the number of staves partway through a part were left out")
            return
        }
        if (count > Part.MAX_STAVES) warn("Parts with more than two staves were cut to their first two staves")
        staves = count.coerceIn(1, Part.MAX_STAVES)
    }

    /** Converts a MusicXML duration (in divisions) to ticks. */
    fun ticks(duration: String?): Int {
        val value = duration?.toDoubleOrNull() ?: return 0
        return (value * Duration.TICKS_PER_QUARTER / divisions).roundToInt()
    }

    fun readMeasure(node: XmlNode) {
        measureNumber = node.attr("number") ?: "${measures.size + 1}"
        measures += MeasureReader(this, node).read()
    }

    fun build(): Part = Part(id, name, measures.toList(), abbreviation, staves)
}
