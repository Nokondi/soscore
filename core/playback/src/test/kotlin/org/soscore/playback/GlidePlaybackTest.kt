package org.soscore.playback

import kotlin.test.Test
import kotlin.test.assertEquals
import org.soscore.model.Duration
import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.Glide
import org.soscore.model.Measure
import org.soscore.model.Note
import org.soscore.model.NoteEvent
import org.soscore.model.Part
import org.soscore.model.Pitch
import org.soscore.model.Score
import org.soscore.model.ScoreMetadata
import org.soscore.model.Step

/** Glides from notes tied into the note they're on: as a note split over a barline has. */
class GlidePlaybackTest {
    private var n = 0
    private val q = Duration.QUARTER.ticks

    private fun note(step: Step, tied: Boolean = false, glide: Glide? = null) =
        NoteEvent(ElementId("e${n++}"), listOf(Note(Pitch(step, 4), tied)), Duration.QUARTER, glide = glide)

    private fun played(vararg measures: List<Event>) = Timelines.of(
        Score(
            ScoreMetadata(),
            listOf(Part(ElementId("p"), "Piano", measures.map { Measure.singleStaff(ElementId("m${n++}"), it) })),
        ),
    ).notes.sortedBy { it.start }.map { Triple(it.pitch, it.start, it.length) }

    @Test
    fun `a slide from a note tied into it sounds from where it was struck, and slides in its second half`() {
        // C tied into C, which slides to E: C held a quarter and a half, then C sharp, D and D sharp.
        val sixth = q / 6
        val played = played(
            listOf(note(Step.C, tied = true), note(Step.C, glide = Glide.SLIDE), note(Step.E), note(Step.F)),
        )
        assertEquals(
            listOf(60 to 0, 61 to q + 3 * sixth, 62 to q + 4 * sixth, 63 to q + 5 * sixth, 64 to 2 * q),
            played.filter { it.second < 3 * q }.map { it.first to it.second },
        )
        assertEquals(Triple(60, 0, q + q / 2), played.first(), "struck once, held into the slide")
    }

    @Test
    fun `a note split over a barline, glide on its last part, glides from there`() {
        val played = played(
            listOf(note(Step.C), note(Step.C), note(Step.C), note(Step.G, tied = true)),
            listOf(note(Step.G, glide = Glide.GLISSANDO), note(Step.C).copy(notes = listOf(Note(Pitch(Step.C, 5))))),
        )
        val g = played.single { it.first == 67 }
        assertEquals(3 * q to q + q / 2, g.second to g.third, "the G held from the third beat to halfway through")
        // A and B, in C major, between G and C over its second half.
        assertEquals(listOf(69, 71), played.filter { it.second in 4 * q + q / 2 until 5 * q }.map { it.first })
    }
}
