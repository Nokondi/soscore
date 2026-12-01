package org.soscore.layout

import org.soscore.layout.LayoutItem.TextItem
import org.soscore.layout.smufl.Bravura
import org.soscore.layout.smufl.Glyph
import org.soscore.model.Score

/** Page geometry, in staff spaces. Defaults are US Letter at a 1.75 mm staff space. */
data class LayoutOptions(
    val pageWidth: Float = 123.4f,
    val pageHeight: Float = 159.7f,
    val margin: Float = 8f,
    /** Distance from one staff's top line to the next staff's top line. */
    val systemDistance: Float = 12f,
)

/** Title block positions, as baselines below the top margin, and text sizes, in staff spaces. */
private const val TITLE_BASELINE = 3.5f
private const val TITLE_SIZE = 3.2f
private const val SUBTITLE_BASELINE = 6f
private const val SUBTITLE_SIZE = 1.8f
private const val COMPOSER_BASELINE = 8.5f
private const val COMPOSER_SIZE = 1.6f

/** Where the first staff starts below the top margin, with and without a title block. */
private const val FIRST_STAFF_BELOW_TITLE = 12f
private const val FIRST_STAFF_NO_TITLE = 2f

/** A last line filled less than this much is left at its natural width instead of being stretched. */
private const val MIN_FILL_TO_JUSTIFY_LAST_LINE = 0.75f

/**
 * Turns a [Score] into positioned glyphs and lines.
 *
 * Current scope (Phase 0 spike): the first part only, one staff, flags instead of beams,
 * no ties or slurs. Handles clefs, key and time signatures (including changes), notes,
 * chords, rests, dots, accidentals, ledger lines, system breaking, justification and pages.
 */
class ScoreLayouter(private val options: LayoutOptions = LayoutOptions()) {

    private class SystemPlan(val measureIndices: IntRange)

    /** Everything about the score that doesn't depend on line breaks. */
    private class Plan(val contexts: List<Context>, val measures: List<MeasurePlan>) {
        fun naturalWidth(i: Int, firstInSystem: Boolean): Float = Engraving.MEASURE_PAD_LEFT +
            (if (firstInSystem) 0f else AttributeMetrics.changesWidth(contexts[i])) +
            measures[i].eventsWidth +
            clefChangeWidth(contexts.getOrNull(i + 1)) +
            Engraving.MEASURE_PAD_RIGHT
    }

    fun layout(score: Score): ScoreLayout {
        val part = score.parts.firstOrNull() ?: return ScoreLayout(listOf(emptyPage(score)))
        val contexts = resolveContexts(part.measures)
        val plan = Plan(contexts, part.measures.mapIndexed { i, m -> MeasurePlanner.plan(m, contexts[i]) })
        return ScoreLayout(paginate(score, plan, breakIntoSystems(plan)))
    }

    /** Fills each line with as many measures as fit at their natural width. */
    private fun breakIntoSystems(plan: Plan): List<SystemPlan> {
        val available = options.pageWidth - 2 * options.margin
        val systems = mutableListOf<SystemPlan>()
        var start = 0
        while (start < plan.measures.size) {
            var end = start
            var width = AttributeMetrics.prefixWidth(plan.contexts[start]) + plan.naturalWidth(start, true)
            while (end + 1 < plan.measures.size) {
                val next = plan.naturalWidth(end + 1, false)
                if (width + next > available) break
                width += next
                end++
            }
            systems += SystemPlan(start..end)
            start = end + 1
        }
        return systems
    }

    private fun paginate(score: Score, plan: Plan, systems: List<SystemPlan>): List<PageLayout> {
        val pages = mutableListOf<PageLayout>()
        var items = mutableListOf<LayoutItem>()
        var hits = mutableListOf<HitTarget>()
        var systemLayouts = mutableListOf<SystemLayout>()

        // The title block sits above the first system of the first page.
        val header = titleItems(score)
        items += header
        var staffTop = options.margin + if (header.isNotEmpty()) FIRST_STAFF_BELOW_TITLE else FIRST_STAFF_NO_TITLE

        systems.forEachIndexed { si, sys ->
            if (staffTop + Staff.HEIGHT + options.margin > options.pageHeight && systemLayouts.isNotEmpty()) {
                pages += PageLayout(options.pageWidth, options.pageHeight, items, hits, systemLayouts)
                items = mutableListOf()
                hits = mutableListOf()
                systemLayouts = mutableListOf()
                staffTop = options.margin + FIRST_STAFF_NO_TITLE
            }
            val drawer = StaffDrawer(staffTop)
            systemLayouts += drawSystem(drawer, plan, sys, isLastSystem = si == systems.lastIndex)
            items += drawer.items
            hits += drawer.hits
            staffTop += options.systemDistance
        }
        pages += PageLayout(options.pageWidth, options.pageHeight, items, hits, systemLayouts)
        return pages
    }

