package org.soscore.layout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.soscore.layout.LayoutItem.GlyphItem
import org.soscore.layout.LayoutItem.LineItem
import org.soscore.layout.smufl.Bravura
import org.soscore.layout.smufl.Glyph
import org.soscore.model.Clef
import org.soscore.model.Duration
import org.soscore.model.ElementId
import org.soscore.model.Event
import org.soscore.model.KeyMode
import org.soscore.model.KeySignature
import org.soscore.model.Measure
import org.soscore.model.Note
import org.soscore.model.NoteEvent
import org.soscore.model.NoteValue
import org.soscore.model.Part
import org.soscore.model.Pitch
import org.soscore.model.RestEvent
import org.soscore.model.Score
import org.soscore.model.ScoreMetadata
import org.soscore.model.StaffMeasure
import org.soscore.model.Step
import org.soscore.model.TimeSignature

private var nextId = 0
private fun id() = ElementId("e${nextId++}")
private fun note(step: Step, octave: Int, alter: Int = 0, d: Duration = Duration.QUARTER) =
    NoteEvent(id(), listOf(Note(Pitch(step, octave, alter))), d)
private fun chord(vararg pitches: Pitch, d: Duration = Duration.QUARTER) = NoteEvent(id(), pitches.map { Note(it) }, d)
private fun rest(d: Duration = Duration.QUARTER) = RestEvent(id(), d)
private fun measure(vararg events: Event, clef: Clef? = null, key: KeySignature? = null, time: TimeSignature? = null) =
    Measure.singleStaff(id(), events.toList(), clef, key, time)
private fun score(vararg measures: Measure, title: String = "") =
    Score(ScoreMetadata(title = title), listOf(Part(id(), "Piano", measures.toList())))

class NotationRulesTest {
    @Test
    fun `stem direction follows the middle line`() {
        assertTrue(NotationRules.stemUp(listOf(2)))
        assertTrue(!NotationRules.stemUp(listOf(4)))
        assertTrue(!NotationRules.stemUp(listOf(0, 9)))
        assertTrue(NotationRules.stemUp(listOf(-3, 6)))
    }

    @Test
    fun `key signature positions`() {
        assertEquals(listOf(8, 5), NotationRules.keySignatureSteps(Clef.TREBLE, KeySignature(2)))
        assertEquals(listOf(2, 5, 1), NotationRules.keySignatureSteps(Clef.BASS, KeySignature(-3)))
    }

    @Test
    fun `key changes cancel the accidentals the new key drops`() {
        fun cancel(old: Int, new: Int) =
            NotationRules.keyCancellationSteps(Clef.TREBLE, KeySignature(old), KeySignature(new))
        assertEquals(listOf(8, 5), cancel(2, 0), "to C major cancels everything")
        assertEquals(listOf(5, 9), cancel(3, 1), "fewer sharps cancels the extra ones")
        assertEquals(listOf(8, 5), cancel(2, -3), "sharps to flats cancels all the sharps")
        assertEquals(listOf(4), cancel(-1, 2), "flats to sharps cancels all the flats")
        assertEquals(emptyList(), cancel(-1, -3), "more flats keeps the existing one")
        assertEquals(emptyList(), cancel(0, 2), "nothing to cancel from C major")
    }

    @Test
    fun `longer notes get more space`() {
        val values = listOf(Duration.SIXTEENTH, Duration.EIGHTH, Duration.QUARTER, Duration.HALF, Duration.WHOLE)
        val widths = values.map { NotationRules.spacingFor(it.ticks) }
        assertEquals(widths.sorted(), widths)
    }
}

class ScoreLayouterTest {
    private val layouter = ScoreLayouter()

    private fun glyphs(page: PageLayout, g: Glyph) = page.items.filterIsInstance<GlyphItem>().filter { it.glyph == g }

