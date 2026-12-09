package org.soscore.layout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.soscore.model.Duration
import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.Lyric
import org.soscore.model.Measure
import org.soscore.model.Note
import org.soscore.model.NoteEvent
import org.soscore.model.Part
import org.soscore.model.Pitch
import org.soscore.model.RestEvent
import org.soscore.model.Score
import org.soscore.model.ScoreMetadata
import org.soscore.model.Step
import org.soscore.model.Syllabic

/** Lyrics as screen readers hear them: each syllable with its word, read after its note, and a verse read back. */
class LyricsSpokenTest {
    private var n = 0

    private fun note(vararg lyrics: Lyric, step: Step = Step.C, d: Duration = Duration.QUARTER) =
        NoteEvent(ElementId("n${n++}"), listOf(Note(Pitch(step, 5))), d, lyrics = lyrics.toList())

    private fun chord(vararg lyrics: Lyric) = NoteEvent(
        ElementId("n${n++}"),
        listOf(Note(Pitch(Step.C, 5)), Note(Pitch(Step.E, 5))),
        Duration.QUARTER,
        lyrics = lyrics.toList(),
    )

    private fun score(vararg measures: List<Event>) = Score(
        ScoreMetadata(),
        listOf(Part(ElementId("p"), "Voice", measures.map { Measure.singleStaff(ElementId("m${n++}"), it) })),
    )

    private fun lyric(e: NoteEvent, verse: Int = 1) = ElementRef.LyricRef(e.id, verse)

    @Test
    fun `a syllable is spoken with its word, its verse and where it is, and a held one with how long`() {
        val glo = note(Lyric(1, "Glo", Syllabic.FIRST), Lyric(2, "and"))
        val ri = note(Lyric(1, "ri", Syllabic.MIDDLE))
        val a = note(Lyric(1, "a", Syllabic.LAST, held = true))
        val s =
            score(listOf(glo, ri, a, note()), listOf(note(), RestEvent(ElementId("r"), Duration.HALF.copy()), note()))
        val d = ScoreDescriber(s)
        assertEquals("lyric, ri, in Gloria, verse 1, beat 2, measure 1", d.describe(lyric(ri)))
        assertEquals("lyric, and, verse 2, beat 1, measure 1", d.describe(lyric(glo, 2)))
        // Held over the last note of the measure and the first of the next, up to the rest.
        assertEquals("lyric, a, in Gloria, verse 1, held over 2 notes, beat 3, measure 1", d.describe(lyric(a)))
    }

    @Test
    fun `a note says it has lyrics, not what they are`() {
        val sung = note(Lyric(1, "Ah"))
        val s = score(listOf(sung, note(), chord(Lyric(1, "oh")), note()))
        val d = ScoreDescriber(s)
        assertEquals("C 5, quarter note, with lyrics, beat 1, measure 1", d.describe(ElementRef.NoteRef(sung.id, 0)))
        val c = s.parts[0].measures[0].staves[0].events[2]
        assertTrue(", with lyrics" in d.describe(ElementRef.EventRef(c.id)))
    }

    @Test
    fun `a lyric A is read as the word, while the note A is still read as the letter`() {
        val a = note(Lyric(1, "A"))
        val flat = note(Lyric(1, "A flat"))
        val d = ScoreDescriber(score(listOf(a, flat, note(step = Step.A), note())))
        // Nothing is added to a lone "A": a comma follows it, as a word.
        assertEquals("lyric, A, verse 1, beat 1, measure 1", Descriptions.spoken(d.describe(lyric(a))))
        // "A flat" in the words is read as written, not as the note A flat.
        val spokenFlat = Descriptions.spoken(d.describe(lyric(flat)))
        assertFalse("A​" in spokenFlat, spokenFlat)
        assertEquals("lyric, A flat, verse 1, beat 2, measure 1", spokenFlat.replace("⁠", ""))
        // The note A 5 still gets its mark.
        val noteA = Descriptions.spoken("A 5, quarter note")
        assertTrue(noteA.startsWith("A​"))
    }

