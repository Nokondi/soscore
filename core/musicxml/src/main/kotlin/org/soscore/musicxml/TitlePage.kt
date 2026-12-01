package org.soscore.musicxml

import org.soscore.model.ScoreMetadata

/**
 * Writes the page size (`<defaults>`) and the text on the first page (`<credit>`): title, subtitle, composer,
 * lyricist and copyright, each where soscore places it.
 *
 * The header already holds these texts, but other apps lay out the first page from credits. Without them they
 * each guess, and differently: MuseScore 4 shows only the subtitle as the title, and Dorico only the title. A
 * credit needs a position, because MuseScore piles credits without one in a single place, and a position needs a
 * page size.
 *
 * The page and positions are soscore's: US Letter, a 1.75 mm staff space, and the title block of `ScoreLayouter`
 * in `:core:layout`, which this module can't depend on. Keep the two in step. MusicXML measures in tenths of a
 * staff space, with y counted up from the bottom of the page. The reader ignores both elements, since the header
 * says the same.
 */
internal object TitlePage {

    fun write(xml: Xml, md: ScoreMetadata) {
        xml.defaults()
        val top = PAGE_HEIGHT - MARGIN
        val center = PAGE_WIDTH / 2
        xml.credit("title", md.title, center, top - TITLE_BASELINE, "center", TITLE_SIZE)
        xml.credit("subtitle", md.subtitle, center, top - SUBTITLE_BASELINE, "center", SUBTITLE_SIZE)
        xml.credit("composer", md.composer, PAGE_WIDTH - MARGIN, top - COMPOSER_BASELINE, "right", COMPOSER_SIZE)
        xml.credit("lyricist", md.lyricist, MARGIN, top - COMPOSER_BASELINE, "left", COMPOSER_SIZE)
        // Copyright sits on the bottom margin and grows upward, a line per notice.
        val notices = md.copyright.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
        xml.credit("rights", notices, center, MARGIN, "center", COPYRIGHT_SIZE)
    }

    private fun Xml.defaults() = tag("defaults") {
        tag("scaling") {
            text("millimeters", STAFF_HEIGHT_MM)
            text("tenths", STAFF_HEIGHT_TENTHS)
        }
        tag("page-layout") {
            text("page-height", PAGE_HEIGHT)
            text("page-width", PAGE_WIDTH)
            tag("page-margins", "type" to "both") {
                for (side in listOf("left", "right", "top", "bottom")) text("$side-margin", MARGIN)
            }
        }
    }

    /** One credit, unless [words] is empty. [y] is the baseline of the text's last line. */
    private fun Xml.credit(type: String, words: String, x: Int, y: Int, justify: String, size: Double) {
        if (words.isEmpty()) return
        tag("credit", "page" to "1") {
            text("credit-type", type)
            text(
                "credit-words",
                words,
                "default-x" to "$x",
                "default-y" to "$y",
                "font-size" to "$size",
                "justify" to justify,
                "valign" to "baseline",
            )
        }
    }

    /** Ten tenths to a staff space, so a five-line staff (four spaces) is 40 tenths, and 7 mm at 1.75 mm a space. */
    private const val STAFF_HEIGHT_TENTHS = 40
    private const val STAFF_HEIGHT_MM = 7.0

    /** US Letter (215.9 by 279.4 mm) and an 8-space margin, in tenths, as in `LayoutOptions`. */
    private const val PAGE_WIDTH = 1234
    private const val PAGE_HEIGHT = 1597
    private const val MARGIN = 80

    /** Baselines below the top margin, in tenths, as in `ScoreLayouter`. */
    private const val TITLE_BASELINE = 35
    private const val SUBTITLE_BASELINE = 60
    private const val COMPOSER_BASELINE = 85

    /**
     * Text sizes in points, from `ScoreLayouter`'s sizes in staff spaces (3.2, 1.8 and 1.6) at 1.75 mm a space.
     * Copyright, not yet drawn by soscore, is a little smaller than the composer.
     */
    private const val TITLE_SIZE = 15.9
    private const val SUBTITLE_SIZE = 8.9
    private const val COMPOSER_SIZE = 7.9
    private const val COPYRIGHT_SIZE = 6.9
}
