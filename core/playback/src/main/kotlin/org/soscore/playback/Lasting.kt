package org.soscore.playback

/**
 * When a mark that lasts (a pedal or hairpin) ends as the score is played. It's at [offset] into the measure played
 * [i]th in [played], and lasts [length] ticks of the score as written, whose measures start at [written] ticks. It
 * holds through the measures played after it while they're within its span as written, a repeated one counted again,
 * and ends at its written end, or where the playing leaves its span: back to before it at a repeat, or past it by
 * skipping an ending.
 */
internal fun playedEnd(played: List<PlayedMeasure>, i: Int, offset: Int, length: Int, written: List<Int>): Int {
    val from = written[played[i].index] + offset
    val to = from + length
    var end = played[i].start + offset
    var j = i
    var going = true
    while (going && j < played.size) {
        val m = played[j]
        val start = written[m.index]
        if (j > i && (start >= to || start + m.length <= from)) {
            going = false
        } else {
            end = m.start + minOf(m.length, to - start)
            going = to > start + m.length
            j++
        }
    }
    return end
}

/** Where each measure starts in the score as written, measures [lengths] long. */
internal fun writtenStarts(lengths: List<Int>): List<Int> = lengths.runningFold(0) { at, l -> at + l }
