package org.soscore.layout

import org.soscore.layout.LayoutItem.TextItem
import org.soscore.layout.smufl.Bravura
import org.soscore.layout.smufl.Glyph
import org.soscore.model.Barline
import org.soscore.model.DirectionContent
import org.soscore.model.ElementId
import org.soscore.model.Part

/** A line of music to draw: its measures, and whether it is the score's first or last line. */
internal class SystemPlan(val measureIndices: IntRange, val firstLine: Boolean, val lastLine: Boolean)

/**
 * A line of music once drawn, with the top line of its first staff at 0: what to draw, what can be tapped (in
 * reading order), where things are, and its outline, to keep the lines above and below clear of it.
 */
internal class DrawnSystem(
    val items: List<LayoutItem>,
    val hits: List<HitTarget>,
    val layout: SystemLayout,
    val skyline: Skyline,
) {
    /** From the top line of the first staff to the bottom line of the last. */
    val stavesHeight: Float get() = layout.bottom - layout.top

    /** This line's symbols, as part of a page: the same object for as long as this line is used. */
    val part: PagePart by lazy { PagePart(items, hits) }

    /** This line moved down by [dy]. Its outline stays where it was drawn. */
    fun movedDown(dy: Float): DrawnSystem = DrawnSystem(
        items.map { it.movedDown(dy) },
        hits.map { it.movedDown(dy) },
        layout.copy(staves = layout.staves.map { it.copy(top = it.top + dy) }),
        skyline,
    )
}

/**
 * Draws one line of music: every staff, top to bottom, aligned measure by measure.
 *
 * Staves are drawn one after another, each starting with its label (an [ElementRef.StaffRef] over the part name),
 * so the tap targets, and the reading order taken from them, go staff by staff. Each staff sits its usual gap
 * below the one above, or further where their notes or marks would otherwise meet. Barlines run through the
 * staves of each part, braces join the staves of a grand staff, and a line with several staves starts with a
 * barline through them all.
 */
internal class SystemDrawer(private val plan: LayoutPlan, private val options: LayoutOptions) {
    private val spacing = LineSpacing(plan)

    /** Draws [sys] with the top line of its first staff at 0. */
    fun draw(sys: SystemPlan): DrawnSystem {
        val indent = plan.indent(sys.firstLine)
        val left = options.margin + indent
        val first = sys.measureIndices.first
        val start = AttributeColumns.atStart(left, plan.contexts(first))
        // Room after the last barline to warn of the next line's key and time changes.
        val last = sys.measureIndices.last
        val warning = plan.warningWidth(last)
        val available = options.pageWidth - options.margin - start.end - warning
        val measures = spacing.measures(sys, start.end, available)
        val right = measures.last().right
        val ahead = AttributeColumns.changes(right + Engraving.ATTRIBUTE_GAP, plan.contexts(last + 1))

        // Each staff is drawn with its top line at 0, then moved down into place.
        val drawn = plan.staves.mapIndexed { s, _ ->
            val d = StaffDrawer(0f, plan.staves[s].staffInPart)
            val pending = mutableListOf<PendingDirection>()
            label(d, s, sys, Rect(left - maxOf(indent, MIN_LABEL_WIDTH), 0f, left, Staff.HEIGHT))
            plan.ctx(s, first)?.let { d.attributes(start, it, atStart = true) }
            measures.forEachIndexed { k, g -> staffMeasure(d, s, g, measures.getOrNull(k + 1), pending) }
            d.lines(plan, s, sys.measureIndices, measures.first().contentLeft, right)
            // Lyrics under the notes, ties and slurs; dynamics, hairpins and pedals under them.
            val lyricHits = d.lyrics(plan, s, measures, options.pageWidth)
            // Chord symbols above the notes; tempo and text marks above them.
            val chordHits = d.chordSymbols(plan, s, measures, options.pageWidth)
            val hairpins = plan.hairpins(s, sys.measureIndices)
            val hairpinHits = d.lineDirections(plan, s, pending, hairpins, measures, options.pageWidth)
            // Pedals under everything else of the staff.
            val pedalHits = d.pedals(plan, s, plan.pedals(s, sys.measureIndices), measures, options.pageWidth)
            if (hairpinHits.isNotEmpty() || pedalHits.isNotEmpty()) inReadingOrder(d, s, hairpinHits + pedalHits)
            placeLyrics(d.hits, lyricHits)
            placeChords(d.hits, chordHits, plan, s)
            if (s == 0) d.endings(plan, measures, options.pageWidth)
            if (warning > 0f) plan.ctx(s, last + 1)?.let { d.changesAhead(ahead, it) }
            d.staffLines(left, right + warning)
            d
        }
        // Each staff goes its usual gap below the one above, or further if anything above would meet it.
        val outline = Skyline(options.pageWidth)
        val tops = mutableListOf<Float>()
        drawn.forEachIndexed { s, d ->
            val own = Skyline(options.pageWidth).apply { addAll(d.items) }
            val usual = tops.lastOrNull()?.let { it + Staff.HEIGHT + plan.gapAbove(s) } ?: 0f
            val top = maxOf(usual, outline.distanceTo(own, CLEARANCE) ?: usual)
            outline.add(own, top)
            tops += top
        }
        val items = mutableListOf<LayoutItem>()
        val hits = mutableListOf<HitTarget>()
        drawn.forEachIndexed { s, d ->
            d.items.mapTo(items) { it.movedDown(tops[s]) }
            d.hits.mapTo(hits) { labelToNextStaff(it, s, tops).movedDown(tops[s]) }
        }
        val lines = StaffDrawer(0f)
        connect(lines, tops, left, measures, sys.firstLine)
        items += lines.items
        outline.addAll(lines.items)

        val slots = plan.staves.mapIndexed { s, info -> StaffSlot(info.partIndex, info.staffInPart, tops[s]) }
        val measureSlots = measures.mapNotNull { g ->
            plan.parts.firstOrNull()?.measures?.getOrNull(g.index)?.let {
                MeasureSlot(it.id, g.left, g.right, g.positions)
            }
        }
        return DrawnSystem(items, hits, SystemLayout(slots, left, right, measureSlots), outline)
    }

