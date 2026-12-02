package org.soscore.editing

import org.soscore.model.Barline
import org.soscore.model.Clef
import org.soscore.model.Direction
import org.soscore.model.IdSource
import org.soscore.model.KeySignature
import org.soscore.model.Measure
import org.soscore.model.NoteEvent
import org.soscore.model.Score
import org.soscore.model.StaffMeasure
import org.soscore.model.TimeSignature

/** What [withTime] did: the new score, and how many measures the rebarred stretch had before and has now. */
internal class Retimed(val score: Score, val before: Int, val after: Int)

/**
 * This score with the time signature [time] from measure [at] in every part, or, if [time] is null, with the change
 * at [at] removed, so the time before it goes on. The music from [at] to the next time signature is rebarred: it's
 * poured into measures of the new length, notes that cross the new barlines tied over them, and the marks go with
 * the music: dynamics, text and tempo to the same moment, clef and key changes and repeats to the start of the
 * measure they fall in. Empty measures after the music stay, as many as there were. A pickup keeps its length.
 *
 * @throws UnwritableLength if some of the music can't be written with soscore's note values.
 */
internal fun Score.withTime(at: Int, time: TimeSignature?, ids: IdSource): Retimed {
    val newTime = time ?: timeAt(0, at - 1)
    val marker = newTime.takeUnless { at > 0 && timeAt(0, at - 1) == it }
    var end = nextTimeChange(at)
    // A later change to the same time is no longer a change.
    if (end < size && parts.all { it.measures[end].time == newTime }) end = nextTimeChange(end)
    val start = if (parts.first().measures[at].pickup) at + 1 else at
    if (start >= end) {
        val marked = parts.map { part ->
            part.copy(
                measures = part.measures.mapIndexed { i, m ->
                    if (i ==
                        at
                    ) {
                        m.copy(time = marker)
                    } else {
                        m
                    }
                },
            )
        }
        return Retimed(copy(parts = marked), 0, 0)
    }
    val stretch = Stretch(this, start, end)
    val count = stretch.measuresIn(newTime.measureTicks)
    val newParts = parts.mapIndexed { p, part ->
        val rebarred = stretch.rebarred(p, newTime, count, ids)
        val withMarker = rebarred.mapIndexed { i, m -> if (i == 0 && start == at) m.copy(time = marker) else m }
        val measures = part.measures.take(start) + withMarker + part.measures.drop(end)
        part.copy(
            measures = measures.mapIndexed { i, m -> if (i == at && start != at) m.copy(time = marker) else m },
        )
    }
    return Retimed(copy(parts = newParts), end - start, count)
}

/** How many measures the parts have. */
private val Score.size: Int get() = parts.first().measures.size

/** The first measure after [at] where some part changes time signature, or the end. */
private fun Score.nextTimeChange(at: Int): Int =
    (at + 1 until size).firstOrNull { m -> parts.any { it.measures[m].time != null } } ?: size

/**
 * The measures from [start] up to [end] of every part, laid end to end: where each measure starts, in ticks from
 * [start], and where the music and marks end.
 */
private class Stretch(private val score: Score, private val start: Int, private val end: Int) {
    /** Each measure's length: its longest staff in any part. */
    private val lengths = (start until end).map { m ->
        score.parts.indices.maxOf { p ->
            score.parts[p].staves.let { n -> (0 until n).maxOf { score.capacity(p, m, it) } }
        }
    }
    private val starts = lengths.runningFold(0) { a, b -> a + b }

    /** Where the last note, chord or mark ends, in ticks from the start. */
    private val contentEnd: Int = score.parts.indices.maxOf { p -> contentEnd(p) }

    private fun contentEnd(p: Int): Int {
        val part = score.parts[p]
        var last = 0
        for (i in lengths.indices) {
            val measure = part.measures[start + i]
            for (s in 0 until part.staves) {
                var t = starts[i]
                for (piece in score.pieces(p, s, start + i, start + i + 1)) {
                    t += piece.ticks
                    if ((piece as Fixed).event is NoteEvent) last = maxOf(last, t)
                }
            }
            val marked = i > 0 && (measure.key != null || measure.startRepeat || measure.staves.any { it.clef != null })
            if (marked) last = maxOf(last, starts[i] + 1)
            if (measure.endBarline != Barline.REGULAR && i < lengths.lastIndex) last = maxOf(last, starts[i + 1])
            measure.directions.forEach { last = maxOf(last, starts[i] + it.offset + 1) }
        }
        return last
    }

    /** How many measures [ticks] long the stretch takes: enough for its music, then the empty measures after it. */
    fun measuresIn(ticks: Int): Int {
        val empty = lengths.indices.count { starts[it] >= contentEnd }
        return maxOf(1, (contentEnd + ticks - 1) / ticks + empty)
    }

    /** Part [p]'s measures of the stretch, rebarred into [count] measures of [time]. */
    fun rebarred(p: Int, time: TimeSignature, count: Int, ids: IdSource): List<Measure> {
        val part = score.parts[p]
        val ticks = time.measureTicks
        val old = part.measures.subList(start, end)
        val pour = Pour(ids)
        val staves = (0 until part.staves).map { s ->
            val queue = ArrayDeque(piecesOf(p, s))
            List(count) { pour.measure(queue, ticks, time, offset = 0) }
        }
        fun at(tick: Int) = (tick / ticks).coerceIn(0, count - 1)
        val marks = List(count) { Marks() }
        old.forEachIndexed { i, m ->
            val first = marks[at(starts[i])]
            m.key?.let { if (i > 0) first.key = it }
            if (m.startRepeat) first.startRepeat = true
            m.staves.forEachIndexed { s, staff -> staff.clef?.let { first.clefs[s] = it } }
            val endsAt = if (i == old.lastIndex) count - 1 else at(starts[i + 1] - 1)
            if (m.endBarline != Barline.REGULAR) marks[endsAt].barline = m.endBarline
            for (d in m.directions) {
                val tick = starts[i] + d.offset
                marks[at(tick)].directions += d.copy(offset = tick - at(tick) * ticks)
            }
        }
        val firstKey = old.first().key
        return List(count) { i ->
            val mark = marks[i]
            Measure(
                id = old.getOrNull(i)?.id ?: ids.next(),
                staves = staves.mapIndexed { s, measures -> StaffMeasure(measures[i], mark.clefs[s]) },
                // A later key change moved to the start of a measure wins, as a clef change does: the first
                // measure keeps its own key only if none moved into it.
                key = mark.key ?: firstKey.takeIf { i == 0 },
                startRepeat = mark.startRepeat,
                endBarline = mark.barline,
                directions = mark.directions.sortedBy { it.offset },
            )
        }
    }

    /** Staff [s] of part [p] through the stretch, each measure padded with silence to its full length. */
    private fun piecesOf(p: Int, s: Int): List<Piece> = lengths.indices.flatMap { i ->
        val pieces = score.pieces(p, s, start + i, start + i + 1)
        val short = lengths[i] - pieces.sumOf { it.ticks }
        if (short > 0) pieces + Gap(short) else pieces
    }

    /** What a rebarred measure carries besides its music. */
    private class Marks {
        var key: KeySignature? = null
        var startRepeat = false
        var barline = Barline.REGULAR
        val clefs = mutableMapOf<Int, Clef>()
        val directions = mutableListOf<Direction>()
    }
}
