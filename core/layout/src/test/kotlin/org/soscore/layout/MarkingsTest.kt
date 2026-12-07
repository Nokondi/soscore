package org.soscore.layout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.soscore.layout.LayoutItem.GlyphItem
import org.soscore.layout.LayoutItem.LineItem
import org.soscore.layout.LayoutItem.TextItem
import org.soscore.layout.smufl.Glyph
import org.soscore.model.Barline
import org.soscore.model.Clef
import org.soscore.model.Direction
import org.soscore.model.DirectionContent
import org.soscore.model.Duration
import org.soscore.model.DynamicMark
import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.KeySignature
import org.soscore.model.Measure
import org.soscore.model.Note
import org.soscore.model.NoteEvent
import org.soscore.model.NoteValue
import org.soscore.model.Part
import org.soscore.model.Pitch
import org.soscore.model.Placement
import org.soscore.model.Score
import org.soscore.model.ScoreMetadata
import org.soscore.model.Step
import org.soscore.model.TimeSignature
import org.soscore.model.TitleBlock

/** Barlines, repeats, directions and first-page text. */
class MarkingsTest {
    private var n = 0
    private fun id() = ElementId("x${n++}")
    private fun note(step: Step, octave: Int, d: Duration = Duration.QUARTER) =
        NoteEvent(id(), listOf(Note(Pitch(step, octave))), d)
    private fun fourQuarters(octave: Int = 5) = listOf(Step.C, Step.D, Step.E, Step.F).map { note(it, octave) }
    private fun measure(events: List<Event> = fourQuarters(), first: Boolean = false) =
        Measure.singleStaff(id(), events, Clef.TREBLE.takeIf { first }, KeySignature.C_MAJOR.takeIf { first })
            .copy(time = TimeSignature(4, 4).takeIf { first })
    private fun score(vararg measures: Measure, metadata: ScoreMetadata = ScoreMetadata()) =
        Score(metadata, listOf(Part(ElementId("p"), "Violin", measures.toList())))

    private val layouter = ScoreLayouter()
    private fun glyphs(page: PageLayout, g: Glyph) = page.items.filterIsInstance<GlyphItem>().filter { it.glyph == g }

    /** Lines through the whole staff: barlines, not stems. */
    private fun verticals(page: PageLayout): List<LineItem> {
        val staff = page.systems.first().staves.first()
        return page.items.filterIsInstance<LineItem>().filter {
            it.x1 == it.x2 && it.y1 <= staff.top && it.y2 >= staff.bottom
        }
    }

    @Test
    fun `barline types and repeats are drawn, selectable and described`() {
        val m1 = measure(first = true).copy(endBarline = Barline.DOUBLE)
        val m2 = measure()
        val m3 = measure().copy(startRepeat = true, endBarline = Barline.REPEAT_END)
        val m4 = measure()
        val s = score(m1, m2, m3, m4)
        val layout = layouter.layout(s)
        val page = layout.pages.single()
        val slots = page.systems.single().measures
        fun linesNear(x: Float) = verticals(page).filter { it.x1 in x - 2f..x + 0.01f }

        assertEquals(2, linesNear(slots[0].right).size, "a double barline is two lines")
        // A start repeat replaces the plain barline it sits on: its thick line and thin line, nothing else.
        assertEquals(listOf(0.5f, 0.16f), linesNear(slots[1].right + 1f).map { it.thickness }.sortedDescending())
        assertEquals(
            listOf(0.5f, 0.16f),
            linesNear(slots[2].right).map {
                it.thickness
            }.sortedDescending(),
            "end repeat",
        )
        assertEquals(4, glyphs(page, Glyph.RepeatDot).size, "two dots for the start repeat, two for the end")
        // The last measure ends with a final barline, though the score doesn't say so.
        assertTrue(linesNear(slots[3].right).any { it.thickness == 0.5f })

        val describe = ScoreDescriber(s)::describe
        val barlines = layout.navigationOrder.filterIsInstance<ElementRef.BarlineRef>()
        assertEquals(
            listOf(
                "double barline, end of measure 1",
                "start repeat, measure 3",
                "end repeat, end of measure 3",
                "final barline, end of measure 4",
            ),
            barlines.map(describe),
        )
        // The start repeat is read before the measure's notes, the end barline after them.
        val order = layout.navigationOrder
        val m2First = ElementRef.NoteRef(m3.staves[0].events[0].id, 0)
        assertEquals(order.indexOf(m2First) - 1, order.indexOf(barlines[1]))
    }

