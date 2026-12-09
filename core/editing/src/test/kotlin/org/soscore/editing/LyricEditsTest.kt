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
}
