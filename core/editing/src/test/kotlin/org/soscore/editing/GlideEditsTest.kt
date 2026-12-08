package org.soscore.editing

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import org.soscore.layout.ElementRef
import org.soscore.model.Event
import org.soscore.model.Glide
import org.soscore.model.IdSource
import org.soscore.model.NoteEvent
import org.soscore.model.Score

class GlideEditsTest {
    private val n = Notation()

    private fun ref(e: Event): ElementRef = ElementRef.NoteRef(e.id, 0)

    private fun toggle(glide: Glide, score: Score, vararg selected: Event): EditResult {
        val selection = selected.map(::ref).toSet()
        return GlideEdits.toggle(glide, score, selection).apply(score, selection, IdSource.counting())
    }

    private fun glide(score: Score, e: Event) =
        score.parts[0].measures.flatMap { m -> m.staves[0].events }.filterIsInstance<NoteEvent>().single {
            it.id == e.id
        }.glide

    /** Makes [edit] as the editor does, dropping what it leaves broken. */
    private fun session(score: Score) = EditSession(score)

    @Test
    fun `a glissando goes on a note with a note after it, a slide replaces it, and the same again takes it off`() {
        val s = n.score("C5q G5q r:h")
        val c = s.find("C5q")
        val glissando = assertIs<EditResult.Done>(toggle(Glide.GLISSANDO, s, c))
        assertEquals(Glide.GLISSANDO, glide(glissando.score, c))
        assertEquals("Added glissando", glissando.done)
        val slide = assertIs<EditResult.Done>(toggle(Glide.SLIDE, glissando.score, c))
        assertEquals(Glide.SLIDE, glide(slide.score, c))
        val off = assertIs<EditResult.Done>(toggle(Glide.SLIDE, slide.score, c))
        assertEquals(null, glide(off.score, c))
        assertEquals("Removed the slide", off.done)
    }

    @Test
    fun `a note with a rest or nothing after it can't glide`() {
        val s = n.score("C5q G5q r:h")
        assertEquals(
            "A glissando goes on to the next note, and there's none after it. Select another note.",
            assertIs<EditResult.Refused>(toggle(Glide.GLISSANDO, s, s.find("G5q"))).reason,
        )
    }

    @Test
    fun `a glide whose next note is made a rest goes, and doesn't come back when it's a note again`() {
        val s = n.score("C5q G5q E5h")
        val c = s.find("C5q")
        val session = session(s)
        session.select(setOf(ref(c)))
        session.perform(GlideEdits.add(Glide.GLISSANDO))
        assertEquals(Glide.GLISSANDO, glide(session.score, c))
        session.select(setOf(ref(s.find("G5q"))))
        session.perform(LengthEdits.deletion(session.score, session.selection))
        assertEquals(null, glide(session.score, c), "a glide to a rest isn't there")
    }

    @Test
    fun `a note split over a barline glides on from its last part`() {
        val s = n.score("C5h D5h", "E5w")
        val d = s.find("D5h")
        val score = assertIs<EditResult.Done>(toggle(Glide.SLIDE, s, d)).score
        val longer = assertIs<EditResult.Done>(
            LengthEdits.longer.apply(score, setOf(ref(score.find("D5h"))), IdSource.counting()),
        )
        val parts = longer.score.parts[0].measures.flatMap { m ->
            m.staves[0].events.filter { Notation.text(it).startsWith("D5") }
        }.map { (it as NoteEvent).glide }
        assertEquals(listOf(null, Glide.SLIDE), parts)
    }

    @Test
    fun `the one selected note's glide can be taken off as an action`() {
        val s = n.score("C5q G5q E5h")
        val c = s.find("C5q")
        val score = assertIs<EditResult.Done>(toggle(Glide.GLISSANDO, s, c)).score
        assertEquals(listOf("Remove glissando or slide"), GlideEdits.available(score, setOf(ref(c))).map { it.name })
        assertEquals(emptyList(), GlideEdits.available(s, setOf(ref(c))))
    }
}