    /** Piano (a grand staff) and flute, with [measures] measures, each made by [rh], [lh] and [fl]. */
    private fun ensemble(
        measures: Int = 1,
        rh: () -> List<Event> = { listOf(note(Step.E, 5), note(Step.F, 5), note(Step.G, 5), note(Step.A, 5)) },
        lh: () -> List<Event> = { listOf(note(Step.C, 3, d = Duration.HALF), note(Step.G, 2, d = Duration.HALF)) },
        fl: () -> List<Event> = { listOf(rest(Duration.WHOLE)) },
    ): Score {
        val piano = (0 until measures).map { i ->
            Measure(
                id(),
                listOf(
                    StaffMeasure(
                        rh(),
                        Clef.TREBLE.takeIf {
                            i == 0
                        },
                    ),
                    StaffMeasure(lh(), Clef.BASS.takeIf { i == 0 }),
                ),
                key = KeySignature.C_MAJOR.takeIf { i == 0 },
                time = TimeSignature(4, 4).takeIf { i == 0 },
            )
        }
        val flute = (0 until measures).map { i ->
            Measure.singleStaff(id(), fl(), Clef.TREBLE.takeIf { i == 0 }, KeySignature.C_MAJOR.takeIf { i == 0 })
                .copy(time = TimeSignature(4, 4).takeIf { i == 0 })
        }
        return Score(
            ScoreMetadata(),
            listOf(Part(id(), "Piano", piano, abbreviation = "Pno.", staves = 2), Part(id(), "Flute", flute)),
        )
    }

    @Test
    fun `every staff of every part is drawn, top to bottom`() {
        val page = layouter.layout(ensemble()).pages.single()
        val staves = page.systems.single().staves
        assertEquals(listOf(0 to 0, 0 to 1, 1 to 0), staves.map { it.part to it.staff })
        assertTrue(staves.zipWithNext().all { (a, b) -> b.top > a.bottom }, "each staff below the one before")
        assertEquals(2, glyphs(page, Glyph.GClef).size, "piano upper staff and flute")
        assertEquals(1, glyphs(page, Glyph.FClef).size, "piano lower staff")
        // The gap between parts is wider than the gap within the grand staff.
        assertTrue(staves[2].top - staves[1].bottom > staves[1].top - staves[0].bottom)
    }

    @Test
    fun `notes that sound together line up across staves`() {
        val s = ensemble()
        val page = layouter.layout(s).pages.single()
        val heads = page.items.filterIsInstance<GlyphItem>().filter { it.owner is ElementRef.NoteRef }
        fun x(event: Event) = heads.single { (it.owner as ElementRef.NoteRef).eventId == event.id }.x
        val rh = s.parts[0].measures[0].staves[0].events
        val lh = s.parts[0].measures[0].staves[1].events
        assertEquals(x(rh[0]), x(lh[0]), "beat 1")
        assertEquals(x(rh[2]), x(lh[1]), "beat 3")
        assertTrue(x(rh[1]) in x(lh[0])..x(lh[1]), "beat 2 falls between the left hand's notes")
        // The flute's measure rest is centred in the measure, not placed on beat 1.
        val restX = glyphs(page, Glyph.RestWhole).single().x
        assertTrue(restX > x(rh[1]) && restX < x(rh[2]), "the rest is near the middle, at $restX")
    }

    @Test
    fun `barlines join a grand staff, braces and names mark the parts`() {
        val layout = layouter.layout(ensemble(measures = 30))
        val first = layout.pages.first()
        val system = first.systems.first()
        val (upper, lower, flute) = system.staves
        val barlines = first.items.filterIsInstance<LineItem>().filter { it.x1 == it.x2 && it.y2 - it.y1 > 3f }
        assertTrue(
            barlines.any {
                it.y1 < upper.top && it.y2 > lower.bottom && it.y2 < flute.top
            },
            "through the grand staff",
        )
        assertTrue(barlines.any { it.y1 < flute.top && it.y1 > lower.bottom }, "the flute's own barlines")
        assertTrue(barlines.any { it.y1 < upper.top && it.y2 > flute.bottom }, "one through every staff at the start")
        val brace = glyphs(first, Glyph.Brace).first()
        assertTrue(
            brace.bounds.top <= upper.top + 0.1f && brace.bounds.bottom >= lower.bottom - 0.1f,
            "spans the grand staff",
        )
        assertTrue(brace.bounds.right < system.left)
        // Full names on the first line, abbreviations after; a part without one goes unnamed.
        val names = layout.pages.flatMap { p -> p.items.filterIsInstance<LayoutItem.TextItem>() }.map { it.text }
        assertEquals(1, names.count { it == "Piano" })
        assertEquals(1, names.count { it == "Flute" })
        assertEquals(layout.pages.sumOf { it.systems.size } - 1, names.count { it == "Pno." })
    }

