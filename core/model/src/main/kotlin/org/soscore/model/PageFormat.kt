package org.soscore.model

/**
 * The page a score is laid out on, measured in staff spaces (the distance between two staff lines).
 *
 * soscore's layout draws on it, and MusicXML export writes it, with the title block's positions, so other apps
 * lay out the first page as soscore does. Keeping both in one place stops them drifting apart.
 */
data class PageFormat(
    val width: Float = LETTER_WIDTH,
    val height: Float = LETTER_HEIGHT,
    val margin: Float = DEFAULT_MARGIN,
    /** The size of a staff space on paper. */
    val staffSpaceMm: Float = DEFAULT_STAFF_SPACE_MM,
) {
    /**
     * The same paper and margins with a staff space of [mm]: a smaller staff space fits more music on the page,
     * which then measures more staff spaces.
     */
    fun withStaffSpace(mm: Float): PageFormat {
        val ratio = staffSpaceMm / mm
        return PageFormat(width * ratio, height * ratio, margin * ratio, mm)
    }

    /** Converts [staffSpaces] to points (1/72 inch), as text sizes are given in MusicXML. */
    fun points(staffSpaces: Float): Float = staffSpaces * staffSpaceMm * POINTS_PER_INCH / MM_PER_INCH

    private companion object {
        /** US Letter (215.9 by 279.4 mm) at a 1.75 mm staff space. */
        const val LETTER_WIDTH = 123.4f
        const val LETTER_HEIGHT = 159.7f
        const val DEFAULT_MARGIN = 8f
        const val DEFAULT_STAFF_SPACE_MM = 1.75f
        const val POINTS_PER_INCH = 72f
        const val MM_PER_INCH = 25.4f
    }
}

/**
 * Where the text of the first page goes, in staff spaces: the title, subtitle, composer and lyricist as
 * baselines below the top margin, and the copyright at the foot of the page.
 */
object TitleBlock {
    const val TITLE_BASELINE = 3.5f
    const val TITLE_SIZE = 3.2f
    const val SUBTITLE_BASELINE = 6f
    const val SUBTITLE_SIZE = 1.8f

    /** The composer is right-aligned and the lyricist left-aligned, on the same baseline. */
    const val CREDIT_BASELINE = 8.5f
    const val CREDIT_SIZE = 1.6f

    /** The copyright, one notice per line, centred and ending on the bottom margin. */
    const val COPYRIGHT_SIZE = 1.4f

    /** Distance between baselines of text with several lines, as a multiple of the text size. */
    const val LINE_SPACING = 1.25f
}
