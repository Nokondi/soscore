package org.soscore.layout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.soscore.layout.LayoutItem.LineItem
import org.soscore.layout.LayoutItem.TextItem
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

/** Lyrics drawn as Gould sets them: under the staff, a line to a verse, with hyphens and extenders. */
class LyricsLayoutTest {
    private var n = 0

    private fun note(step: Step = Step.C, octave: Int = 5, d: Duration = Duration.QUARTER, vararg lyrics: Lyric) =
        NoteEvent(ElementId("n${n++}"), listOf(Note(Pitch(step, octave))), d, lyrics = lyrics.toList())

    private fun sung(vararg lyrics: Lyric) = note(lyrics = lyrics)

    private fun rest() = RestEvent(ElementId("r${n++}"), Duration.QUARTER)

    private fun score(vararg measures: List<Event>) = Score(
        ScoreMetadata(),
        listOf(Part(ElementId("p"), "Voice", measures.map { Measure.singleStaff(ElementId("m${n++}"), it) })),
    )

    private fun pages(score: Score) = ScoreLayouter().layout(score).pages

    private fun words(page: PageLayout) =
        page.items.filterIsInstance<TextItem>().filter { it.size == LyricMetrics.SIZE }

    private fun word(page: PageLayout, text: String) = words(page).single { it.text == text }

    private fun lines(page: PageLayout) =
        page.items.filterIsInstance<LineItem>().filter { it.thickness == LyricMetrics.THICKNESS && it.y1 == it.y2 }

    private fun isHyphen(line: LineItem) = kotlin.math.abs(line.x2 - line.x1 - LyricMetrics.HYPHEN) < EPSILON

    private fun hyphens(page: PageLayout) = lines(page).filter(::isHyphen)

    private fun extenders(page: PageLayout) = lines(page).filterNot(::isHyphen)

    /** Where the [index]th event of measure [measure] on the first line is. */
    private fun noteX(page: PageLayout, measure: Int, index: Int) =
        page.systems.first().measures[measure].positions.xs[index]

    @Test
    fun `a word is centred under its note, below the staff, and a held one starts at it`() {
        val a = sung(Lyric(1, "Sing"))
        val b = sung(Lyric(1, "low", held = true))
        val page = pages(score(listOf(a, b, note(), note()))).first()
        val sing = word(page, "Sing")
        val centre = sing.x + LyricMetrics.width("Sing") / 2
        assertEquals(noteX(page, 0, 0) + Engraving.headWidth / 2, centre, 0.01f)
        assertEquals(noteX(page, 0, 1), word(page, "low").x, 0.01f)
        val staffBottom = page.systems.single().staves.single().bottom
        assertTrue(sing.y > staffBottom + LyricMetrics.BELOW_STAFF, "below the staff")
    }

    @Test
    fun `each verse is a line of its own, level across the line of music, below its lowest note`() {
        val low = note(Step.A, 3, Duration.QUARTER, Lyric(1, "deep"), Lyric(2, "and"))
        val page = pages(score(listOf(sung(Lyric(1, "one"), Lyric(2, "two")), low, sung(Lyric(1, "three")), note())))
            .first()
        val verse1 = words(page).filter { it.text in setOf("one", "deep", "three") }.map { it.y }.toSet()
        val verse2 = words(page).filter { it.text in setOf("two", "and") }.map { it.y }.toSet()
        assertEquals(1, verse1.size, "one level")
        assertEquals(LyricMetrics.LINE, verse2.single() - verse1.single(), 0.01f)
        // Clear of the A below the staff, with its ledger line.
        val lowHead = page.hitTargets.single { it.ref == ElementRef.NoteRef(low.id, 0) }.bounds.bottom
        assertTrue(verse1.single() - LyricMetrics.SIZE * TextMetrics.ASCENT > lowHead - Engraving.HIT_SLOP)
    }

    @Test
    fun `a word's syllables are joined by hyphens, and a held syllable's extender ends at its last note`() {
        val glo = sung(Lyric(1, "Glo", Syllabic.FIRST))
        val ri = sung(Lyric(1, "ri", Syllabic.MIDDLE))
        val a = sung(Lyric(1, "a", Syllabic.LAST, held = true))
        val held = note()
        val page = pages(score(listOf(glo, ri, a, held), listOf(rest(), note(), note(), note()))).first()
        val gloEnd = word(page, "Glo").x + LyricMetrics.width("Glo")
        val riStart = word(page, "ri").x
        val hyphen = hyphens(page).first()
        assertEquals((gloEnd + riStart) / 2, (hyphen.x1 + hyphen.x2) / 2, 0.01f)
        assertEquals(2, hyphens(page).size)
        val extender = extenders(page).single()
        assertEquals(noteX(page, 0, 3) + Engraving.headWidth, extender.x2, 0.01f)
        assertEquals(word(page, "a").y, extender.y1)
    }

    @Test
    fun `an extender stops at a rest, and a syllable not held over any note has none`() {
        val page = pages(
            score(listOf(sung(Lyric(1, "oh", held = true)), note(), rest(), sung(Lyric(1, "ah", held = true)))),
        ).first()
        assertEquals(1, extenders(page).size)
    }

    @Test
    fun `wide words on short notes are spaced so they don't touch`() {
        val texts = listOf("Hallelujah", "everlasting", "wonderfully", "magnificent")
        val events = texts.map { note(d = Duration.EIGHTH, lyrics = arrayOf(Lyric(1, it))) } + List(4) { rest() }
            .take(2).map { RestEvent(ElementId("r${n++}"), Duration.QUARTER) }
        val page = pages(score(events)).first()
        val boxes = texts.map { word(page, it) }.map { it.x to it.x + LyricMetrics.width(it.text) }
        boxes.zipWithNext().forEach { (a, b) -> assertTrue(b.first >= a.second, "$a and $b don't meet") }
    }