    @Test
    fun `a single staff has no barline at the start of its lines`() {
        val page = layouter.layout(score(measure(note(Step.C, 5), clef = Clef.TREBLE))).pages.single()
        val left = page.systems.single().left
        assertTrue(page.items.filterIsInstance<LineItem>().none { it.x1 == it.x2 && it.x1 < left + 0.5f })
    }

    @Test
    fun `draws clef, time signature, notes and a final barline`() {
        val s = score(
            measure(
                note(Step.C, 5),
                note(Step.D, 5),
                note(Step.E, 5),
                note(Step.F, 5),
                clef = Clef.TREBLE,
                key = KeySignature.C_MAJOR,
                time = TimeSignature(4, 4),
            ),
        )
        val page = layouter.layout(s).pages.single()
        assertEquals(1, glyphs(page, Glyph.GClef).size)
        assertEquals(2, glyphs(page, Glyph.TimeSig4).size)
        assertEquals(4, glyphs(page, Glyph.NoteheadBlack).size)
        // Thick line of the final barline.
        assertTrue(page.items.filterIsInstance<LineItem>().any { it.thickness == 0.5f })
    }

    @Test
    fun `a mid-line change to C major draws naturals and can be selected`() {
        val change = measure(note(Step.F, 5), key = KeySignature.C_MAJOR)
        val s = score(measure(note(Step.D, 5), clef = Clef.TREBLE, key = KeySignature(2)), change)
        val layout = layouter.layout(s)
        val page = layout.pages.single()
        val keyRef = ElementRef.AttributeRef(change.id, AttributeKind.KEY)

        val naturals = glyphs(page, Glyph.AccidentalNatural)
        assertEquals(2, naturals.size)
        assertTrue(naturals.all { it.owner == keyRef })
        // Space is reserved: the naturals come before the measure's first note.
        val firstNote = ElementRef.NoteRef(change.staves[0].events[0].id, 0)
        val head = glyphs(page, Glyph.NoteheadBlack).single { it.owner == firstNote }
        assertTrue(naturals.maxOf { it.x + Bravura.metrics(Glyph.AccidentalNatural).advance } < head.x)
        // Screen readers and the keyboard can reach the key change.
        assertNotNull(page.hitTargets.singleOrNull { it.ref == keyRef })
        assertTrue(keyRef in layout.navigationOrder)
    }

    @Test
    fun `a change of mode alone draws no new key signature`() {
        val bMinor = measure(note(Step.F, 5), key = KeySignature(2, KeyMode.MINOR))
        val s = score(measure(note(Step.D, 5), clef = Clef.TREBLE, key = KeySignature(2)), bMinor)
        val page = layouter.layout(s).pages.single()
        assertEquals(2, glyphs(page, Glyph.AccidentalSharp).size, "only the opening key's two sharps")
        assertNull(page.hitTargets.singleOrNull { it.ref == ElementRef.AttributeRef(bMinor.id, AttributeKind.KEY) })
    }

    @Test
    fun `a change to C major at the start of a line draws naturals`() {
        val rests = (1..40).map { measure(rest(Duration.WHOLE)) }
        val first = rests[0].withClef(Clef.TREBLE).copy(key = KeySignature(-3))
        val plain = score(first, *rests.drop(1).toTypedArray())
        // The first measure of the second line.
        val lineStart = layouter.layout(plain).pages.first().systems[1].measures.first().measureId
        val measures = listOf(first) +
            rests.drop(1).map { if (it.id == lineStart) it.copy(key = KeySignature.C_MAJOR) else it }
        val layout = layouter.layout(score(*measures.toTypedArray()))
        val keyRef = ElementRef.AttributeRef(lineStart, AttributeKind.KEY)

        val naturals = layout.pages.flatMap { glyphs(it, Glyph.AccidentalNatural) }
        // Three at the start of the line, and three warning of them at the end of the line before.
        assertEquals(6, naturals.size)
        assertTrue(naturals.all { it.owner == keyRef })
        assertTrue(keyRef in layout.navigationOrder)
        // Later lines in C major draw no reminder naturals.
        assertEquals(3, layout.pages.sumOf { glyphs(it, Glyph.AccidentalFlat).size })
    }