    /**
     * A part's name is drawn between its staves, so the label of each of its staves but the last reaches down to
     * the next one: the name, as shown, is inside a label, which reads it in full ("Piano, upper staff").
     */
    private fun labelToNextStaff(hit: HitTarget, s: Int, tops: List<Float>): HitTarget {
        val samePart = plan.staves.getOrNull(s + 1)?.partIndex == plan.staves[s].partIndex
        if (hit.ref !is ElementRef.StaffRef || !samePart) return hit
        return hit.copy(bounds = hit.bounds.copy(bottom = tops[s + 1] - tops[s]))
    }

    /** The label starting staff [s]'s run on this line: a tap target over its part name, read as a heading. */
    private fun label(d: StaffDrawer, s: Int, sys: SystemPlan, bounds: Rect) {
        val part = plan.staves[s].part
        val first = part.measures.getOrNull(sys.measureIndices.first) ?: return
        val last = part.measures.getOrNull(minOf(sys.measureIndices.last, part.measures.lastIndex)) ?: return
        d.hits += HitTarget(ElementRef.StaffRef(part.id, d.staff, first.id, last.id), bounds)
    }

    /**
     * Staff [s]'s part of one measure, in reading order: key and time changes, a start repeat, the events, a clef
     * change, and the end barline if it isn't a plain one. Its directions, but for hairpins, go in [pending], each to
     * be drawn once the line is ([lineDirections]) and read just before the notes it falls on.
     */
    private fun staffMeasure(
        d: StaffDrawer,
        s: Int,
        g: MeasureGeometry,
        next: MeasureGeometry?,
        pending: MutableList<PendingDirection>,
    ) {
        val ctx = plan.ctx(s, g.index) ?: return
        val measure = plan.measure(s, g.index) ?: return
        val staffInPart = plan.staves[s].staffInPart
        g.changes?.let { d.attributes(it, ctx, atStart = false) }
        if (measure.startRepeat && g.startRepeatX != null) {
            val ref = ElementRef.BarlineRef(measure.id, start = true, staffInPart)
            d.hits += HitTarget(ref, staffBox(d, g.startRepeatX, g.startRepeatX + Barlines.startRepeatWidth))
        }
        // An ending starting here is read next, before the notes; it's put in place once it's drawn ([endings]).
        if (s == 0 && plan.endingBrackets.any { it.first == g.index }) {
            val ref = ElementRef.EndingRef(plan.parts.first().measures[g.index].id)
            d.hits += HitTarget(ref, staffBox(d, g.left, g.right))
        }
        val columnHits = events(d, s, g)
        // Each direction's tap target goes just before the events at or after its beat.
        // Chord symbols are drawn with the line's ([chordSymbols]), all at one level.
        measure.directions.filter {
            it.staff == staffInPart && it.content !is DirectionContent.Lasting &&
                it.content !is DirectionContent.ChordSymbol
        }
            .forEach { pending += PendingDirection(it, g.xAt(it.offset), columnHits[g.columnAtOrAfter(it.offset)]) }
        plan.ctx(s, g.index + 1)?.takeIf { it.clefChanged }?.let { d.clefChange(g.contentRight, it) }
        shownEndBarline(plan.staves[s].part, g, next)?.takeIf { it != Barline.REGULAR }?.let { type ->
            val ref = ElementRef.BarlineRef(measure.id, start = false, staffInPart)
            d.hits += HitTarget(ref, staffBox(d, g.right - Barlines.endWidth(type), g.right))
        }
    }

