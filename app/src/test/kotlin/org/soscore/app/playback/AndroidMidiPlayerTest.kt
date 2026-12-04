package org.soscore.app.playback

import android.app.Application
import android.media.AudioManager
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.io.IOException
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.util.DataSource

/**
 * Android's synthesizer player, when it can't start: the file can't be written, or the synthesizer can't open it. It
 * says it failed, at once, and lets go of all it took: the sound (audio focus), the unplugged-headphones receiver and
 * the synthesizer. Robolectric's stand-in synthesizer plays nothing.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AndroidMidiPlayerTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val audio = shadowOf(context.getSystemService(AudioManager::class.java))
    private val file = File(context.cacheDir, "playing.mid")
    private val midi = "MThd".toByteArray()

    /** How many receivers listen for headphones being unplugged. */
    private fun receivers() = shadowOf(context).registeredReceivers.count {
        it.intentFilter.hasAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
    }

    @Test
    fun `a file that can't be written fails at once, taking nothing`() {
        // A folder where the file goes, so writing it fails.
        file.deleteRecursively()
        file.mkdirs()
        val endings = mutableListOf<Ending>()
        val player = AndroidMidiPlayer(context)
        player.play(midi, 0) { endings += it }
        assertEquals(listOf(Ending.FAILED), endings)
        assertNull(audio.lastAudioFocusRequest, "the sound was never asked for")
        assertEquals(0, receivers())
        assertNull(player.position)
        file.deleteRecursively()
    }

    @Test
    fun `the sound kept by another app ends it at once, as interrupted, taking nothing`() {
        file.deleteRecursively()
        audio.setNextFocusRequestResponse(AudioManager.AUDIOFOCUS_REQUEST_FAILED)
        val endings = mutableListOf<Ending>()
        val player = AndroidMidiPlayer(context)
        player.play(midi, 0) { endings += it }
        assertEquals(listOf(Ending.INTERRUPTED), endings)
        assertEquals(0, receivers())
        assertNull(player.position)
    }

    @Test
    fun `a file the synthesizer can't open fails at once, letting go of all it took`() {
        file.deleteRecursively()
        ShadowMediaPlayer.addException(DataSource.toDataSource(file.path), IOException("can't open"))
        val endings = mutableListOf<Ending>()
        val player = AndroidMidiPlayer(context)
        player.play(midi, 0) { endings += it }
        assertEquals(listOf(Ending.FAILED), endings)
        val asked = assertNotNull(audio.lastAudioFocusRequest).audioFocusRequest
        assertEquals(asked, audio.lastAbandonedAudioFocusRequest, "the sound was given back")
        assertEquals(0, receivers())
        assertNull(player.position)
        // And it plays the next time, when it can.
        ShadowMediaPlayer.resetStaticState()
        ShadowMediaPlayer.addMediaInfo(DataSource.toDataSource(file.path), ShadowMediaPlayer.MediaInfo(1_000, 0))
        player.play(midi, 0) { endings += it }
        assertEquals(1, receivers())
        player.stop()
        assertEquals(0, receivers())
        assertTrue(endings.size == 1, "stopping isn't an ending")
    }
}
