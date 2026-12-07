package org.soscore.model

/** One ending's bracket: measures [first] to [last], by index, played the times through [ending] says. */
data class EndingBracket(val first: Int, val last: Int, val ending: Ending)

/** The ending brackets of a part's measures: the measures in a row with the same [Measure.ending]. */
object Endings {
    fun of(measures: List<Measure>): List<EndingBracket> {
        val brackets = mutableListOf<EndingBracket>()
        measures.forEachIndexed { i, m ->
            val ending = m.ending ?: return@forEachIndexed
            val last = brackets.lastOrNull()
            brackets += if (last != null && last.last == i - 1 && last.ending == ending) {
                brackets.removeLast().copy(last = i)
            } else {
                EndingBracket(i, i, ending)
            }
        }
        return brackets
    }

    /**
     * Whether a bracket ends with a hook down, closed: where its last measure ends with a barline other than a plain
     * one (a repeat, a double or final barline). A last ending that runs on into the music is left open.
     */
    fun closed(measures: List<Measure>, bracket: EndingBracket): Boolean =
        measures.getOrNull(bracket.last)?.endBarline != Barline.REGULAR
}
