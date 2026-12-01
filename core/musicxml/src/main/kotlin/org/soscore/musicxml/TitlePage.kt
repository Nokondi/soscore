package org.soscore.musicxml

import kotlin.math.roundToInt
import org.soscore.model.PageFormat
import org.soscore.model.ScoreMetadata
import org.soscore.model.TitleBlock

/**
 * Writes the page size (`<defaults>`) and the text on the first page (`<credit>`): title, subtitle, composer,
 * lyricist and copyright, each where soscore places it.
 *
 * The header already holds these texts, but other apps lay out the first page from credits. Without them they
 * each guess, and differently: MuseScore 4 shows only the subtitle as the title, and Dorico only the title. A
 * credit needs a position, because MuseScore piles credits without one in a single place, and a position needs a
 * page size.
 *
 * The page and positions come from [PageFormat] and [TitleBlock], which soscore's layout also uses. MusicXML
 * measures in tenths of a staff space, with y counted up from the bottom of the page. The reader ignores both
 * elements, since the header says the same.
 */
internal object TitlePage {

    fun write(xml: Xml, md: ScoreMetadata, page: PageFormat = PageFormat()) {
        xml.defaults(page)
        val top = page.height - page.margin
        val center = page.width / 2
        val right = page.width - page.margin
        with(TitleBlock) {
            xml.credit(page, "title", md.title, center, top - TITLE_BASELINE, "center", TITLE_SIZE)
            xml.credit(page, "subtitle", md.subtitle, center, top - SUBTITLE_BASELINE, "center", SUBTITLE_SIZE)
            xml.credit(page, "composer", md.composer, right, top - CREDIT_BASELINE, "right", CREDIT_SIZE)
            xml.credit(page, "lyricist", md.lyricist, page.margin, top - CREDIT_BASELINE, "left", CREDIT_SIZE)
            // Copyright sits on the bottom margin and grows upward, a line per notice.
            val notices = md.copyright.lines().filter { it.isNotBlank() }.joinToString("\n")
            xml.credit(page, "rights", notices, center, page.margin, "center", COPYRIGHT_SIZE)
        }
    }

    private fun Xml.defaults(page: PageFormat) = tag("defaults") {
        tag("scaling") {
            text("millimeters", page.staffSpaceMm * STAFF_SPACES_PER_STAFF)
            text("tenths", TENTHS_PER_SPACE * STAFF_SPACES_PER_STAFF)
        }
        tag("page-layout") {
            text("page-height", tenths(page.height))
            text("page-width", tenths(page.width))
            tag("page-margins", "type" to "both") {
                for (side in listOf("left", "right", "top", "bottom")) text("$side-margin", tenths(page.margin))
            }
        }
    }

    /**
     * One credit at ([x], [y]) staff spaces from the bottom left, with text [size] in staff spaces, unless [words]
     * is empty. [y] is the text's baseline.
     */
    private fun Xml.credit(
        page: PageFormat,
        type: String,
        words: String,
        x: Float,
        y: Float,
        justify: String,
        size: Float,
    ) {
        if (words.isEmpty()) return
        tag("credit", "page" to "1") {
            text("credit-type", type)
            words(
                "credit-words",
                words,
                "default-x" to "${tenths(x)}",
                "default-y" to "${tenths(y)}",
                "font-size" to "${(page.points(size) * POINT_PRECISION).roundToInt() / POINT_PRECISION}",
                "justify" to justify,
                "valign" to "baseline",
            )
        }
    }

    private fun tenths(staffSpaces: Float): Int = (staffSpaces * TENTHS_PER_SPACE).roundToInt()

    /** MusicXML's tenths are tenths of a staff space; its scaling is given for a whole staff, four spaces. */
    private const val TENTHS_PER_SPACE = 10
    private const val STAFF_SPACES_PER_STAFF = 4

    /** Text sizes are written to a tenth of a point. */
    private const val POINT_PRECISION = 10f
}