    @Test
    fun `a start repeat at the start of a line comes after the clef and key`() {
        val m1 = measure(first = true).copy(startRepeat = true)
        val page = layouter.layout(score(m1)).pages.single()
        val clef = glyphs(page, Glyph.GClef).single()
        val dots = glyphs(page, Glyph.RepeatDot)
        val firstNote = page.items.filterIsInstance<GlyphItem>().first { it.owner is ElementRef.NoteRef }
        assertTrue(dots.all { it.x > clef.bounds.right && it.x < firstNote.x })
    }

    @Test
    fun `dynamics go below the notes, text and tempo above, clear of them`() {
        val low = listOf(note(Step.A, 3), note(Step.F, 3), note(Step.E, 5), note(Step.G, 5))
        val forte = Direction(id(), 0, DirectionContent.Dynamic(DynamicMark.F))
        val dolce = Direction(id(), 960, DirectionContent.Text("dolce"))
        val tempo = Direction(id(), 0, DirectionContent.Tempo("Adagio", Duration(NoteValue.QUARTER, 1), 60))
        val m = measure(low, first = true).copy(directions = listOf(forte, dolce, tempo))
        val page = layouter.layout(score(m)).pages.single()
        val staff = page.systems.single().staves.single()
        val f = glyphs(page, Glyph.DynamicForte).single()
        // Clear of the notes and ledger lines it sits under, not of ones further along.
        val under = page.items.filter { it.box().left < f.bounds.right && f.bounds.left < it.box().right }
        val lowest = under.filter { it.owner is ElementRef.NoteRef || it is LineItem }
            .filter { it.box().bottom > staff.bottom + 1f }
            .maxOf { it.box().bottom }
        assertTrue(f.bounds.top > lowest, "forte below the low notes and their ledger lines")
        val texts = page.items.filterIsInstance<TextItem>()
        val dolceText = texts.single { it.text == "dolce" }
        assertEquals(TextStyle.ITALIC, dolceText.style)
        assertTrue(dolceText.y < staff.top)
        val adagio = texts.single { it.text == "Adagio" }
        assertEquals(TextStyle.BOLD, adagio.style)
        assertEquals(1, glyphs(page, Glyph.MetNoteQuarterUp).size)
        assertEquals(1, glyphs(page, Glyph.MetAugmentationDot).size, "a dotted quarter")
        assertTrue(texts.any { it.text == "= 60" })
        // Text and tempo above the staff don't overlap: the text at beat 2 clears the tempo mark.
        val tempoBox = page.hitTargets.single { it.ref == ElementRef.DirectionRef(tempo.id) }.bounds
        val dolceBox = page.hitTargets.single { it.ref == ElementRef.DirectionRef(dolce.id) }.bounds
        val a = tempoBox.inflate(-Engraving.HIT_SLOP)
        val b = dolceBox.inflate(-Engraving.HIT_SLOP)
        assertTrue(a.right <= b.left || b.right <= a.left || a.bottom <= b.top || b.bottom <= a.top, "$a and $b")
    }

    @Test
    fun `directions are read just before the notes they fall on`() {
        val notes = fourQuarters()
        val forte = Direction(id(), 0, DirectionContent.Dynamic(DynamicMark.F))
        val piano = Direction(id(), 1920, DirectionContent.Dynamic(DynamicMark.P), placement = Placement.ABOVE)
        val between = Direction(id(), 480, DirectionContent.Text("cresc."))
        val m = measure(notes, first = true).copy(directions = listOf(forte, between, piano))
        val s = score(m)
        val layout = layouter.layout(s)
        val describe = ScoreDescriber(s)::describe
        val read = layout.navigationOrder.filter { it is ElementRef.NoteRef || it is ElementRef.DirectionRef }
            .map(describe)
        assertEquals(
            listOf(
                "forte, beat 1, measure 1",
                "C 5, quarter note, beat 1, measure 1",
                "text, cresc., after beat 1, measure 1",
                "D 5, quarter note, beat 2, measure 1",
                "piano, beat 3, measure 1",
                "E 5, quarter note, beat 3, measure 1",
                "F 5, quarter note, beat 4, measure 1",
            ),
            read,
        )
        // Placed between the first two notes, in proportion.
        val page = layout.pages.single()
        val heads = page.items.filterIsInstance<GlyphItem>().filter { it.owner is ElementRef.NoteRef }.map { it.x }
        val cresc = page.items.filterIsInstance<TextItem>().single { it.text == "cresc." }
        assertTrue(cresc.x > heads[0] && cresc.x < heads[1])
        // Placement given in the file wins: this piano is above the staff.
        assertTrue(glyphs(page, Glyph.DynamicPiano).single().y < page.systems.single().top)
    }

