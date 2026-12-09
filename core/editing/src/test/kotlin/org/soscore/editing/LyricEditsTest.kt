package org.soscore.editing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import org.soscore.layout.ElementRef
import org.soscore.model.ElementId
import org.soscore.model.IdSource
import org.soscore.model.Lyric
import org.soscore.model.NoteEvent
import org.soscore.model.Score
import org.soscore.model.Syllabic

/** Entering lyrics a syllable at a time, as the lyrics field does. */
class LyricEditsTest {
    private val n = Notation()

    private fun done(edit: Edit, score: Score): EditResult.Done =
        assertIs<EditResult.Done>(edit.apply(score, emptySet(), IdSource.counting()))

    private fun Score.notes(): List<NoteEvent> =
        parts[0].measures.flatMap { it.staves[0].events }.filterIsInstance<NoteEvent>()

    /** Types [syllables] in order from the first note, each ended as given, as the field does. */
    private fun typed(score: Score, vararg syllables: Pair<String, LyricEnd>, verse: Int = 1): Score {
        var s = score
        var at: ElementId? = s.notes().first().id
        for ((text, end) in syllables) {
            val id = checkNotNull(at)
            val next = LyricEdits.next(s, id)
            // As the field does: an edit only where something changes, else just a move.
            if (LyricEdits.changes(s, id, verse, text, end)) {
                s =
                    done(LyricEdits.set(id, verse, text, end, next), s).score
            }
            at = next
        }
        return s
    }

    @Test
    fun `a hyphen joins syllables into a word, and a space ends it`() {
        val s = typed(
            n.score("C5q D5q E5q F5q", "G5w"),
            "Glo" to LyricEnd.SYLLABLE,
            "ri" to LyricEnd.SYLLABLE,
            "a" to LyricEnd.WORD,
            "in" to LyricEnd.WORD,
        )
        assertEquals(
            listOf(
                Lyric(1, "Glo", Syllabic.FIRST),
                Lyric(1, "ri", Syllabic.MIDDLE),
                Lyric(1, "a", Syllabic.LAST),
                Lyric(1, "in"),
            ),
            s.notes().take(4).map { it.lyrics.single() },
        )
    }

    @Test
    fun `an underscore holds a syllable, and again with nothing typed, over the note after too`() {
        val s = typed(
            n.score("C5q D5q E5q F5q"),
            "Ah" to LyricEnd.HELD,
            "" to LyricEnd.HELD,
            "oh" to LyricEnd.WORD,
        )
        assertEquals(listOf(Lyric(1, "Ah", held = true)), s.notes()[0].lyrics)
        assertEquals(emptyList(), s.notes()[1].lyrics)
        assertEquals(listOf(Lyric(1, "oh")), s.notes()[2].lyrics)
        // Nothing typed after a syllable not held makes it held.
        val joined = typed(n.score("C5q D5q E5q F5q"), "Ah" to LyricEnd.WORD, "" to LyricEnd.HELD)
        assertEquals(listOf(Lyric(1, "Ah", held = true)), joined.notes()[0].lyrics)
    }

    @Test
    fun `changing a syllable in place keeps its place in its word, and clearing it takes it away`() {
        val s = typed(n.score("C5q D5q E5h"), "Glo" to LyricEnd.SYLLABLE, "ri" to LyricEnd.WORD)
        val glo = s.notes()[0].id
        val changed = done(LyricEdits.set(glo, 1, "Gla", LyricEnd.KEEP, null), s)
        assertEquals(Lyric(1, "Gla", Syllabic.FIRST), changed.score.notes()[0].lyrics.single())
        assertEquals(setOf<ElementRef>(ElementRef.LyricRef(glo, 1)), changed.selection)
        assertEquals("Entered Gla", changed.done)
        val cleared = done(LyricEdits.set(glo, 1, " ", LyricEnd.KEEP, null), changed.score)
        assertEquals(emptyList(), cleared.score.notes()[0].lyrics)
        assertEquals("Took away the lyric", cleared.done)
        assertFalse(LyricEdits.changes(cleared.score, glo, 1, "", LyricEnd.KEEP))
        assertTrue(LyricEdits.changes(cleared.score, glo, 2, "and", LyricEnd.KEEP))
    }

    @Test
    fun `verses are kept apart, and moving on selects the next note, past rests and barlines`() {
        val s = n.score("C5h r:h", "D5w")
        val (c, d) = s.notes().map { it.id }
        assertEquals(d, LyricEdits.next(s, c))
        assertEquals(null, LyricEdits.next(s, d))
        assertEquals(c, LyricEdits.previous(s, d))
        val one = done(LyricEdits.set(c, 1, "one", LyricEnd.WORD, d), s)
        assertEquals(setOf<ElementRef>(ElementRef.NoteRef(d, 0)), one.selection)
        val two = done(LyricEdits.set(c, 2, "two", LyricEnd.WORD, d), one.score).score
        assertEquals(listOf(Lyric(1, "one"), Lyric(2, "two")), two.notes()[0].lyrics)
    }

    private fun lyricOf(score: Score, i: Int, verse: Int = 1) = ElementRef.LyricRef(score.notes()[i].id, verse)

