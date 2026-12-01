package org.soscore.layout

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

/**
 * Turns a [Score] into positioned glyphs and lines.
 *
 * Every part is laid out, each with its one or two staves, and the staves of each line of music share their
 * measures' positions, so notes that sound together line up. Handles clefs, key and time signatures (including
 * changes), notes, chords, rests, dots, accidentals, ledger lines, ties, beams, barlines and repeats, directions,
 * part names, grand-staff braces, line breaking, justification and pages, with the title, credits and copyright.
 * Staves and lines of music are spaced further apart where their notes or marks would meet, and a score whose
 * lines are too tall for the page is drawn with a smaller staff, as large orchestral scores are.
 */
class ScoreLayouter(private val options: LayoutOptions = LayoutOptions()) {

    fun layout(score: Score): ScoreLayout {
        val plan = LayoutPlan(score, options)
        if (plan.measureCount == 0 || plan.staves.isEmpty()) return ScoreLayout(listOf(emptyPage(score)))
        val drawer = SystemDrawer(plan, options)
        val systems = breakIntoSystems(plan).map(drawer::draw)
        val tallest = systems.maxOf { (it.skyline.lowest ?: it.stavesHeight) - minOf(0f, it.skyline.highest ?: 0f) }
        val room = options.pageHeight - 2 * options.margin
        val page = options.page
        if (tallest > room && page.staffSpaceMm > MIN_STAFF_SPACE_MM) {
            val smaller = maxOf(MIN_STAFF_SPACE_MM, page.staffSpaceMm * room / tallest * SHRINK_MARGIN)
            return ScoreLayouter(options.copy(page = page.withStaffSpace(smaller))).layout(score)
        }
        return ScoreLayout(paginate(score, systems))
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
                if (width + next > available) break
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
        val pages = mutableListOf<PageLayout>()
        var items = mutableListOf<LayoutItem>()
        var hits = mutableListOf<HitTarget>()
        var systemLayouts = mutableListOf<SystemLayout>()
        val text = TitleText(options.page)

        // The title block sits above the first line of the first page, and the copyright at its foot.
        val header = text.header(score.metadata)
        items += header.items
        hits += header.hits
        val headerBottom = header.items.maxOfOrNull { it.box().bottom }
        var bottom = options.pageHeight - options.margin - text.copyrightHeight(score.metadata)
        var previous: Pair<DrawnSystem, Float>? = null

        fun finishPage() {
            if (pages.isEmpty()) {
                val copyright = text.copyright(score.metadata)
                items += copyright.items
                hits += copyright.hits
            }
            pages += PageLayout(options.pageWidth, options.pageHeight, items, hits, systemLayouts)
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
            if (top + (sys.skyline.lowest ?: sys.stavesHeight) > bottom && systemLayouts.isNotEmpty()) {
                finishPage()
                items = mutableListOf()
                hits = mutableListOf()
                systemLayouts = mutableListOf()
                bottom = options.pageHeight - options.margin
                previous = null
                top = topOf(sys)
            }
            val placed = sys.movedDown(top)
            items += placed.items
            hits += placed.hits
            systemLayouts += placed.layout
            previous = sys to top
        }
        finishPage()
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