    /**
     * Draws staff [s]'s events and measure rest in measure [g]. Returns where each column's tap targets start in
     * the staff's list, and, last, where the measure's events end.
     */
    private fun events(d: StaffDrawer, s: Int, g: MeasureGeometry): List<Int> {
        val measure = plan.measures[g.index]
        // A measure rest counts as the first column's, so a direction on beat 1 is read before it.
        val begin = d.hits.size
        val drawnFrom = d.items.size
        measure.measureRests[s]?.let { rest ->
            val width = Bravura.metrics(NotationRules.restGlyph(rest.event.duration.value)).width
            d.rest(rest, (g.contentLeft + g.contentRight - width) / 2)
        }
        // Beams first: they decide where their notes' stems end.
        val columnOf = measure.columns.withIndex()
            .flatMap { (c, column) -> column.entries.map { it.plan.event.id to c } }
            .toMap()
        val stemEnds = measure.beams.filter { it.staff == s }
            .flatMap { group -> d.beams(group, group.events.map { g.columnX[columnOf.getValue(it.event.id)] }).entries }
            .associate { it.key to it.value }
        val starts = mutableListOf<Int>()
        measure.columns.forEachIndexed { c, column ->
            starts += if (c == 0) begin else d.hits.size
            for (entry in column.entries) {
                if (entry.staff != s) continue
                when (val p = entry.plan) {
                    is NoteEventPlan -> d.noteEvent(p, g.columnX[c], stemEnds[p.event.id])
                    is RestEventPlan -> d.rest(p, g.columnX[c])
                }
            }
        }
        // Tuplets last: they keep clear of the notes, stems and beams they span.
        val x = { id: ElementId -> g.columnX[columnOf.getValue(id)] }
        measure.tuplets.filter { it.staff == s }.forEach { d.tuplet(it, x, drawnFrom) }
        return starts + d.hits.size
    }

    /**
     * Puts each of [hits], the tap targets of hairpins starting on this line of staff [s], in [d]'s in reading order:
     * just before the first note or rest at or after where it starts, as a dynamic there is.
     */
    private fun inReadingOrder(d: StaffDrawer, s: Int, hits: List<HitTarget>) {
        val staffInPart = plan.staves[s].staffInPart
        // Each event's moment in the score's time.
        val at = HashMap<ElementId, Int>()
        plan.staves[s].part.measures.forEachIndexed { m, measure ->
            var t = plan.starts[m]
            for (e in measure.staves[staffInPart].events) {
                at[e.id] = t
                t += e.duration.ticks
            }
        }
        for (hit in hits) {
            val ref = hit.ref as ElementRef.DirectionRef
            val start = (plan.hairpinSpans[s] + plan.pedalSpans[s]).first {
                it.direction.id == ref.directionId
            }.startTick
            val before = d.hits.indexOfFirst { h ->
                val id = (h.ref as? ElementRef.NoteRef)?.eventId ?: (h.ref as? ElementRef.EventRef)?.eventId
                id != null && (at[id] ?: -1) >= start
            }
            if (before < 0) d.hits += hit else d.hits.add(before, hit)
        }
    }

