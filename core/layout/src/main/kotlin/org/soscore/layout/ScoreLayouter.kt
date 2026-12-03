package org.soscore.layout

import kotlin.math.floor
import org.soscore.model.PageFormat
import org.soscore.model.Score

/** Page geometry, in staff spaces: the [page], and the space between staves and lines of music. */
data class LayoutOptions(
    val page: PageFormat = PageFormat(),
    /** Space between the staves of one part, such as a grand staff: one staff's bottom line to the next's top. */
    val staffGap: Float = 6f,
    /** Space between the staves of different parts. */
    val partGap: Float = 7f,
    /** Space between lines of music: the bottom line of one line's last staff to the top of the next line. */
    val systemGap: Float = 8f,
    /**
     * Lays the whole score out as one line of music at its natural spacing, on one page as wide as the line and as
     * tall as it needs, with no title: the continuous view, scrolled sideways, for narrow screens such as phones.
     */
    val continuous: Boolean = false,
) {
    val pageWidth: Float get() = page.width
    val pageHeight: Float get() = page.height
    val margin: Float get() = page.margin
}

/** Where the first staff usually starts below the top margin, with and without a title block. */
private const val FIRST_STAFF_BELOW_TITLE = 12f
private const val FIRST_STAFF_NO_TITLE = 2f

/** The least room between the notes and marks of one line of music and the next, or the title above. */
private const val CLEARANCE = 1f

/**
 * The smallest staff space a score is shrunk to so that a line of music with many staves fits on a page: about
 * the size used for large orchestral scores. A line still too tall runs off the page.
 */
private const val MIN_STAFF_SPACE_MM = 1f

/** Shrinks a little more than exactly needed, as the smaller score's lines may break differently. */
private const val SHRINK_MARGIN = 0.97f

/** Reduced staff sizes are whole multiples of this, in millimetres. */
private const val STAFF_SPACE_STEP = 0.05f

/**
 * Turns a [Score] into positioned glyphs and lines.
 *
 * Every part is laid out, each with its one or two staves, and the staves of each line of music share their
 * measures' positions, so notes that sound together line up. Handles clefs, key and time signatures (including
 * changes), notes, chords, rests, dots, accidentals, ledger lines, ties, beams, barlines and repeats, directions,
 * part names, grand-staff braces, line breaking, justification and pages, with the title, credits and copyright.
 * Staves and lines of music are spaced further apart where their notes or marks would meet, and a score whose
 * lines are too tall for the page is drawn with a smaller staff, as large orchestral scores are.
 *
 * A layouter remembers its last layout: laying out a new version of the same score plans only the measures that
 * changed and draws only the lines they fall on, so use one layouter for the successive versions of a score as
 * it is edited. It can be called from any thread, one layout at a time.
 */
class ScoreLayouter(private val options: LayoutOptions = LayoutOptions()) {
    private val plans = PlanCache()
    private val systems = SystemCache()
    private val placed = PlacedCache()
    private val reusedPages = PageCache()

    /** The layouter for this score at a smaller staff size, kept so that it can reuse its work too. */
    private var smaller: ScoreLayouter? = null

    /** How many measures and lines the last layout planned and drew afresh, rather than reusing. */
    internal val lastWork: Pair<Int, Int> get() = smaller?.lastWork ?: (plans.planned to systems.drawn)

    @Synchronized
    fun layout(score: Score): ScoreLayout {
        plans.start()
        systems.start()
        val plan = LayoutPlan(score, options, plans)
        plans.finish()
        val empty = plan.measureCount == 0 || plan.staves.isEmpty()
        if (options.continuous && !empty) {
            val page = continuous(plan)
            systems.finish()
            return ScoreLayout(listOf(page))
        }
        val drawn = if (empty) {
            emptyList()
        } else {
            val drawer = SystemDrawer(plan, options)
            breakIntoSystems(plan).map { sys -> systems.draw(plan.systemKey(sys)) { drawer.draw(sys) } }
        }
        systems.finish()
        smaller = smallerFor(drawn)
        return when {
            empty -> ScoreLayout(listOf(emptyPage(score)))
            else -> smaller?.layout(score) ?: ScoreLayout(paginate(score, drawn))
        }
    }

    /**
     * A layouter with a smaller staff, if the tallest of the [drawn] lines doesn't fit on the page at this size:
     * the one from last time if it's the same size, so that it can reuse its work.
     */
    private fun smallerFor(drawn: List<DrawnSystem>): ScoreLayouter? {
        val tallest = drawn.maxOfOrNull {
            (it.skyline.lowest ?: it.stavesHeight) - minOf(0f, it.skyline.highest ?: 0f)
        } ?: 0f
        val room = options.pageHeight - 2 * options.margin
        val page = options.page
        if (tallest <= room || page.staffSpaceMm <= MIN_STAFF_SPACE_MM) return null
        // Rounded down to a step, so small edits keep the same size, and the smaller layouter's work.
        val exact = page.staffSpaceMm * room / tallest * SHRINK_MARGIN
        val size = maxOf(MIN_STAFF_SPACE_MM, floor(exact / STAFF_SPACE_STEP) * STAFF_SPACE_STEP)
        return smaller?.takeIf { it.options.page.staffSpaceMm == size }
            ?: ScoreLayouter(options.copy(page = page.withStaffSpace(size)))
    }