    @Test
    fun `verses are numbered before their first syllable, unless the text starts with a number`() {
        val two = pages(score(listOf(sung(Lyric(1, "one"), Lyric(2, "two")), note(), note(), note()))).first()
        assertEquals(listOf("1.", "2."), words(two).filter { it.align == TextAlign.RIGHT }.map { it.text })
        val numbered = pages(score(listOf(sung(Lyric(1, "1.one"), Lyric(2, "2.two")), note(), note(), note())))
        assertEquals(emptyList(), words(numbered.first()).filter { it.align == TextAlign.RIGHT })
        val one = pages(score(listOf(sung(Lyric(1, "one")), note(), note(), note()))).first()
        assertEquals(emptyList(), words(one).filter { it.align == TextAlign.RIGHT })
    }

    @Test
    fun `a word going on into the next line has a hyphen at the end of the line and again at the start of the next`() {
        // A long word, a syllable to a measure, over more measures than fit on a line.
        val measures = List(MEASURES) { i ->
            val syllabic = if (i == MEASURES - 1) {
                Syllabic.LAST
            } else if (i == 0) {
                Syllabic.FIRST
            } else {
                Syllabic.MIDDLE
            }
            listOf<Event>(note(d = Duration.WHOLE, lyrics = arrayOf(Lyric(1, "la", syllabic))))
        }
        val page = pages(score(*measures.toTypedArray())).first()
        val systems = page.systems
        assertTrue(systems.size > 1)
        val second = systems[1]
        val firstWord = words(page).filter { it.y > second.top && it.y < second.bottom + 2 * LyricMetrics.LINE + 4f }
            .minOf { it.x }
        val before = hyphens(page).filter { it.y1 > second.top && it.y1 < second.bottom + 8f && it.x2 < firstWord }
        assertEquals(1, before.size, "a hyphen before the line's first syllable")
        val lastOfFirst = words(page).filter { it.y < second.top }.maxOf { it.x }
        assertTrue(hyphens(page).any { it.y1 < second.top && it.x1 > lastOfFirst }, "and after the first line's last")
    }

    @Test
    fun `changing a word redraws the line that a hyphen into it starts on`() {
        val measures = List(MEASURES) { i ->
            listOf<Event>(note(d = Duration.WHOLE, lyrics = arrayOf(Lyric(1, "la", Syllabic.WHOLE))))
        }
        val layouter = ScoreLayouter()
        val before = score(*measures.toTypedArray())
        val first = layouter.layout(before).pages.first()
        val lineEnd = first.systems[0].measures.size
        // The last syllable of the first line now goes on into the next line's first.
        val joined = before.copy(
            parts = before.parts.map { part ->
                part.copy(
                    measures = part.measures.mapIndexed { i, m ->
                        if (i != lineEnd - 1) {
                            m
                        } else {
                            m.copy(
                                staves = m.staves.map { s ->
                                    s.copy(
                                        events = s.events.map {
                                            (it as NoteEvent).copy(lyrics = listOf(Lyric(1, "la", Syllabic.FIRST)))
                                        },
                                    )
                                },
                            )
                        }
                    },
                )
            },
        )
        val after = layouter.layout(joined).pages.first()
        assertEquals(hyphens(first).size + 2, hyphens(after).size)
    }

    @Test
    fun `a hyphen added within one line redraws only that line`() {
        val measures = List(MANY) { listOf<Event>(note(d = Duration.WHOLE, lyrics = arrayOf(Lyric(1, "la")))) }
        val layouter = ScoreLayouter()
        val before = score(*measures.toTypedArray())
        val lines = layouter.layout(before).pages.flatMap { it.systems }
        assertTrue(lines.size > 2)
        // Two words in the middle of the second line made one, joined by a hyphen: clear of the measures either side
        // of the line, which its neighbours' drawing depends on too.
        assertTrue(lines[1].measures.size >= 4)
        val first = before.parts[0].measures.indexOfFirst { it.id == lines[1].measures[1].measureId }
        val joined = before.copy(
            parts = before.parts.map { part ->
                part.copy(
                    measures = part.measures.mapIndexed { i, m ->
                        val syllabic = when (i) {
                            first -> Syllabic.FIRST
                            first + 1 -> Syllabic.LAST
                            else -> return@mapIndexed m
                        }
                        m.copy(
                            staves = m.staves.map { s ->
                                s.copy(
                                    events = s.events.map {
                                        (it as NoteEvent).copy(lyrics = listOf(Lyric(1, "la", syllabic)))
                                    },
                                )
                            },
                        )
                    },
                )
            },
        )
        layouter.layout(joined)
        assertEquals(1, layouter.lastWork.second, "lines drawn afresh")
    }

    private companion object {
        const val MEASURES = 24
        const val MANY = 80
        const val EPSILON = 0.001f
    }

    @Test
    fun `an extender stops on the note a file says it does, though the notes after have no words`() {
        val stop = note().copy(extenderEnds = setOf(1))
        val page = pages(score(listOf(sung(Lyric(1, "Ah", held = true)), stop, note(), note()))).first()
        assertEquals(noteX(page, 0, 1) + Engraving.headWidth, extenders(page).single().x2, 0.01f)
    }
}