    @Test
    fun `a key and time change at the start of a line is warned of at the end of the line before`() {
        val rests = (1..40).map { measure(rest(Duration.WHOLE)) }
        val first = rests[0].withClef(Clef.TREBLE).copy(key = KeySignature.C_MAJOR, time = TimeSignature.FOUR_FOUR)
        // Room for the warning can move the line break, so the change goes where the second line starts until it
        // stays there.
        var lineStart = layouter.layout(score(first, *rests.drop(1).toTypedArray()))
            .pages.first().systems[1].measures.first().measureId
        var page: PageLayout
        do {
            val at = lineStart
            val measures = listOf(first) + rests.drop(1).map {
                if (it.id == at) it.copy(key = KeySignature(2), time = TimeSignature(3, 4)) else it
            }
            page = layouter.layout(score(*measures.toTypedArray())).pages.first()
            lineStart = page.systems[1].measures.first().measureId
        } while (lineStart != at)
        val line = page.systems[0]
        // The first line warns of the change, after its last barline.
        val sharps = glyphs(page, Glyph.AccidentalSharp)
        val warned = sharps.filter { it.x > line.measures.last().right }
        assertEquals(2, warned.size)
        val three = NotationRules.timeSigDigit(3)
        assertTrue(glyphs(page, three).any { it.x > line.measures.last().right })
        // Drawn only: the change is tapped and heard where it is, at the start of the second line.
        val keyRef = ElementRef.AttributeRef(lineStart, AttributeKind.KEY)
        val keyHits = page.hitTargets.filter { it.ref == keyRef }
        // (The reminders starting later lines refer back to it too.)
        assertTrue(keyHits.isNotEmpty())
        assertTrue(keyHits.all { it.bounds.top > line.bottom }, "none on the first line, where the warning is")
    }

    @Test
    fun `notes are placed left to right`() {
        val events = listOf(note(Step.C, 5), note(Step.D, 5), note(Step.E, 5), note(Step.F, 5))
        val page = layouter.layout(score(measure(*events.toTypedArray(), clef = Clef.TREBLE))).pages.single()
        val xs = glyphs(page, Glyph.NoteheadBlack).map { it.x }
        assertEquals(xs.sorted(), xs)
    }

    @Test
    fun `accidentals are drawn only where needed`() {
        val s = score(
            measure(
                note(Step.F, 4, 1),
                note(Step.F, 4, 1),
                note(Step.F, 4),
                note(Step.C, 5, 1),
                clef = Clef.TREBLE,
                key = KeySignature(2),
            ),
        )
        val page = layouter.layout(s).pages.single()
        // Two sharps in the key signature only; the F natural needs a natural sign.
        assertEquals(2, glyphs(page, Glyph.AccidentalSharp).size)
        assertEquals(1, glyphs(page, Glyph.AccidentalNatural).size)
    }

    @Test
    fun `ledger lines are added outside the staff`() {
        val s = score(measure(note(Step.A, 3), note(Step.C, 6), rest(Duration.HALF), clef = Clef.TREBLE))
        val page = layouter.layout(s).pages.single()
        val staffAndBars = page.items.filterIsInstance<LineItem>().filter { it.thickness == 0.16f && it.y1 == it.y2 }
        // A3 needs ledger lines at C4 and A3; C6 needs A5 and C6.
        assertEquals(4, staffAndBars.size)
    }

