package org.soscore.playback

import org.soscore.model.Barline
import org.soscore.model.Measure

/**
 * The order measures are played in, by index. An end repeat goes back once to the last start repeat, or, if there's
 * none since the last repeat ended, to just after it (or the start). With first and second endings, each time through
 * plays only the endings for that time: an end repeat in an ending goes back again while there's an ending for the
 * next time, so `|: 1 [1. 2 :| [2. 3` plays 1 2 1 3, and `|: 1 [1, 2. 2 :| [3. 3` plays 1 2 1 2 1 3.
 *
 * Within [range] alone, if given: a repeat that would go back to before it isn't taken, and a range starting in an
 * ending plays it as the time through it's for.
 */
internal class PlayOrder(private val measures: List<Measure>, range: IntRange?) {
    private val from = range?.first ?: 0
    private val to = minOf(range?.last ?: Int.MAX_VALUE, measures.size - 1)

    /** Where an end repeat goes back to. */
    private var back = 0

    /** Which time through the repeat this is, from 1. */
    private var time = measures.getOrNull(from)?.ending?.numbers?.first() ?: 1

    /** End repeats outside endings already taken, which go back only once. */
    private val repeated = mutableSetOf<Int>()

    fun order(): List<Int> {
        // Where an end repeat goes back to, as it would be on reaching [from].
        for (j in 0 until from) {
            if (measures.getOrNull(j)?.startRepeat == true) back = j
            if (measures.getOrNull(j)?.endBarline == Barline.REPEAT_END) back = j + 1
        }
        val order = mutableListOf<Int>()
        var i = from
        var returned = false
        while (i <= to) {
            val m = measures[i]
            // Going back to a start repeat is the same repeat, another time through.
            if (m.startRepeat && !returned) {
                back = i
                time = 1
            }
            returned = false
            val ending = m.ending
            if (ending == null || time in ending.numbers) {
                order += i
                if (m.endBarline == Barline.REPEAT_END) {
                    if (back >= from && again(i)) {
                        time++
                        i = back
                        returned = true
                        continue
                    }
                    // Repeated, or going back out of the range: a later end repeat with no start repeat goes here.
                    back = i + 1
                    time = 1
                }
            }
            i++
        }
        return order
    }

    /**
     * Whether the end repeat ending measure [i] goes back: in an ending, if an ending of this repeat is for the next
     * time through; otherwise the first time it's reached.
     */
    private fun again(i: Int): Boolean {
        if (measures[i].ending == null) return repeated.add(i)
        // This repeat's endings: from where it goes back to, on to the last of the endings in a row after it.
        var last = i
        while (measures.getOrNull(last + 1)?.ending != null) last++
        return (back..last).any { measures[it].ending?.numbers?.contains(time + 1) == true }
    }
}
