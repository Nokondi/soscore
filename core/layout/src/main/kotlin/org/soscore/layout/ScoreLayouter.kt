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

/** Where the first staff starts below the top margin, with and without a title block. */
private const val FIRST_STAFF_BELOW_TITLE = 12f
private const val FIRST_STAFF_NO_TITLE = 2f

/**
 * Turns a [Score] into positioned glyphs and lines.
 *
 * Every part is laid out, each with its one or two staves, and the staves of each line of music share their
 * measures' positions, so notes that sound together line up. Handles clefs, key and time signatures (including
 * changes), notes, chords, rests, dots, accidentals, ledger lines, part names, grand-staff braces, line breaking,
 * justification and pages, with the title, credits and copyright. Not yet: beams (flags for now), ties.
 */
class ScoreLayouter(private val options: LayoutOptions = LayoutOptions()) {

    fun layout(score: Score): ScoreLayout {
        val plan = LayoutPlan(score, options)
        if (plan.measureCount == 0 || plan.staves.isEmpty()) return ScoreLayout(listOf(emptyPage(score)))
        return ScoreLayout(paginate(score, plan, breakIntoSystems(plan)))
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

    private fun paginate(score: Score, plan: LayoutPlan, systems: List<SystemPlan>): List<PageLayout> {
        val pages = mutableListOf<PageLayout>()
        var items = mutableListOf<LayoutItem>()
        var hits = mutableListOf<HitTarget>()
        var systemLayouts = mutableListOf<SystemLayout>()
        val drawer = SystemDrawer(plan, options)
        val text = TitleText(options.page)

        // The title block sits above the first line of the first page, and the copyright at its foot.
        val header = text.header(score.metadata)
        items += header.items
        hits += header.hits
        var top = options.margin + if (header.items.isNotEmpty()) FIRST_STAFF_BELOW_TITLE else FIRST_STAFF_NO_TITLE
        var bottom = options.pageHeight - options.margin - text.copyrightHeight(score.metadata)

        fun finishPage() {
            if (pages.isEmpty()) {
                val copyright = text.copyright(score.metadata)
                items += copyright.items
                hits += copyright.hits
            }
            pages += PageLayout(options.pageWidth, options.pageHeight, items, hits, systemLayouts)
        }

        for (sys in systems) {
            if (top + plan.systemHeight > bottom && systemLayouts.isNotEmpty()) {
                finishPage()
                items = mutableListOf()
                hits = mutableListOf()
                systemLayouts = mutableListOf()
                top = options.margin + FIRST_STAFF_NO_TITLE
                bottom = options.pageHeight - options.margin
            }
            val drawn = drawer.draw(sys, top)
            items += drawn.items
            hits += drawn.hits
            systemLayouts += drawn.layout
            top += plan.systemHeight + options.systemGap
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
