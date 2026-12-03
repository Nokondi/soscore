package org.soscore.layout

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.soscore.model.LongScore
import org.soscore.model.ScoreMetadata

/** The continuous view: the whole score on one line, on one page as wide as the line, with nothing left out. */
class ContinuousLayoutTest {
    private val continuous = LayoutOptions(continuous = true)

    @Test
    fun `the whole score is one line on one wide page`() {
        val score = LongScore.create(measures = 40)
        val layout = ScoreLayouter(continuous).layout(score)
        val page = layout.pages.single()
        val line = page.systems.single()
        assertEquals(40, line.measures.size)
        assertTrue(page.width > page.height * 5, "a page of 40 measures on one line is far wider than it's tall")
        // The usual margin either side of the line, and the line at its natural spacing.
        assertEquals(page.width - continuous.margin, line.right, 0.01f)
        assertTrue(page.items.all { it.box().top >= 0f && it.box().bottom <= page.height }, "everything is on the page")
    }

    @Test
    fun `it has every symbol the page view has, in the same reading order, apart from the title`() {
        val score = LongScore.create(measures = 24).let { it.copy(metadata = ScoreMetadata()) }
        val pages = ScoreLayouter().layout(score)
        val line = ScoreLayouter(continuous).layout(score)
        // Each line of the page view starts with a label for each staff; the continuous view has one line.
        val symbols = { l: ScoreLayout -> l.navigationOrder.filterNot { it is ElementRef.StaffRef } }
        assertEquals(symbols(pages).toSet(), symbols(line).toSet())
    }

    @Test
    fun `laying out the same score again reuses the line`() {
        val score = LongScore.create(measures = 30)
        val layouter = ScoreLayouter(continuous)
        val first = layouter.layout(score)
        val again = layouter.layout(score)
        assertEquals(0, layouter.lastWork.second)
        assertTrue(first.pages.single() === again.pages.single())
    }
}