    @Test
    fun `syllables are read just after their note, verse by verse, before the next note`() {
        val first = chord(Lyric(1, "one"), Lyric(2, "two"))
        val second = note(Lyric(1, "three"))
        val order = ScoreLayouter().layout(score(listOf(first, second, note(), note()))).navigationOrder
        val from = order.indexOf(ElementRef.NoteRef(first.id, 0))
        assertEquals(
            listOf(
                ElementRef.NoteRef(first.id, 0),
                ElementRef.NoteRef(first.id, 1),
                lyric(first),
                lyric(first, 2),
                ElementRef.NoteRef(second.id, 0),
                lyric(second),
            ),
            order.subList(from, from + 6),
        )
    }

    @Test
    fun `a syllable is tapped where it's drawn, and its hyphens and extender belong to it`() {
        val glo = note(Lyric(1, "Glo", Syllabic.FIRST))
        val ri = note(Lyric(1, "ri", Syllabic.LAST, held = true))
        val page = ScoreLayouter().layout(score(listOf(glo, ri, note(), note()))).pages.first()
        val text = page.items.filterIsInstance<LayoutItem.TextItem>().single { it.text == "Glo" }
        assertEquals(lyric(glo), text.owner)
        val hit = page.hitTest(text.x + 0.5f, text.y - 0.5f)
        assertEquals(lyric(glo), hit?.ref)
        val lines = page.items.filterIsInstance<LayoutItem.LineItem>().filter {
            it.thickness == LyricMetrics.THICKNESS && it.y1 == it.y2
        }
        assertEquals(setOf<ElementRef?>(lyric(glo), lyric(ri)), lines.map { it.owner }.toSet())
    }

    @Test
    fun `a verse is read as words from the selected syllable's word to the end of its line of music`() {
        val words = listOf(
            "Glo" to Syllabic.FIRST,
            "ri" to Syllabic.MIDDLE,
            "a" to Syllabic.LAST,
            "in" to Syllabic.WHOLE,
            "ex" to Syllabic.FIRST,
            "cel" to Syllabic.MIDDLE,
            "sis" to Syllabic.LAST,
            "De" to Syllabic.FIRST,
        ).map { (text, syllabic) -> note(Lyric(1, text, syllabic)) }
        val last = note(Lyric(1, "o", Syllabic.LAST))
        val s = score(words.take(4), words.drop(4), listOf(last, note(), note(), note()))
        val verses = ScoreDescriber(s).verses
        // From "ri", the whole of Gloria; to the end of measure 2, finishing the word that runs on past it.
        assertEquals("Gloria in excelsis Deo", verses.read(words[1].id, 1) { 1 })
        assertEquals("excelsis Deo", verses.read(words[5].id, 1) { 2 })
        assertEquals(null, verses.read(words[1].id, 2) { 2 })
    }

    @Test
    fun `a verse is read as the words its syllables say they are, where those either side of a break disagree`() {
        // "Glo" made a word of its own, as the inspector can, while "ri" still says it's the end of one.
        val glo = note(Lyric(1, "Glo"))
        val ri = note(Lyric(1, "ri", Syllabic.LAST))
        val s =
            score(listOf(glo, ri, note(Lyric(1, "a")), note()), listOf(note(Lyric(1, "past")), note(), note(), note()))
        val d = ScoreDescriber(s)
        assertEquals("lyric, ri, verse 1, beat 2, measure 1", d.describe(lyric(ri)))
        assertEquals("Glo ri a", d.verses.read(glo.id, 1) { 0 })
        // Nor does reading run on past the line's end for a syllable there that says it carries a word on, after one
        // that ends its word.
        val end = note(Lyric(1, "Glo"))
        val t = score(listOf(note(Lyric(1, "Sing")), end), listOf(note(Lyric(1, "ri", Syllabic.LAST)), note()))
        assertEquals("Glo", ScoreDescriber(t).verses.read(end.id, 1) { 0 })
    }

    @Test
    fun `a held syllable is held over the notes up to where its extender stops`() {
        val ah = note(Lyric(1, "Ah", held = true))
        val s = score(listOf(ah, note().copy(extenderEnds = setOf(1)), note(), note()))
        assertEquals("lyric, Ah, verse 1, held over 1 note, beat 1, measure 1", ScoreDescriber(s).describe(lyric(ah)))
    }
}
