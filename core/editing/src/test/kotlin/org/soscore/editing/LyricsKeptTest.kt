package org.soscore.editing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import org.soscore.layout.ElementRef
import org.soscore.model.Event
import org.soscore.model.IdSource
import org.soscore.model.Lyric
import org.soscore.model.NoteEvent
import org.soscore.model.Score
import org.soscore.model.Syllabic

/** Edits that move, split and copy notes keep the words sung to them. */
class LyricsKeptTest {
    private val n = Notation()

    private fun done(edit: Edit, score: Score, selection: Set<ElementRef>): EditResult.Done =
        assertIs<EditResult.Done>(edit.apply(score, selection, IdSource.counting()))

    /** [score] with [lyrics] on [event]. */
    private fun sung(score: Score, event: Event, vararg lyrics: Lyric): Score = score.copy(
        parts = score.parts.map { part ->
            part.copy(
                measures = part.measures.map { m ->
                    m.copy(
                        staves = m.staves.map { s ->
                            s.copy(
                                events = s.events.map {
                                    if (it.id == event.id) (it as NoteEvent).copy(lyrics = lyrics.toList()) else it
                                },
                            )
                        },
                    )
                },
            )
        },
    )

    private fun Score.lyrics(measure: Int): List<List<String>> = parts[0].measures[measure].staves[0].events.map {
        (it as? NoteEvent)?.lyrics.orEmpty().map { l -> "${l.verse}:${l.text}" }
    }

    @Test
    fun `a note made longer over a barline keeps its words on its first part, as a tied note's are`() {
        val s = n.score("C5h D5h", "E5w")
        val d = s.find("D5h")
        val score = sung(s, d, Lyric(1, "Glo", Syllabic.FIRST), Lyric(2, "and"))
        val longer = done(LengthEdits.longer, score, setOf(ElementRef.NoteRef(d.id, 0))).score
        assertEquals(listOf(emptyList(), listOf("1:Glo", "2:and")), longer.lyrics(0))
        assertEquals(listOf(emptyList<String>(), emptyList()), longer.lyrics(1))
    }

    @Test
    fun `copied measures paste with their words, and a note's pitch changed keeps them`() {
        val s = n.score("C5w", "D5w")
        val c = s.find("C5w")
        val score = sung(s, c, Lyric(1, "Sing", held = true))
        val range = Ranges.selection(score, Ranges.range(score, 0, 0, 0, 0))
        val clip = assertNotNull(Clipboard.copy(score, range))
        val pasted = done(Clipboard.paste(clip), score, setOf(ElementRef.NoteRef(score.find("D5w").id, 0))).score
        assertEquals(listOf(listOf("1:Sing")), pasted.lyrics(1))
        val up = done(NoteEdits.stepUp, pasted, setOf(ElementRef.NoteRef(c.id, 0))).score
        assertEquals(listOf(listOf("1:Sing")), up.lyrics(0))
    }
}
