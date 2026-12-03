package org.soscore.app.editor

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.soscore.app.playback.Ending
import org.soscore.app.playback.MidiPlayer
import org.soscore.layout.Descriptions
import org.soscore.model.Score
import org.soscore.playback.MidiFiles
import org.soscore.playback.Timeline
import org.soscore.playback.Timelines

/**
 * Playing the score: from its start, with the [MidiPlayer] given to [attach]. The score is made into a MIDI file off
 * the main thread, then played. Starting and stopping are said in the status line ("Playing from measure 1",
 * "Stopped at measure 12"), which screen readers read; nothing is said while it plays, which would talk over it.
 * [EditorUiState.playing] says whether it's playing, from when it's asked to until it stops.
 */
class Playback internal constructor(
    private val state: StateFlow<EditorUiState>,
    private val change: ((EditorUiState) -> EditorUiState) -> Unit,
    private val scope: CoroutineScope,
) {
    private var player: MidiPlayer? = null
    private var starting: Job? = null

    /** What's playing: the score and its timeline, to say where it's got to. */
    private var playing: Pair<Score, Timeline>? = null

    /** Plays with [player], from now on; the first one given is kept. */
    fun attach(player: MidiPlayer) {
        if (this.player == null) this.player = player
    }

    /** Plays the score, or stops it if it's playing: what Play and Stop, and `Space`, do. */
    fun toggle() = if (state.value.playing) stop() else play()

    /** Plays the score from its start. */
    fun play() {
        val player = player ?: return
        if (state.value.playing) return
        val score = state.value.score
        change { it.copy(playing = true) }
        starting = scope.launch {
            val (timeline, midi) = withContext(Dispatchers.Default) {
                Timelines.of(score).let { it to MidiFiles.write(score, it) }
            }
            if (timeline.measures.isEmpty()) {
                change { it.copy(playing = false, status = "Nothing to play") }
                return@launch
            }
            playing = score to timeline
            player.play(midi, 0) { why -> ended(why) }
            change { it.copy(status = "Playing from measure ${number(score, timeline.measures.first().index)}") }
        }
    }

    /** Stops playing, if it is, and says where it got to. */
    fun stop() {
        if (!state.value.playing) return
        val where = where()
        halt()
        change { it.copy(playing = false, status = where?.let { "Stopped at measure $it" } ?: "Stopped") }
    }

    /**
     * Stops playing, if it is, without saying so: for an edit, which says so with what it did, or another score being
     * shown. Returns whether it was playing.
     */
    internal fun stopQuietly(): Boolean {
        if (!state.value.playing) return false
        halt()
        change { it.copy(playing = false) }
        return true
    }

    private fun halt() {
        starting?.cancel()
        starting = null
        player?.stop()
        playing = null
    }

    private fun ended(why: Ending) {
        playing = null
        val status = when (why) {
            Ending.FINISHED -> "Finished playing"
            Ending.INTERRUPTED -> "Stopped playing: another app is playing sound"
            Ending.UNPLUGGED -> "Stopped playing: headphones unplugged"
            Ending.FAILED -> "Couldn't play the score"
        }
        change { it.copy(playing = false, status = status) }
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
}