    private fun titleItems(score: Score): List<LayoutItem> {
        val md = score.metadata
        val top = options.margin
        val center = options.pageWidth / 2
        val right = options.pageWidth - options.margin
        return listOfNotNull(
            md.title.takeIf { it.isNotBlank() }
                ?.let { TextItem(it, center, top + TITLE_BASELINE, TITLE_SIZE, TextAlign.CENTER) },
            md.subtitle.takeIf { it.isNotBlank() }
                ?.let { TextItem(it, center, top + SUBTITLE_BASELINE, SUBTITLE_SIZE, TextAlign.CENTER) },
            md.composer.takeIf { it.isNotBlank() }
                ?.let { TextItem(it, right, top + COMPOSER_BASELINE, COMPOSER_SIZE, TextAlign.RIGHT) },
        )
    }

    private fun drawSystem(d: StaffDrawer, plan: Plan, sys: SystemPlan, isLastSystem: Boolean): SystemLayout {
        val left = options.margin
        val first = sys.measureIndices.first
        val firstCtx = plan.contexts[first]
        var x = d.attributes(left, firstCtx, clef = true, key = true, time = firstCtx.timeChanged, leadingGap = true)

        val stretch = stretchFactor(plan, sys, available = options.pageWidth - options.margin - x, isLastSystem)
        val slots = sys.measureIndices.map { i ->
            val measureLeft = x
            x = drawMeasure(d, plan, i, x, firstInSystem = i == first, stretch)
            d.barline(x, final = i == plan.measures.lastIndex)
            MeasureSlot(plan.measures[i].measure.id, measureLeft, x)
        }
        d.staffLines(left, x)
        return SystemLayout(d.staffTop, left, x, slots)
    }

    /**
     * How much to multiply each event's natural spacing by so the line fills [available].
     * A short last line keeps its natural spacing.
     */
    private fun stretchFactor(plan: Plan, sys: SystemPlan, available: Float, isLastSystem: Boolean): Float {
        val first = sys.measureIndices.first
        val natural = sys.measureIndices.sumOf { plan.naturalWidth(it, it == first).toDouble() }.toFloat()
        val springs = sys.measureIndices.sumOf { plan.measures[it].springTotal.toDouble() }.toFloat()
        return if (isLastSystem && natural / available < MIN_FILL_TO_JUSTIFY_LAST_LINE) {
            1f
        } else {
            1f + (available - natural) / springs.coerceAtLeast(Float.MIN_VALUE)
        }
    }

    /** Draws measure [i] starting at [x0]. Returns the x of its closing barline. */
    private fun drawMeasure(
        d: StaffDrawer,
        plan: Plan,
        i: Int,
        x0: Float,
        firstInSystem: Boolean,
        stretch: Float,
    ): Float {
        val measure = plan.measures[i]
        val ctx = plan.contexts[i]
        var x = x0 + Engraving.MEASURE_PAD_LEFT
        if (!firstInSystem) {
            // A clef change was drawn at the end of the measure before, so only key and time go here.
            x = d.attributes(x, ctx, clef = false, ctx.keyChanged, ctx.timeChanged, leadingGap = false)
        }
        if (measure.isFullMeasureRest) {
            // A whole-measure rest is centred in the measure.
            val rest = measure.events[0] as RestEventPlan
            val width = rest.justifiedRight(stretch)
            d.rest(rest, x + (width - Bravura.metrics(Glyph.RestWhole).width) / 2)
            x += width
        } else {
            for (ev in measure.events) {
                x += ev.leftWidth
                when (ev) {
                    is NoteEventPlan -> d.noteEvent(ev, x)
                    is RestEventPlan -> d.rest(ev, x)
                }
                x += ev.justifiedRight(stretch)
            }
        }
        plan.contexts.getOrNull(i + 1)?.takeIf { it.clefChanged }?.let { x = d.clefChange(x, it) }
        return x + Engraving.MEASURE_PAD_RIGHT
    }

    private fun emptyPage(score: Score) =
        PageLayout(options.pageWidth, options.pageHeight, titleItems(score), emptyList(), emptyList())
}
