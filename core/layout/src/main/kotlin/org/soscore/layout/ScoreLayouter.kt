package org.soscore.layout

import org.soscore.layout.LayoutItem.TextItem
import org.soscore.model.Score

/** Page geometry, in staff spaces. Defaults are US Letter at a 1.75 mm staff space. */
data class LayoutOptions(
    val pageWidth: Float = 123.4f,
    val pageHeight: Float = 159.7f,
    val margin: Float = 8f,
    /** Space between the staves of one part, such as a grand staff: one staff's bottom line to the next's top. */
    val staffGap: Float = 6f,
    /** Space between the staves of different parts. */
    val partGap: Float = 7f,
    /** Space between lines of music: the bottom line of one line's last staff to the top of the next line. */
    val systemGap: Float = 8f,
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

/**
 * Turns a [Score] into positioned glyphs and lines.
 *
 * Every part is laid out, each with its one or two staves, and the staves of each line of music share their
 * measures' positions, so notes that sound together line up. Handles clefs, key and time signatures (including
 * changes), notes, chords, rests, dots, accidentals, ledger lines, part names, grand-staff braces, line breaking,
 * justification and pages. Not yet: beams (flags for now), ties, barline types, directions.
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

        // The title block sits above the first system of the first page.
        val header = titleItems(score)
        items += header
        var top = options.margin + if (header.isNotEmpty()) FIRST_STAFF_BELOW_TITLE else FIRST_STAFF_NO_TITLE

        for (sys in systems) {
            if (top + plan.systemHeight + options.margin > options.pageHeight && systemLayouts.isNotEmpty()) {
                pages += PageLayout(options.pageWidth, options.pageHeight, items, hits, systemLayouts)
                items = mutableListOf()
                hits = mutableListOf()
                systemLayouts = mutableListOf()
                top = options.margin + FIRST_STAFF_NO_TITLE
            }
            val drawn = drawer.draw(sys, top)
            items += drawn.items
            hits += drawn.hits
            systemLayouts += drawn.layout
            top += plan.systemHeight + options.systemGap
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

    private fun emptyPage(score: Score) =
        PageLayout(options.pageWidth, options.pageHeight, titleItems(score), emptyList(), emptyList())
}
