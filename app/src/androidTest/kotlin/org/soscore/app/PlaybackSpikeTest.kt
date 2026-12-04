package org.soscore.app

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.abs
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Phase 5, step 1: does the device's built-in MIDI synthesizer, through `MediaPlayer`, do what playback needs? Plays
 * a hand-made MIDI file (4 seconds of piano scale, then 4 of violin) and logs, under the tag `SPIKE`: how long it
 * takes to prepare, how long sound takes to start, how closely its position follows the clock, and whether seeking
 * lands where asked. Only when asked for:
 *
 *     ./gradlew :app:connectedDebugAndroidTest \
 *         -Pandroid.testInstrumentationRunnerArguments.class=org.soscore.app.PlaybackSpikeTest \
 *         -Pandroid.testInstrumentationRunnerArguments.spike=true
 */
@RunWith(AndroidJUnit4::class)
class PlaybackSpikeTest {
    @Test
    fun playsAndFollows() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("spike") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.cacheDir, "spike.mid").apply { writeBytes(midi()) }

        // 1. Prepare, then play it through, sampling the position against the clock.
        val player = player(file)
        val prepareStart = SystemClock.elapsedRealtime()
        player.prepare()
        log("prepared in ${SystemClock.elapsedRealtime() - prepareStart} ms, duration ${player.duration} ms")
        val samples = mutableListOf<Pair<Long, Int>>()
        val start = SystemClock.elapsedRealtime()
        player.start()
        while ((SystemClock.elapsedRealtime() - start < PLAY_MS && player.isPlaying) || samples.size < 2) {
            samples += (SystemClock.elapsedRealtime() - start) to player.currentPosition
            Thread.sleep(SAMPLE_MS)
        }
        log("stopped playing after ${SystemClock.elapsedRealtime() - start} ms")
        val firstMoving = samples.firstOrNull { it.second > 0 }
        log("position first moved at ${firstMoving?.first} ms after start(), to ${firstMoving?.second} ms")
        // Once moving, how far the position strays from the clock (after the start's delay), and how finely it moves.
        val moving = samples.filter { it.second > 0 }
        val lag = moving.firstOrNull()?.let { it.first - it.second } ?: 0
        val errors = moving.map { (clock, position) -> position - (clock - lag) }
        log(
            "position minus clock: min ${errors.minOrNull()} ms, max ${errors.maxOrNull()} ms, over ${moving.size} samples",
        )
        // Each second's: whether it strays once (as it starts) or drifts.
        val bySecond = moving.zip(errors).groupBy { (sample, _) -> sample.first / SECOND_MS }
        log(
            "by second: " +
                bySecond.entries.joinToString { (s, e) -> "${s}s ${e.minOf { it.second }}..${e.maxOf { it.second }}" },
        )
        val steps = moving.zipWithNext { a, b -> b.second - a.second }.filter { it > 0 }.sorted()
        log("position steps: smallest ${steps.firstOrNull()} ms, median ${steps.getOrNull(steps.size / 2)} ms")
        player.release()

        // 2. Seek while playing: to 6 s, one second in.
        val seeking = player(file).apply { prepare() }
        seeking.start()
        Thread.sleep(SEEK_AFTER_MS)
        val asked = SystemClock.elapsedRealtime()
        seeking.seekTo(SEEK_TO_MS)
        var landed: Pair<Long, Int>? = null
        repeat(SEEK_SAMPLES) {
            Thread.sleep(SAMPLE_MS)
            val p = seeking.currentPosition
            if (landed == null &&
                abs(p - SEEK_TO_MS) < SEEK_TOLERANCE_MS
            ) {
                landed = (SystemClock.elapsedRealtime() - asked) to p
            }
        }
        log(
            "seek to $SEEK_TO_MS ms: position ${landed?.second} ms, ${landed?.first} ms after asking; now ${seeking.currentPosition} ms",
        )
        seeking.release()
        log(
            "device: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}, Android ${android.os.Build.VERSION.RELEASE}",
        )
    }

    private fun player(file: File) = MediaPlayer().apply {
        setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build(),
        )
        setDataSource(file.path)
    }

    private fun log(text: String) = Log.i("SPIKE", text)

    /** A type 1 MIDI file: a tempo track (quarter = 120), a piano scale from 0 s, and a violin scale from 4 s. */
    private fun midi(): ByteArray {
        val tempo = byteArrayOf(0, 0xFF.toByte(), 0x51, 3, 0x07, 0xA1.toByte(), 0x20) + END
        val piano = scale(channel = 0, program = 0, startBeat = 0)
        val violin = scale(channel = 1, program = VIOLIN, startBeat = SCALE.size)
        val out = ByteArrayOutputStream()
        out.write("MThd".toByteArray())
        out.write(int(HEADER_LENGTH, 4))
        out.write(int(1, 2)) // Type 1: tracks played together.
        out.write(int(3, 2))
        out.write(int(PPQ, 2))
        for (track in listOf(tempo, piano, violin)) {
            out.write("MTrk".toByteArray())
            out.write(int(track.size, 4))
            out.write(track)
        }
        return out.toByteArray()
    }

    /** A C major scale up, a quarter note each, on [channel] with General MIDI [program], from beat [startBeat]. */
    private fun scale(channel: Int, program: Int, startBeat: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(0)
        out.write(byteArrayOf((0xC0 or channel).toByte(), program.toByte()))
        var delta = startBeat * PPQ
        for (note in SCALE) {
            out.write(vlq(delta))
            out.write(byteArrayOf((0x90 or channel).toByte(), note.toByte(), VELOCITY.toByte()))
            out.write(vlq(PPQ * 9 / 10))
            out.write(byteArrayOf((0x80 or channel).toByte(), note.toByte(), 0))
            delta = PPQ / 10
        }
        out.write(END)
        return out.toByteArray()
    }

    private fun int(value: Int, bytes: Int) = ByteArray(bytes) { i -> (value shr (8 * (bytes - 1 - i))).toByte() }

    /** A MIDI variable-length quantity: seven bits a byte, high bit set on all but the last. */
    private fun vlq(value: Int): ByteArray {
        var v = value
        val groups = mutableListOf(v and 0x7F)
        v = v shr 7
        while (v > 0) {
            groups.add(0, (v and 0x7F) or 0x80)
            v = v shr 7
        }
        return groups.map { it.toByte() }.toByteArray()
    }

    private companion object {
        const val PPQ = 480
        const val HEADER_LENGTH = 6
        const val VIOLIN = 40
        const val VELOCITY = 80
        val SCALE = listOf(60, 62, 64, 65, 67, 69, 71, 72)
        val END = byteArrayOf(0, 0xFF.toByte(), 0x2F, 0)
        const val PLAY_MS = 10_000L
        const val SAMPLE_MS = 20L
        const val SEEK_AFTER_MS = 1_000L
        const val SEEK_TO_MS = 6_000
        const val SEEK_SAMPLES = 50
        const val SEEK_TOLERANCE_MS = 300
        const val SECOND_MS = 1_000L
    }
}