    @Test
    fun `a chord with a second puts one head on the other side of the stem`() {
        val s =
            score(measure(chord(Pitch(Step.G, 4), Pitch(Step.A, 4)), rest(Duration.HALF), rest(), clef = Clef.TREBLE))
        val heads = glyphs(layouter.layout(s).pages.single(), Glyph.NoteheadBlack)
        assertEquals(2, heads.size)
        assertTrue(heads[0].x != heads[1].x)
    }

    @Test
    fun `eighth notes on their own get flags`() {
        val e = Duration.EIGHTH
        // Each eighth is alone in its beat, beside a rest, so there's nothing to beam it to.
        val s = score(measure(note(Step.G, 4, d = e), rest(e), note(Step.D, 5, d = e), rest(e), clef = Clef.TREBLE))
        val page = layouter.layout(s).pages.single()
        assertEquals(1, glyphs(page, Glyph.Flag8thUp).size)
        assertEquals(1, glyphs(page, Glyph.Flag8thDown).size)
    }

    @Test
    fun `long scores break into systems and pages`() {
        val measures = (1..80).map { measure(note(Step.C, 5), note(Step.D, 5), note(Step.E, 5), note(Step.F, 5)) }
        val first = measures[0].withClef(Clef.TREBLE).copy(key = KeySignature(-2), time = TimeSignature(4, 4))
        val layout = layouter.layout(score(first, *measures.drop(1).toTypedArray(), title = "Etude"))
        assertTrue(layout.pages.size > 1)
        val systems = layout.pages.flatMap { it.systems }
        assertEquals(80, systems.sumOf { it.measures.size })
        // Every system starts with a clef.
        assertEquals(systems.size, layout.pages.sumOf { glyphs(it, Glyph.GClef).size })
        // Justified systems all end at the right margin.
        val opts = LayoutOptions()
        for (sys in systems.dropLast(1)) assertEquals(opts.pageWidth - opts.margin, sys.right, 0.01f)
    }

    @Test
    fun `a clef change partway through a line is smaller and comes before the barline`() {
        val alto = measure(note(Step.C, 4), rest(Duration.HALF), rest(), clef = Clef.ALTO)
        val s = score(measure(rest(Duration.WHOLE), clef = Clef.TREBLE, time = TimeSignature(4, 4)), alto)
        val layout = layouter.layout(s)
        val page = layout.pages.single()
        val clefRef = ElementRef.AttributeRef(alto.id, AttributeKind.CLEF)

        assertEquals(1, glyphs(page, Glyph.GClef).size, "only the opening clef is full size")
        assertTrue(glyphs(page, Glyph.CClef).isEmpty())
        val change = glyphs(page, Glyph.CClefChange).single()
        assertEquals(clefRef, change.owner)
        val barline = page.systems.single().measures[0].right
        assertTrue(change.x + Bravura.metrics(Glyph.CClefChange).advance < barline, "drawn before the barline")
        // It sits on the middle line, like a full-size alto clef.
        assertEquals(Staff.y(page.systems.single().top, Staff.MIDDLE_LINE), change.y)
        // Reading order: the first measure's rest, the clef change, then the alto measure's notes.
        val order = layout.navigationOrder
        assertEquals(
            order.indexOf(clefRef) + 1,
            order.indexOf(ElementRef.NoteRef(alto.staves[0].events[0].id, 0)),
        )
    }

