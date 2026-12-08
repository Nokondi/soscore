package org.soscore.playback

import org.soscore.model.Direction
import org.soscore.model.DirectionContent
import org.soscore.model.DynamicMark
import org.soscore.model.Part

/**
 * How hard a part's notes are played, in the order they're played: from its latest dynamic mark ([steps], each a
 * moment and a MIDI velocity); between them, along a hairpin ([ramps]); and, at a moment a sforzando or the like
 * accents, as hard as [moments] says.
 */
internal class Dynamics(
    private val steps: List<Pair<Int, Int>>,
    private val ramps: List<Ramp> = emptyList(),
    private val moments: Map<Int, Int> = emptyMap(),
) {
    /** The velocity at [tick]: an accent's there, or along a hairpin begun since the latest mark, or that mark's. */
    fun at(tick: Int): Int = moments[tick] ?: level(tick)

    /** The level at [tick], along a hairpin begun since the latest mark, or that mark's: accents aside. */
    private fun level(tick: Int): Int {
        val step = steps.lastOrNull { it.first <= tick }
        val ramp = ramps.lastOrNull { tick >= it.start && tick < it.end && (step == null || step.first <= it.start) }
        return ramp?.at(tick) ?: step?.second ?: MF
    }

    /** A hairpin as played: from [start] to [end], going from velocity [from] to [to]. */
    class Ramp(val start: Int, val end: Int, private val from: Int, private val to: Int) {
        fun at(tick: Int): Int = from + (to - from) * (tick - start) / maxOf(1, end - start)
    }

    companion object {
        /** MIDI velocities for the levels, ppp to fff; fortepiano goes on at piano's. */
        val LEVELS = mapOf(
            DynamicMark.PPP to 20,
            DynamicMark.PP to 33,
            DynamicMark.P to 49,
            DynamicMark.MP to 64,
            DynamicMark.MF to 80,
            DynamicMark.F to 96,
            DynamicMark.FF to 112,
            DynamicMark.FFF to 124,
            DynamicMark.FP to 49,
        )
        private val MF = LEVELS.getValue(DynamicMark.MF)
        private val QUIETEST = LEVELS.getValue(DynamicMark.PPP)
        private val LOUDEST = LEVELS.getValue(DynamicMark.FFF)

        /** How much louder sforzando, sforzato and rinforzando play the notes they're on than those around them. */
        val ACCENTS = mapOf(DynamicMark.SF to 32, DynamicMark.SFZ to 32, DynamicMark.RFZ to 24)

        /** How loud fortepiano's first moment is: forte. */
        private val FP_START = LEVELS.getValue(DynamicMark.F)

        /** How far a hairpin goes with no dynamic at its end: a level up or down. */
        const val HAIRPIN_STEP = 16

        /** How soon after a hairpin's end a dynamic counts as where it's going. */
        private const val TARGET_WINDOW = Timeline.TICKS_PER_QUARTER

        /**
         * [part]'s dynamics, by when they're reached in [played]; and, where a repeat goes back, the level in force
         * there in the score, so the second time through starts as the first did (p before a repeat and f near its
         * end: the repeat starts again at p). That's as the score is played straight through, its measures [lengths]
         * long, so a hairpin before the repeat counts as well as a mark. A mark where the repeat starts is played
         * again itself. A hairpin goes from the level where it starts to the dynamic at its end, or a level up or down
         * if there's none.
         */
        fun of(part: Part, played: List<PlayedMeasure>, lengths: List<Int>): Dynamics {
            val inOrder by lazy { inOrder(lengths) }
            val straight by lazy { of(part, inOrder, lengths) }
            val marks =
                Marks(part, played, writtenStarts(lengths)) { index ->
                    inOrder.getOrNull(index)?.let { straight.level(it.start) }
                        ?: MF
                }
            var steps = marks.levels.sortedWith(compareBy({ it.first }, { it.second })).map { it.first to it.third }
            val ramps = mutableListOf<Ramp>()
            for ((start, end, crescendo) in marks.hairpins.sortedBy { it.first }) {
                val from = Dynamics(steps, ramps).at(start)
                val target = steps.firstOrNull { it.first >= end && it.first < end + TARGET_WINDOW }?.second
                val to = target ?: (from + if (crescendo) HAIRPIN_STEP else -HAIRPIN_STEP).coerceIn(QUIETEST, LOUDEST)
                ramps += Ramp(start, end, from, to)
                // Held from its end, until the dynamic it's going to if that comes a little later, unless a level is
                // set there already.
                if (steps.none { it.first == end }) steps = (steps + (end to to)).sortedBy { it.first }
            }
            val moments = marks.accents.associate { (at, mark) ->
                at to (ACCENTS[mark]?.let { Dynamics(steps, ramps).at(at) + it } ?: FP_START).coerceAtMost(MAX)
            }
            return Dynamics(steps, ramps, moments)
        }

        /** Each measure once, in the score's order, [lengths] long: the score played straight through. */
        private fun inOrder(lengths: List<Int>): List<PlayedMeasure> {
            var at = 0
            return lengths.mapIndexed { i, length -> PlayedMeasure(i, at, length).also { at += length } }
        }

        /**
         * [part]'s dynamic marks and hairpins, by when they're reached in [played], with the level [before] each
         * measure a repeat goes back to. A hairpin ends where it does as played ([playedEnd]), measures starting at
         * [written] ticks in the score as written.
         */
        private class Marks(
            part: Part,
            private val played: List<PlayedMeasure>,
            private val written: List<Int>,
            before: (Int) -> Int,
        ) {
            /** (when, priority, velocity): at one moment a mark comes after, and so wins over, a level restored. */
            val levels = mutableListOf<Triple<Int, Int, Int>>()
            val accents = mutableListOf<Pair<Int, DynamicMark>>()

            /** (start, end, crescendo). */
            val hairpins = mutableListOf<Triple<Int, Int, Boolean>>()

            init {
                for ((i, measure) in played.withIndex()) {
                    if (i > 0 && measure.index <= played[i - 1].index) {
                        levels += Triple(measure.start, 0, before(measure.index))
                    }
                    for (d in part.measures.getOrNull(
                        measure.index,
                    )?.directions.orEmpty()) {
                        add(i, d)
                    }
                }
            }

            private fun add(i: Int, d: Direction) {
                val at = played[i].start + d.offset
                when (val c = d.content) {
                    is DirectionContent.Dynamic -> {
                        LEVELS[c.mark]?.let { levels += Triple(at, 1, it) }
                        if (c.mark !in LEVELS || c.mark == DynamicMark.FP) accents += at to c.mark
                    }

                    is DirectionContent.Hairpin ->
                        hairpins += Triple(at, playedEnd(played, i, d.offset, c.length, written), c.crescendo)

                    else -> Unit
                }
            }
        }

        private const val MAX = 127
    }
}
