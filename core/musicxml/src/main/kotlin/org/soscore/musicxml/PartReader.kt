package org.soscore.musicxml

import kotlin.math.roundToInt
import org.soscore.model.Clef
import org.soscore.model.Duration
import org.soscore.model.ElementId
import org.soscore.model.Ending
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
    private val midiProgram: Int? = null,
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

    /** The part's slurs, paired as its notes are read. */
    val slurs = SlurReading(this)

    /** The part's glissandos and slides, paired as its notes are read. */
    val glides = GlideReading(this)

    /** The ending the measure being read is in, from the measure it starts on until one it stops on. */
    var ending: Ending? = null

    /** The part's lyrics, its verses numbered as they're read. */
    val lyrics = LyricReading(this)

    /** The part's hairpins, paired as its directions are read. */
    val hairpins = HairpinReading(this)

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

    /**
     * [text] as a number, or null if there is none or it isn't one. Throws for NaN and infinity, which
     * `toDoubleOrNull` accepts but no MusicXML value can be, and which would otherwise crash rounding. [what]
     * names the value for the message, such as "a length".
     */
    fun number(text: String?, what: String): Double? {
        val value = text?.toDoubleOrNull() ?: return null
        if (!value.isFinite()) throw MusicXmlException("The file is damaged: ${where()} has $what that isn't a number.")
        return value
    }

    /**
     * Converts a MusicXML duration (in divisions) to ticks. Throws if it isn't a number. Lengths beyond any
     * measure are cut to just over [MAX_MEASURE_TICKS]: moving forward that far then fails [checkLength], and
     * backing up that far stops at the start of the measure, as a backup past the start does. Either way, the
     * arithmetic can't overflow.
     */
    fun ticks(duration: String?): Int {
        val value = number(duration, "a length") ?: return 0
        // Finite over finite and positive, so never NaN; a huge result is infinite, which the cut handles.
        val ticks = value * Duration.TICKS_PER_QUARTER / divisions
        return ticks.coerceIn(-BEYOND_ANY_MEASURE, BEYOND_ANY_MEASURE).roundToInt()
    }

    /**
     * Throws if a measure has grown to [ticks] long, more than any measure soscore reads. Gaps are filled with
     * rests, so without this a short file could make enough rests to exhaust memory.
     */
    fun checkLength(ticks: Int) {
        if (ticks > MAX_MEASURE_TICKS) {
            throw MusicXmlException("The file can't be opened: ${where()} is far longer than any real measure.")
        }
    }

    /** The measure being read, in words, such as "measure 12 of Flute". */
    private fun where() = "measure $measureNumber" + if (name.isBlank()) "" else " of $name"

    fun readMeasure(node: XmlNode) {
        measureNumber = node.attr("number") ?: "${measures.size + 1}"
        measures += MeasureReader(this, node).read()
    }

    /** The part read, with only the stems that point another way than soscore would draw them kept. */
    fun build(): Part = StemReading.kept(
        hairpins.applied(
            glides.applied(
                slurs.applied(lyrics.applied(Part(id, name, measures.toList(), abbreviation, staves, midiProgram))),
            ),
        ),
    )

    companion object {
        /**
         * The longest measure soscore reads: 64 whole notes, far beyond any time signature or unmetered cadenza.
         * Gaps are filled with rests, so this keeps a measure to a few hundred of them.
         */
        const val MAX_MEASURE_TICKS = 64 * 4 * Duration.TICKS_PER_QUARTER
        private const val BEYOND_ANY_MEASURE = MAX_MEASURE_TICKS + 1.0
    }
}