    @Test
    fun `Delete takes away a selected syllable, and the word is broken there, with no hyphen left`() {
        val s = typed(
            n.score("C5q D5q E5q F5q"),
            "Glo" to LyricEnd.SYLLABLE,
            "ri" to LyricEnd.SYLLABLE,
            "a" to LyricEnd.WORD,
        )
        val selection = setOf<ElementRef>(lyricOf(s, 1))
        assertEquals(LyricEdits.remove, LengthEdits.deletion(s, selection))
        assertEquals(listOf("Remove lyric"), LyricEdits.available(s, selection).map { it.name })
        val removed = assertIs<EditResult.Done>(LyricEdits.remove.apply(s, selection, IdSource.counting()))
        assertEquals("Removed the lyric ri", removed.done)
        assertEquals(setOf<ElementRef>(ElementRef.NoteRef(s.notes()[1].id, 0)), removed.selection)
        assertEquals(
            listOf(listOf(Lyric(1, "Glo")), emptyList(), listOf(Lyric(1, "a"))),
            removed.score.notes().take(3).map { it.lyrics },
        )
    }

    @Test
    fun `clearing a syllable in the lyrics field breaks its word there, as Delete does`() {
        val s = typed(
            n.score("C5q D5q E5q F5q"),
            "Glo" to LyricEnd.SYLLABLE,
            "ri" to LyricEnd.SYLLABLE,
            "a" to LyricEnd.WORD,
        )
        val ri = s.notes()[1].id
        val cleared = done(LyricEdits.set(ri, 1, "", LyricEnd.KEEP, null), s).score
        assertEquals(
            listOf(listOf(Lyric(1, "Glo")), emptyList(), listOf(Lyric(1, "a"))),
            cleared.notes().take(3).map { it.lyrics },
        )
        // Cleared and held: the word's broken, and the syllable before is held over the note.
        val held = done(LyricEdits.set(ri, 1, "", LyricEnd.HELD, null), s).score
        assertEquals(listOf(Lyric(1, "Glo", held = true)), held.notes()[0].lyrics)
        assertEquals(listOf(Lyric(1, "a")), held.notes()[2].lyrics)
    }

    @Test
    fun `the inspector shows a syllable and changes its text, place in its word, hold and verse`() {
        val s = typed(n.score("C5q D5q E5h"), "Glo" to LyricEnd.SYLLABLE, "ri" to LyricEnd.WORD)
        val ri = setOf<ElementRef>(lyricOf(s, 1))
        val lyric = Lyric(1, "ri", Syllabic.LAST)
        assertEquals(Inspection.OfLyric(lyric), Inspector.of(s, ri))
        fun change(to: Lyric, from: Score = s, selection: Set<ElementRef> = ri) =
            assertIs<EditResult.Done>(LyricEdits.change(to).apply(from, selection, IdSource.counting()))
        assertEquals("ra", change(lyric.copy(text = "ra")).score.notes()[1].lyrics.single().text)
        assertEquals(
            Syllabic.MIDDLE,
            change(lyric.copy(syllabic = Syllabic.MIDDLE)).score.notes()[1].lyrics.single().syllabic,
        )
        assertTrue(change(lyric.copy(held = true)).score.notes()[1].lyrics.single().held)
        val moved = change(lyric.copy(verse = 2))
        assertEquals(listOf(lyric.copy(verse = 2)), moved.score.notes()[1].lyrics)
        assertEquals(setOf<ElementRef>(lyricOf(s, 1, 2)), moved.selection)
        // A verse the note has a syllable in already is refused.
        val both = done(LyricEdits.set(s.notes()[1].id, 3, "and", LyricEnd.WORD, null), s).score
        assertIs<EditResult.Refused>(LyricEdits.change(lyric.copy(verse = 3)).apply(both, ri))
    }

    @Test
    fun `a note copied and pasted takes its words with it`() {
        val s = typed(n.score("C5q D5q E5h"), "Sing" to LyricEnd.WORD)
        val onto = setOf<ElementRef>(ElementRef.NoteRef(s.notes()[1].id, 0))
        val pasted = assertIs<EditResult.Done>(MoveEdits.paste(s.notes()[0]).apply(s, onto, IdSource.counting()))
        assertEquals(listOf(Lyric(1, "Sing")), pasted.score.notes()[1].lyrics)
    }

    @Test
    fun `an extender's stop stays on the last part of a split note, and holding on past it takes it away`() {
        val s = typed(n.score("C5h D5h", "E5w"), "Ah" to LyricEnd.HELD)
        val d = s.notes()[1]
        val stopped = s.copy(
            parts = s.parts.map { p ->
                p.copy(
                    measures = p.measures.map { m ->
                        m.copy(
                            staves = m.staves.map { st ->
                                st.copy(
                                    events = st.events.map {
                                        if (it.id == d.id) (it as NoteEvent).copy(extenderEnds = setOf(1)) else it
                                    },
                                )
                            },
                        )
                    },
                )
            },
        )
        val longer = assertIs<EditResult.Done>(
            LengthEdits.longer.apply(stopped, setOf(ElementRef.NoteRef(d.id, 0)), IdSource.counting()),
        )
        val parts = longer.score.notes().filter { it.notes.single().pitch == d.notes.single().pitch }
        assertEquals(listOf(emptySet(), setOf(1)), parts.map { it.extenderEnds })
        // "_" with nothing typed on the note after the stop: held on over it, and the stop's gone.
        val e = stopped.notes()[2]
        val held = done(LyricEdits.set(e.id, 1, "", LyricEnd.HELD, null), stopped).score
        assertEquals(emptySet(), held.notes()[1].extenderEnds)
    }
}
