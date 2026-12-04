package org.soscore.app.playback

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import androidx.core.content.ContextCompat
import java.io.File
import java.io.IOException

/** Why playing stopped by itself. */
enum class Ending {
    /** It played to the end. */
    FINISHED,

    /** Another app took the sound: a call, or other music. */
    INTERRUPTED,

    /** Headphones were unplugged, or disconnected: it would otherwise go on out of the speaker. */
    UNPLUGGED,

    /** The synthesizer couldn't play it. */
    FAILED,
}

/** Plays MIDI files: Android's own synthesizer ([AndroidMidiPlayer]), or a stand-in in tests. */
interface MidiPlayer {
    /**
     * Plays [midi] from [fromMillis] in. [ended] is called, once, if it stops by itself; not when it's stopped with
     * [stop] or another [play]. If it can't start, [ended] is called before this returns.
     */
    fun play(midi: ByteArray, fromMillis: Long, ended: (Ending) -> Unit)

    fun stop()

    /** Where it's playing, in milliseconds from the start of the file, or null while it isn't (or isn't yet). */
    val position: Long?
}

/**
 * Plays MIDI files with Android's own General MIDI synthesizer, through [MediaPlayer], as music: it asks for the
 * sound first (audio focus), and stops if another app takes it, as a call does, or if headphones are unplugged. A
 * notification or screen reader speaking only lowers it a moment, as Android does for music. Runs on the main thread,
 * where it's called back.
 */
class AndroidMidiPlayer(context: Context) : MidiPlayer {
    private val context = context.applicationContext
    private val audio = this.context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()

    private var media: MediaPlayer? = null
    private var started = false
    private var focus: AudioFocusRequest? = null
    private var ended: ((Ending) -> Unit)? = null
    private var listening = false

    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = end(Ending.UNPLUGGED)
    }

    override val position: Long? get() = media?.takeIf { started }?.currentPosition?.toLong()

    /**
     * Writes [midi] to a file the synthesizer reads, asks for the sound, and starts preparing it. Anything that fails
     * on the way, such as a full disk or a file it can't open, ends it as [Ending.FAILED], with all it took let go.
     */
    override fun play(midi: ByteArray, fromMillis: Long, ended: (Ending) -> Unit) {
        release()
        val file = File(context.cacheDir, FILE)
        if (failed { file.writeBytes(midi) }) {
            ended(Ending.FAILED)
            return
        }
        val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener { change ->
                // Lost for good, or for a while (a call); a moment's sound over it only lowers the music.
                if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
                    end(Ending.INTERRUPTED)
                }
            }
            .build()
        if (audio.requestAudioFocus(request) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            ended(Ending.INTERRUPTED)
            return
        }
        focus = request
        this.ended = ended
        ContextCompat.registerReceiver(
            context,
            unplugged,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        listening = true
        // Kept before it's set up, so a failure part way releases it with the rest.
        val player = MediaPlayer().also { media = it }
        if (failed { player.setUp(file, fromMillis) }) end(Ending.FAILED)
    }

    /** Sets this up to play [file] from [fromMillis], and starts preparing it off the main thread. */
    private fun MediaPlayer.setUp(file: File, fromMillis: Long) {
        setAudioAttributes(attributes)
        setDataSource(file.path)
        setOnPreparedListener { player ->
            if (fromMillis > 0) player.seekTo(fromMillis.toInt())
            player.start()
            started = true
        }
        setOnCompletionListener { end(Ending.FINISHED) }
        setOnErrorListener { _, _, _ ->
            end(Ending.FAILED)
            true
        }
        // Prepared off the main thread; it starts when ready.
        prepareAsync()
    }

    /**
     * Runs [block], and says whether it failed in one of the ways writing the file or setting up the synthesizer
     * can: the file can't be written or read, or the synthesizer won't take it.
     */
    private inline fun failed(block: () -> Unit): Boolean = try {
        block()
        false
    } catch (ignored: IOException) {
        true
    } catch (ignored: IllegalArgumentException) {
        true
    } catch (ignored: IllegalStateException) {
        true
    } catch (ignored: SecurityException) {
        true
    }

    override fun stop() = release()

    private fun end(why: Ending) {
        val callback = ended
        release()
        callback?.invoke(why)
    }

    private fun release() {
        ended = null
        media?.release()
        media = null
        started = false
        focus?.let(audio::abandonAudioFocusRequest)
        focus = null
        if (listening) context.unregisterReceiver(unplugged)
        listening = false
    }

    private companion object {
        const val FILE = "playing.mid"
    }
}