    @Test
    fun `a clef change at the start of a line is warned of at the end of the line before`() {
        // Every measure changes clef, so every line ends with a warning clef and starts with a full-size one.
        val measures = (0 until 40).map { i ->
            measure(rest(Duration.WHOLE), clef = if (i % 2 == 0) Clef.TREBLE else Clef.BASS)
        }
        val first = measures[0].copy(time = TimeSignature(4, 4))
        val layout = layouter.layout(score(first, *measures.drop(1).toTypedArray()))
        val smallClefs = setOf(Glyph.GClefChange, Glyph.FClefChange)
        val fullClefs = setOf(Glyph.GClef, Glyph.FClef)

        // Each line with the clefs drawn on its staff: the full-size one at its start, the smaller ones in it.
        class Line(val system: SystemLayout, val full: List<GlyphItem>, val small: List<GlyphItem>)
        val lines = layout.pages.flatMap { page ->
            val glyphItems = page.items.filterIsInstance<GlyphItem>()
            page.systems.map { sys ->
                val onStaff = glyphItems.filter { it.y in sys.top..sys.bottom }
                Line(sys, onStaff.filter { it.glyph in fullClefs }, onStaff.filter { it.glyph in smallClefs })
            }
        }
        assertTrue(lines.size > 1)
        assertEquals(measures.size - 1, lines.sumOf { it.small.size }, "a smaller clef at every barline but the last")
        for ((line, next) in lines.zipWithNext()) {
            val ref = ElementRef.AttributeRef(next.system.measures.first().measureId, AttributeKind.CLEF)
            assertEquals(ref, line.small.maxBy { it.x }.owner, "the line ends warning of the next line's clef")
            assertEquals(ref, next.full.single().owner, "and the next line starts with it full size")
        }
        // Each clef is visited once, where it is first drawn.
        val clefs = layout.navigationOrder.filter { it is ElementRef.AttributeRef && it.kind == AttributeKind.CLEF }
        assertEquals(measures.size, clefs.size)
        // The warning clefs are counted in the line widths, so justified lines still end at the right margin.
        val opts = LayoutOptions()
        for (line in lines.dropLast(1)) assertEquals(opts.pageWidth - opts.margin, line.system.right, 0.01f)
    }

    @Test
    fun `lines of sixteenths and whole rests still end at the right margin`() {
        // A sixteenth's flag and head need more room than its spring, which used to swallow the stretch.
        val sixteenths = { measure(*Array(16) { note(Step.G, 4, d = Duration.SIXTEENTH) }) }
        val measures = (1..12).flatMap { listOf(sixteenths(), sixteenths(), measure(rest(Duration.WHOLE))) }
        val first = measures[0].withClef(Clef.TREBLE).copy(time = TimeSignature(4, 4))
        val systems = layouter.layout(score(first, *measures.drop(1).toTypedArray())).pages.flatMap { it.systems }
        assertTrue(systems.size > 1)
        val opts = LayoutOptions()
        for (sys in systems.dropLast(1)) assertEquals(opts.pageWidth - opts.margin, sys.right, 0.01f)
    }

    @Test
    fun `lines with start repeats, on the barline or after a key change, still end at the right margin`() {
        val quarters = { List(4) { note(Step.G, 4) }.toTypedArray() }
        val measures = (0 until 40).map { i ->
            val m = measure(*quarters(), key = if (i % 8 == 4) KeySignature(i % 5 - 2) else null)
            if (i % 2 == 1 || i % 8 == 4) m.copy(startRepeat = true) else m
        }
        val first = measures[0].withClef(Clef.TREBLE).copy(time = TimeSignature(4, 4))
        val systems = layouter.layout(score(first, *measures.drop(1).toTypedArray())).pages.flatMap { it.systems }
        assertTrue(systems.size > 1)
        val opts = LayoutOptions()
        for (sys in systems.dropLast(1)) assertEquals(opts.pageWidth - opts.margin, sys.right, 0.01f)
    }

    @Test
    fun `tapping a notehead hits that note`() {
        val target = note(Step.B, 4)
        val s = score(measure(note(Step.G, 4), target, rest(Duration.HALF), clef = Clef.TREBLE))
        val page = layouter.layout(s).pages.single()
        val head = glyphs(page, Glyph.NoteheadBlack).single { it.owner == ElementRef.NoteRef(target.id, 0) }
        val hit = assertNotNull(page.hitTest(head.x + 0.5f, head.y))
        assertEquals(ElementRef.NoteRef(target.id, 0), hit.ref)
        assertNull(page.hitTest(1f, 1f))
    }

