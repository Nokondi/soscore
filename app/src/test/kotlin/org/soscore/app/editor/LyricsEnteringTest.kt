package org.soscore.app.editor

import kotlin.test.assertEquals
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.junit.Test
import org.soscore.editing.Edit
import org.soscore.editing.EditResult
import org.soscore.editing.LyricEnd
import org.soscore.layout.ElementRef
import org.soscore.layout.ScoreDescriber
import org.soscore.layout.ScoreLayouter
import org.soscore.model.Duration
import org.soscore.model.ElementId
import org.soscore.model.Lyric
import org.soscore.model.Measure
import org.soscore.model.Note
import org.soscore.model.NoteEvent
import org.soscore.model.Part
import org.soscore.model.Pitch
import org.soscore.model.Score
import org.soscore.model.ScoreMetadata
import org.soscore.model.Step
import org.soscore.model.Syllabic

/**
 * The lyrics field's syllables against edits still being made: whether one changes anything is decided by the session,
 * after the edits before it, not by the score shown, which may not have them yet.
 */
class LyricsEnteringTest {
    private val notes = listOf(Step.C, Step.D, Step.E, Step.F).mapIndexed { i, step ->
        NoteEvent(ElementId("n$i"), listOf(Note(Pitch(step, 5))), Duration.QUARTER)
    }.let { listOf(it[0].copy(lyrics = listOf(Lyric(1, "a")))) + it.drop(1) }

    private val shown = Score(
        ScoreMetadata(),
        listOf(Part(ElementId("p"), "Voice", listOf(Measure.singleStaff(ElementId("m"), notes)))),
    )

    private val state = MutableStateFlow(
        EditorUiState(shown, ScoreLayouter().layout(shown), selection = setOf(ElementRef.NoteRef(notes[0].id, 0))),
    )

    /** The edits the field asks for, not yet made: the score shown stays as it was. */
    private val queued = mutableListOf<Pair<Edit, (Score) -> Boolean>>()

    private val lyrics = LyricsEntering(
        state,
        { change -> state.update(change) },
        { edit, changes, _ -> queued += edit to changes },
        ScoreDescriber(shown)::describe,
    )

    /** The score once the session has made the queued edits, in order, each only where it changes something. */
    private fun session(): Score = queued.fold(shown) { score, (edit, changes) ->
        if (changes(score)) (edit.apply(score, emptySet()) as EditResult.Done).score else score
    }

    private fun Score.lyricOf(i: Int) = (parts[0].measures[0].staves[0].events[i] as NoteEvent).lyric(1)?.text

    @Test
    fun `a syllable changed, then changed back before the change is shown, is changed back`() {
        lyrics.open()
        lyrics.typeAsWritten("X")
        lyrics.next(LyricEnd.WORD)
        // Back on it before the shown score has "X": the field shows what was typed.
        lyrics.previous()
        assertEquals("X", state.value.lyricEntry?.text)
        lyrics.typeAsWritten("a")
        lyrics.done()
        assertEquals("a", session().lyricOf(0))
    }

    @Test
    fun `a soft keyboard committing a word with its space enters the word and moves on, as Space does`() {
        lyrics.open()
        assertEquals(true, lyrics.type("hel"))
        // The keyboard's suggestion, taken: the whole word replaced, with a space after it.
        assertEquals(false, lyrics.type("hello "))
        assertEquals(notes[1].id, state.value.lyricEntry?.eventId)
        assertEquals("hello", session().lyricOf(0))
        // A hyphen after a corrected syllable moves on too, joined to the next.
        lyrics.type("glo")
        lyrics.type("Glo-")
        assertEquals(notes[2].id, state.value.lyricEntry?.eventId)
        assertEquals(Syllabic.FIRST, session().notesLyric(1)?.syllabic)
    }

    @Test
    fun `deleting back to a hyphen typed as text, or moving the caret, doesn't move on`() {
        lyrics.open()
        lyrics.typeAsWritten("a-b")
        assertEquals(true, lyrics.type("a-"))
        assertEquals(true, lyrics.type("a-"))
        assertEquals(notes[0].id, state.value.lyricEntry?.eventId)
        assertEquals("a-", state.value.lyricEntry?.text)
    }

    private fun Score.notesLyric(i: Int) = (parts[0].measures[0].staves[0].events[i] as NoteEvent).lyric(1)

    @Test
    fun `a move that changes nothing makes no edit, and says where the field is`() {
        lyrics.open()
        lyrics.next(LyricEnd.KEEP)
        assertEquals(shown, session())
        assertEquals("Verse 1, D 5, quarter note, beat 2, measure 1", state.value.status)
    }
}
