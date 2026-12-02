package org.soscore.layout

import org.soscore.layout.LayoutItem.TextItem
import org.soscore.model.PageFormat
import org.soscore.model.ScoreMetadata
import org.soscore.model.TitleBlock

/**
 * Text measured without a font. The layout runs without access to the fonts the screen draws with, so text gets
 * room for an average character width; serif text averages about half its size.
 */
internal object TextMetrics {
    private const val CHAR_WIDTH = 0.55f

    /** Bold letters are wider: tempo marks such as "Adagio" need more room before their metronome mark. */
    private const val BOLD_CHAR_WIDTH = 0.65f

    /** Height above the baseline and depth below it, as fractions of the text size. */
    const val ASCENT = 0.75f
    const val DESCENT = 0.25f

    fun width(text: String, size: Float, bold: Boolean = false): Float =
        text.length * size * if (bold) BOLD_CHAR_WIDTH else CHAR_WIDTH

    /** Where [text] of [size] drawn at ([x], [y]) with [align] is, roughly, padded by [Engraving.HIT_SLOP]. */
    fun bounds(text: String, x: Float, y: Float, size: Float, align: TextAlign, bold: Boolean = false): Rect {
        val w = width(text, size, bold)
        val left = when (align) {
            TextAlign.LEFT -> x
            TextAlign.CENTER -> x - w / 2
            TextAlign.RIGHT -> x - w
        }
        return Rect(left, y - size * ASCENT, left + w, y + size * DESCENT).inflate(Engraving.HIT_SLOP)
    }
}

/** Items and tap targets drawn together, in reading order. */
internal class Drawn(val items: List<LayoutItem>, val hits: List<HitTarget>) {
    val part: PagePart get() = PagePart(items, hits)
}

/**
 * The first page's text from the score's details, placed by [TitleBlock]: title, subtitle, composer and lyricist
 * at the top, the copyright at the foot. Each can be tapped and is read by screen readers.
 */
internal class TitleText(private val page: PageFormat) {

    /** The title, subtitle, composer and lyricist, in reading order. Empty when the score has none of them. */
    fun header(md: ScoreMetadata): Drawn {
        val top = page.margin
        val center = page.width / 2
        val right = page.width - page.margin
        val credits = top + TitleBlock.CREDIT_BASELINE
        return with(TitleBlock) {
            draw(
                listOf(
                    Line(TextKind.TITLE, md.title, center, top + TITLE_BASELINE, TITLE_SIZE, TextAlign.CENTER),
                    Line(
                        TextKind.SUBTITLE,
                        md.subtitle,
                        center,
                        top + SUBTITLE_BASELINE,
                        SUBTITLE_SIZE,
                        TextAlign.CENTER,
                    ),
                    // Lyricist before composer: reading order runs left to right.
                    Line(TextKind.LYRICIST, md.lyricist, page.margin, credits, CREDIT_SIZE, TextAlign.LEFT),
                    Line(TextKind.COMPOSER, md.composer, right, credits, CREDIT_SIZE, TextAlign.RIGHT),
                ),
            )
        }
    }

    /** The copyright notices, a line each, centred with the last on the bottom margin. */
    fun copyright(md: ScoreMetadata): Drawn {
        val notices = notices(md)
        val bottom = page.height - page.margin
        val step = TitleBlock.COPYRIGHT_SIZE * TitleBlock.LINE_SPACING
        return draw(
            notices.mapIndexed { i, text ->
                val y = bottom - (notices.lastIndex - i) * step
                Line(TextKind.COPYRIGHT, text, page.width / 2, y, TitleBlock.COPYRIGHT_SIZE, TextAlign.CENTER)
            },
        )
    }

    /** Room the copyright takes above the bottom margin, including a gap above it, or 0 if there is none. */
    fun copyrightHeight(md: ScoreMetadata): Float {
        val lines = notices(md).size
        return if (lines == 0) 0f else lines * TitleBlock.COPYRIGHT_SIZE * TitleBlock.LINE_SPACING + COPYRIGHT_GAP
    }

    private fun notices(md: ScoreMetadata) = md.copyright.lines().map { it.trim() }.filter { it.isNotEmpty() }

    private class Line(
        val kind: TextKind,
        val text: String,
        val x: Float,
        val y: Float,
        val size: Float,
        val align: TextAlign,
    )

    /** Draws the lines that have text. A copyright of several lines is one tap target, read as one. */
    private fun draw(lines: List<Line>): Drawn {
        val shown = lines.filter { it.text.isNotBlank() }
        val items = shown.map { TextItem(it.text, it.x, it.y, it.size, it.align, ElementRef.TextRef(it.kind)) }
        val hits = shown.groupBy { it.kind }.map { (kind, group) ->
            val bounds = group.map { TextMetrics.bounds(it.text, it.x, it.y, it.size, it.align) }.reduce(Rect::union)
            HitTarget(ElementRef.TextRef(kind), bounds)
        }
        return Drawn(items, hits)
    }

    private companion object {
        /** Space kept between the music and the copyright. */
        const val COPYRIGHT_GAP = 2f
    }
}