    /**
     * The continuous view's one page: every measure on one line at its natural width, the page as wide as the line
     * and as tall as it and the marks above and below it, with the usual margin all round.
     */
    private fun continuous(plan: LayoutPlan): PageLayout {
        val all = 0 until plan.measureCount
        val line = plan.indent(firstLine = true) + plan.prefixWidth(0) +
            all.sumOf { plan.naturalWidth(it, it == 0).toDouble() }.toFloat()
        val width = line + 2 * options.margin
        val wide = options.copy(page = options.page.copy(width = width))
        val sys = SystemPlan(all, firstLine = true, lastLine = true)
        val drawn = systems.draw(listOf(plan.systemKey(sys), width)) { SystemDrawer(plan, wide).draw(sys) }
        val above = -minOf(0f, drawn.skyline.highest ?: 0f)
        val below = maxOf(drawn.stavesHeight, drawn.skyline.lowest ?: 0f)
        val height = options.margin + above + below + options.margin
        placed.start()
        reusedPages.start()
        val page = reusedPages.page(
            wide.copy(page = wide.page.copy(height = height)),
            listOf(placed.place(drawn, options.margin + above)),
        )
        placed.finish()
        reusedPages.finish()
        return page
    }

    /** Fills each line with as many measures as fit at their natural width. */
    private fun breakIntoSystems(plan: LayoutPlan): List<SystemPlan> {
        val ranges = mutableListOf<IntRange>()
        var start = 0
        while (start < plan.measureCount) {
            val available = options.pageWidth - 2 * options.margin - plan.indent(firstLine = ranges.isEmpty())
            var end = start
            var width = plan.prefixWidth(start) + plan.naturalWidth(start, true)
            while (end + 1 < plan.measureCount) {
                val next = plan.naturalWidth(end + 1, false)
                // Ending the line there, it may need room to warn of the next line's key or time.
                if (width + next + plan.warningWidth(end + 1) > available) break
                width += next
                end++
            }
            ranges += start..end
            start = end + 1
        }
        return ranges.mapIndexed { i, r -> SystemPlan(r, firstLine = i == 0, lastLine = i == ranges.lastIndex) }
    }

    /**
     * Puts the lines of music on pages, each the usual gap below the one before, or further where their notes or
     * marks would meet, and starts a new page when the next line doesn't fit.
     */
    private fun paginate(score: Score, systems: List<DrawnSystem>): List<PageLayout> {
        placed.start()
        reusedPages.start()
        val pages = mutableListOf<PageLayout>()
        // The lines of music on the page being filled, placed.
        var onPage = mutableListOf<DrawnSystem>()
        val text = TitleText(options.page)

        // The title block sits above the first line of the first page, and the copyright at its foot.
        val header = text.header(score.metadata)
        val headerBottom = header.items.maxOfOrNull { it.box().bottom }
        var bottom = options.pageHeight - options.margin - text.copyrightHeight(score.metadata)
        var previous: Pair<DrawnSystem, Float>? = null

        fun finishPage() {
            pages += if (pages.isEmpty()) {
                reusedPages.page(options, onPage, header, text.copyright(score.metadata))
            } else {
                reusedPages.page(options, onPage)
            }
        }

        /** Where the top line of [sys] goes: below the line before, or at the top of the page. */
        fun topOf(sys: DrawnSystem): Float {
            val highest = sys.skyline.highest ?: 0f
            val before = previous
            return when {
                before != null -> {
                    val (prev, prevTop) = before
                    val usual = prevTop + prev.stavesHeight + options.systemGap
                    maxOf(usual, prevTop + (prev.skyline.distanceTo(sys.skyline, CLEARANCE) ?: 0f))
                }

                pages.isEmpty() && headerBottom != null ->
                    maxOf(options.margin + FIRST_STAFF_BELOW_TITLE, headerBottom + CLEARANCE - highest)

                else -> maxOf(options.margin + FIRST_STAFF_NO_TITLE, options.margin - highest)
            }
        }

        for (sys in systems) {
            var top = topOf(sys)
            if (top + (sys.skyline.lowest ?: sys.stavesHeight) > bottom && onPage.isNotEmpty()) {
                finishPage()
                onPage = mutableListOf()
                bottom = options.pageHeight - options.margin
                previous = null
                top = topOf(sys)
            }
            onPage += placed.place(sys, top)
            previous = sys to top
        }
        finishPage()
        placed.finish()
        reusedPages.finish()
        return pages
    }

    private fun emptyPage(score: Score): PageLayout {
        val text = TitleText(options.page)
        val header = text.header(score.metadata)
        val copyright = text.copyright(score.metadata)
        return PageLayout(
            options.pageWidth,
            options.pageHeight,
            header.items + copyright.items,
            header.hits + copyright.hits,
            emptyList(),
        )
    }
}