    @Test
    fun `the first page has the title, credits and copyright, each read in turn`() {
        val md = ScoreMetadata(
            title = "Nocturne",
            subtitle = "No. 2",
            composer = "A. Composer",
            lyricist = "B. Lyricist",
            copyright = "Words © 2020\nMusic © 2021",
        )
        val measures = (0 until 120).map { measure(first = it == 0) }
        val s = score(*measures.toTypedArray(), metadata = md)
        val layout = layouter.layout(s)
        assertTrue(layout.pages.size > 1, "pages: ${layout.pages.size}")
        val first = layout.pages.first()
        val texts = first.items.filterIsInstance<TextItem>().filter { it.owner is ElementRef.TextRef }
        assertEquals(
            listOf("Nocturne", "No. 2", "B. Lyricist", "A. Composer", "Words © 2020", "Music © 2021"),
            texts.map {
                it.text
            },
        )
        // The copyright sits on the bottom margin, below all the music.
        val opts = LayoutOptions()
        assertEquals(opts.pageHeight - opts.margin, texts.last().y)
        assertTrue(first.systems.last().bottom < texts[4].y - TitleBlock.COPYRIGHT_SIZE, "music clear of the copyright")
        assertTrue(
            layout.pages.drop(1).all { p ->
                p.items.none { it is TextItem && it.owner is ElementRef.TextRef }
            },
            "only page 1",
        )

        val describe = ScoreDescriber(s)::describe
        val read = layout.navigationOrder.filterIsInstance<ElementRef.TextRef>().map(describe)
        assertEquals(
            listOf(
                "Title, Nocturne",
                "Subtitle, No. 2",
                "Lyricist, B. Lyricist",
                "Composer, A. Composer",
                "Copyright, Words © 2020. Music © 2021",
            ),
            read,
        )
        // The title block comes first in reading order, the copyright after the first page's music.
        assertEquals(ElementRef.TextRef(TextKind.TITLE), layout.navigationOrder.first())
        val lastOnFirstPage = first.hitTargets.last().ref
        assertEquals(ElementRef.TextRef(TextKind.COPYRIGHT), lastOnFirstPage)
    }

    @Test
    fun `beats are counted in the time signature's unit`() {
        assertEquals("beat 1", Descriptions.beat(0, TimeSignature(4, 4)))
        assertEquals("beat 3", Descriptions.beat(1920, TimeSignature(4, 4)))
        assertEquals("after beat 2", Descriptions.beat(1440, TimeSignature(4, 4)))
        assertEquals("beat 4", Descriptions.beat(1440, TimeSignature(6, 8)), "eighth-note beats in 6/8")
        assertEquals("beat 2", Descriptions.beat(1920, TimeSignature(2, 2)))
        assertEquals(
            listOf(
                "pianississimo", "pianissimo", "piano", "mezzo-piano", "mezzo-forte", "forte", "fortissimo",
                "fortississimo", "sforzando", "sforzato", "rinforzando", "fortepiano",
            ),
            DynamicMark.entries.map(Descriptions::dynamic),
        )
        assertEquals(
            "tempo, quarter note equals 120",
            Descriptions.direction(DirectionContent.Tempo(beat = Duration.QUARTER, perMinute = 120)),
        )
        assertEquals("tempo, Allegro", Descriptions.direction(DirectionContent.Tempo("Allegro")))
    }
}