    /**
     * The barline drawn at the end of [part]'s measure [g], or null if none is: a start repeat sitting on the
     * barline into the [next] measure replaces it, unless it ends a repeat, when the two signs combine.
     */
    private fun shownEndBarline(part: Part, g: MeasureGeometry, next: MeasureGeometry?): Barline? {
        val type = plan.endBarline(part, g.index) ?: return null
        val replaced = next != null && next.startRepeatOnBarline &&
            part.measures.getOrNull(next.index)?.startRepeat == true && type != Barline.REPEAT_END
        return type.takeUnless { replaced }
    }

    /** A tap target from [left] to [right] the height of the staff [d] draws. */
    private fun staffBox(d: StaffDrawer, left: Float, right: Float): Rect =
        Rect(left, d.y(Staff.TOP_LINE), right, d.y(Staff.BOTTOM_LINE)).inflate(Engraving.HIT_SLOP)

    /**
     * What joins the staves: barlines through each part's staves, a barline through every staff at the start of a
     * line with more than one, braces for grand staves, and part names.
     */
    private fun connect(
        d: StaffDrawer,
        tops: List<Float>,
        left: Float,
        measures: List<MeasureGeometry>,
        first: Boolean,
    ) {
        val byPart = plan.staves.indices.groupBy { plan.staves[it].partIndex }
        for ((p, staves) in byPart) {
            val part = plan.parts[p]
            val partTops = staves.map { tops[it] }
            val top = partTops.first()
            val bottom = partTops.last()
            measures.forEachIndexed { k, g ->
                shownEndBarline(part, g, measures.getOrNull(k + 1))?.let {
                    d.endBarline(g.right, it, top, bottom, partTops)
                }
                val startsRepeat = part.measures.getOrNull(g.index)?.startRepeat == true
                if (startsRepeat && g.startRepeatX != null) d.startRepeat(g.startRepeatX, top, bottom, partTops)
            }
            if (staves.size > 1) brace(d, left, top, bottom)
            name(d, PartNames.label(part, first), left, (top + bottom + Staff.HEIGHT) / 2)
        }
        if (tops.size > 1) d.endBarline(left + Barlines.thin, Barline.REGULAR, tops.first(), tops.last(), emptyList())
    }

    /** A brace left of the line, from the top line at [top] to the bottom of the staff whose top is [bottom]. */
    private fun brace(d: StaffDrawer, left: Float, top: Float, bottom: Float) {
        // The brace is drawn one staff high, scaled to the staves it joins.
        val scale = (bottom + Staff.HEIGHT - top) / Staff.HEIGHT
        val x = left - PartNames.BRACE_GAP - Bravura.metrics(Glyph.Brace).advance * scale
        d.glyph(Glyph.Brace, x, Staff.y(bottom, Staff.BOTTOM_LINE), owner = null, scale = scale)
    }

    /** A part's name, right-aligned left of the line (and its brace), centred on its staves at [middle]. */
    private fun name(d: StaffDrawer, label: String, left: Float, middle: Float) {
        if (label.isEmpty()) return
        val x = left - plan.braceSpace - PartNames.NAME_GAP
        d.items += TextItem(label, x, middle + PartNames.SIZE * TEXT_CENTER, PartNames.SIZE, TextAlign.RIGHT)
    }

    private companion object {
        /** The narrowest a staff label's tap target is, where a line has no part names. */
        const val MIN_LABEL_WIDTH = 3f

        /** The least room between the notes and marks of neighbouring staves. */
        const val CLEARANCE = 1f

        /** Drop from the middle of the staves to a name's baseline, as a fraction of its size, to centre it. */
        const val TEXT_CENTER = 0.35f
    }
}

/**
 * Staff [s]'s ties, slurs and glides in [plan] on the line of measures [range], whose music runs from [contentLeft] to
 * [right]: those running on from the line before, or into the next, to or from its ends.
 */
private fun StaffDrawer.lines(plan: LayoutPlan, s: Int, range: IntRange, contentLeft: Float, right: Float) {
    ties(plan.ties(s, range), tieContinuationStart(contentLeft), right - 1f)
    slurs(plan.slurs(s, range), lineStart = contentLeft - SLUR_INSET, lineEnd = right - SLUR_INSET)
    glides(plan.glides(s, range), lineStart = contentLeft - SLUR_INSET, lineEnd = right - SLUR_INSET)
}

/** How far inside the line's music a slur or glide continued from or to another line starts or ends. */
private const val SLUR_INSET = 0.5f
