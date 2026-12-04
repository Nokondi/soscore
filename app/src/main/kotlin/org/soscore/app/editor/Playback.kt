package org.soscore.app.editor

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.soscore.app.playback.Ending
import org.soscore.app.playback.MidiPlayer
import org.soscore.editing.Ranges
import org.soscore.layout.Descriptions
import org.soscore.layout.ElementRef
import org.soscore.model.Score
import org.soscore.playback.MidiFiles
import org.soscore.playback.Timeline
import org.soscore.playback.Timelines

/**
 * Playing the score, with the [MidiPlayer] given to [attach]: from where [PlayStart.of] says, or wherever it's asked
 * to. The score is made into a MIDI file off the main thread, then played. Starting and stopping are said in the
 * status line ("Playing from measure 5", "Playing measures 5 to 8", "Stopped at measure 12"), which screen readers
 * read; nothing is said while it plays, which would talk over it. [EditorUiState.playing] says whether it's playing,
 * from when it's asked to until it stops, and [EditorUiState.playingMeasure] which measure it's in, from the
 * player's position, for the view to outline and follow.
 */
class Playback internal constructor(
    private val state: StateFlow<EditorUiState>,
    private val change: ((EditorUiState) -> EditorUiState) -> Unit,
    private val scope: CoroutineScope,
) {
    private var player: MidiPlayer? = null
    private var starting: Job? = null
    private var following: Job? = null

    /** What's playing: the score and its timeline, to say where it's got to. */
    private var playing: Pair<Score, Timeline>? = null

    /** Plays with [player], from now on; the first one given is kept. */
    fun attach(player: MidiPlayer) {
        if (this.player == null) this.player = player
    }

    /** Plays the score from where [PlayStart.of] says, or stops it if it's playing: what Play, Stop and `Space` do. */
    fun toggle() = if (state.value.playing) stop() else play()

    /**
     * Plays the score from [start]: from a measure, or a moment in one, where it's first played; to the end, or, for
     * a range, to the end of its last measure, where it stops by itself. Playing already, starts again from there.
     */
    fun play(start: PlayStart = PlayStart.of(state.value)) {
        val player = player ?: return
        if (state.value.playing) halt()
        val score = state.value.score
        change { it.copy(playing = true, playingMeasure = null) }
        starting = scope.launch {
            val (timeline, from, midi) = withContext(Dispatchers.Default) {
                val whole = Timelines.of(score)
                // A range plays its measures alone, with the repeats within it.
                val range = start.until?.let { Timelines.range(score, whole, start.measure, it) }.orEmpty()
                val first = range.firstOrNull() ?: whole.firstPlayed(start.measure) ?: whole.measures.firstOrNull()
                val timeline = range.lastOrNull()?.let { whole.until(it.end) } ?: whole
                val from = first?.let { it.start + start.offset.coerceIn(0, maxOf(0, it.length - 1)) } ?: 0
                Triple(timeline, from, MidiFiles.write(score, timeline))
            }
            val first = timeline.measureAt(from)
            if (first == null) {
                change { it.copy(playing = false, status = "Nothing to play") }
                return@launch
            }
            playing = score to timeline
            player.play(midi, timeline.millisAt(from)) { why -> ended(why) }
            // It couldn't start, and has said why already.
            if (playing == null) return@launch
            change { it.copy(status = saidOnStart(score, first.index, start)) }
            following = scope.launch { follow(player, timeline) }
        }
    }

    /** What's said on starting from measure [index]: from it, or, for a range, which measures. */
    private fun saidOnStart(score: Score, index: Int, start: PlayStart): String {
        val until = start.until ?: return "Playing from measure ${number(score, index)}"
        return if (until == index) {
            "Playing measure ${number(score, index)}"
        } else {
            "Playing measures ${number(score, index)} to ${number(score, until)}"
        }
    }

    /** Keeps [EditorUiState.playingMeasure] up to date with where [player] is in [timeline], while it plays. */
    private suspend fun follow(player: MidiPlayer, timeline: Timeline) {
        while (scope.isActive) {
            val measure = player.position?.let { timeline.measureAt(timeline.tickAt(it))?.index }
            if (measure != null && measure != state.value.playingMeasure) change { it.copy(playingMeasure = measure) }
            delay(FOLLOW_INTERVAL_MS)
        }
    }

    /** Stops playing, if it is, and says where it got to. */
    fun stop() {
        if (!state.value.playing) return
        val where = where()
        halt()
        change {
            it.copy(
                playing = false,
                playingMeasure = null,
                status =
                    where?.let { "Stopped at measure $it" } ?: "Stopped",
            )
        }
    }

    /**
     * Stops playing, if it is, without saying so: for an edit, which says so with what it did, or another score being
     * shown. Returns whether it was playing.
     */
    internal fun stopQuietly(): Boolean {
        if (!state.value.playing) return false
        halt()
        change { it.copy(playing = false, playingMeasure = null) }
        return true
    }

    private fun halt() {
        starting?.cancel()
        starting = null
        following?.cancel()
        following = null
        player?.stop()
        playing = null
    }

    private fun ended(why: Ending) {
        following?.cancel()
        following = null
        playing = null
        val status = when (why) {
            Ending.FINISHED -> "Finished playing"
            Ending.INTERRUPTED -> "Stopped playing: another app is playing sound"
            Ending.UNPLUGGED -> "Stopped playing: headphones unplugged"
            Ending.FAILED -> "Couldn't play the score"
        }
        change { it.copy(playing = false, playingMeasure = null, status = status) }
    }

    /** The number of the measure playing now, or null if it's not known. */
    private fun where(): Int? {
        val (score, timeline) = playing ?: return null
        val millis = player?.position ?: return null
        val measure = timeline.measureAt(timeline.tickAt(millis)) ?: timeline.measures.lastOrNull() ?: return null
        return number(score, measure.index)
    }

    /** Measure [index]'s number, as printed: a pickup is measure 0. */
    private fun number(score: Score, index: Int): Int =
        score.parts.firstOrNull()?.let { Descriptions.measureNumber(it, index) } ?: (index + 1)

    private companion object {
        /** How often the player's position is looked at, to follow it: a 16th note at a quarter = 300 is 50 ms. */
        const val FOLLOW_INTERVAL_MS = 50L
    }
}

/** The measure playing, on every staff, for the view to outline and follow; null when nothing is playing. */
internal fun playingRange(state: EditorUiState): ElementRef.RangeRef? {
    val index = state.playingMeasure ?: return null
    return Ranges.range(state.score, index, index, 0, state.score.parts.sumOf { it.staves } - 1)
}