    @Test
    fun `small symbols get a tap area of the minimum size, centred on them`() {
        val bounds = Rect(10f, 10f, 11f, 11.5f)
        val page = PageLayout(50f, 50f, emptyList(), listOf(HitTarget(ElementRef.EventRef(id()), bounds)), emptyList())
        // The renderer passes 48dp in staff spaces; at 24 px per staff space on a 3x screen that is 144 / 24 = 6.
        val size = 6f
        val (cx, cy) = 10.5f to 10.75f
        val inside = size / 2 - 0.01f
        val outside = size / 2 + 0.01f
        for ((dx, dy) in listOf(-inside to 0f, inside to 0f, 0f to -inside, 0f to inside, inside to inside)) {
            assertNotNull(page.hitTest(cx + dx, cy + dy, minTargetSize = size), "($dx, $dy) is in the tap area")
        }
        for ((dx, dy) in listOf(-outside to 0f, outside to 0f, 0f to -outside, 0f to outside)) {
            assertNull(page.hitTest(cx + dx, cy + dy, minTargetSize = size), "($dx, $dy) is outside the tap area")
        }
        // Large symbols keep their own bounds.
        assertEquals(Rect(0f, 0f, 10f, 10f), Rect(0f, 0f, 10f, 10f).atLeast(size))
    }

    @Test
    fun `where tap areas overlap, the nearest symbol wins`() {
        val left = HitTarget(ElementRef.EventRef(id()), Rect(10f, 10f, 11f, 11f))
        val right = HitTarget(ElementRef.EventRef(id()), Rect(12f, 10f, 13f, 11f))
        val page = PageLayout(50f, 50f, emptyList(), listOf(left, right), emptyList())
        assertEquals(left, page.hitTest(11.4f, 10.5f, minTargetSize = 6f))
        assertEquals(right, page.hitTest(11.6f, 10.5f, minTargetSize = 6f))
        assertEquals(right, page.hitTest(15f, 10.5f, minTargetSize = 6f))
    }

    @Test
    fun `staff step mapping round-trips`() {
        val s = score(measure(note(Step.C, 5), clef = Clef.TREBLE))
        val system = layouter.layout(s).pages.single().systems.single().staves.single()
        for (step in -4..12) assertEquals(step, system.staffStepAt(system.yOf(step)))
    }

    @Test
    fun `whole rest fills a measure`() {
        val s = score(measure(rest(Duration.WHOLE), clef = Clef.BASS, time = TimeSignature(4, 4)))
        val page = layouter.layout(s).pages.single()
        assertEquals(1, glyphs(page, Glyph.RestWhole).size)
        assertEquals(1, glyphs(page, Glyph.FClef).size)
    }

    @Test
    fun `full measure rest detection ignores whole notes`() {
        val wholeNote = NoteEvent(id(), listOf(Note(Pitch(Step.C, 5))), Duration(NoteValue.WHOLE))
        val page = layouter.layout(score(measure(wholeNote, clef = Clef.TREBLE))).pages.single()
        assertEquals(1, glyphs(page, Glyph.NoteheadWhole).size)
    }

    @Test
    fun `a full-measure rest lasts the measure, whatever the time`() {
        fun plan(time: TimeSignature, pickup: Boolean, vararg other: Event): MeasurePlan {
            val m = Measure(
                id(),
                listOf(
                    StaffMeasure(listOf(RestEvent(id(), Duration.WHOLE, fullMeasure = true)), clef = Clef.TREBLE),
                    StaffMeasure(other.toList(), clef = Clef.BASS),
                ),
                time = time,
                pickup = pickup,
            )
            val ctx = resolveContexts(listOf(m)).single()
            return MeasurePlanner.plan(listOf(StaffInput(m, 0, ctx), StaffInput(m, 1, ctx)))
        }
        val quarter = Duration.QUARTER.ticks
        // In 3/4, three quarters on the other staff: no fourth beat after the last of them.
        val threeFour = plan(TimeSignature(3, 4), pickup = false, rest(), rest(), rest())
        assertEquals(3 * quarter, threeFour.end)
        assertEquals(NotationRules.spacingFor(quarter), threeFour.columns.last().spring)
        // In 6/4, the measure runs past a whole note's length.
        assertEquals(6 * quarter, plan(TimeSignature(6, 4), pickup = false, rest(Duration.HALF)).end)
        // In a pickup, the measure is as long as what's written on the other staff.
        assertEquals(quarter, plan(TimeSignature(3, 4), pickup = true, rest()).end)
    }
}
