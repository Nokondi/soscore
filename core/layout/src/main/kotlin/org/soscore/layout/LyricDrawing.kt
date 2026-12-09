package org.soscore.layout

import org.soscore.layout.LayoutItem.TextItem

/**
 * Draws staff [s]'s lyrics on this line of [measures], a page [width] across, under everything of the staff drawn so
 * far: each verse on its own line, the first below the lowest of the line's notes, stems, ties and slurs, all at one
 * level across the line, as Gould sets them. A syllable is centred under its note, or starts at it where it's held;
 * hyphens join the syllables of a word, and an extender runs under the notes a syllable is held over. A word or held
 * syllable going on into the next line has its hyphen or extender drawn again at that line's start. Where a staff has
 * more than one verse, each verse's number goes before its first syllable. Returns each syllable's tap target, for the
 * caller to put in reading order once the line's other targets are in: after its note's.
 */
internal fun StaffDrawer.lyrics(
    plan: LayoutPlan,
    s: Int,
    measures: List<MeasureGeometry>,
    width: Float,
): List<HitTarget> {
    val staff = plan.lyrics[s]
    val line = LyricLine(measures)
    val here = staff.syllables.filter { it.note.measure in line.range }
    val spans = staff.spans(line.range)
    if (here.isEmpty() && spans.isEmpty()) return emptyList()
    val outline = Skyline(width).apply { addAll(items) }
    val bottomLine = y(Staff.BOTTOM_LINE)
    val lowest = maxOf(outline.bottom(line.left, line.right) ?: bottomLine, bottomLine)
    val first = maxOf(lowest + LyricMetrics.GAP, bottomLine + LyricMetrics.BELOW_STAFF) +
        LyricMetrics.SIZE * TextMetrics.ASCENT
    val baselines = staff.verses.withIndex().associate { (i, verse) -> verse to first + i * LyricMetrics.LINE }
    val hits = here.map { syllable ->
        val baseline = baselines.getValue(syllable.lyric.verse)
        val at = line.left(syllable)
        val owner = syllable.ref
        val text = syllable.lyric.text
        items += TextItem(text, at, baseline, LyricMetrics.SIZE, TextAlign.LEFT, owner)
        if (syllable in staff.firsts) {
            val number = "${syllable.lyric.verse}."
            items += TextItem(number, at - LyricMetrics.NUMBER_GAP, baseline, LyricMetrics.SIZE, TextAlign.RIGHT, owner)
        }
        HitTarget(owner, TextMetrics.bounds(text, at, baseline, LyricMetrics.SIZE, TextAlign.LEFT))
    }
    for (span in spans) lyricSpan(span, line, baselines.getValue(span.from.lyric.verse))
    return hits
}

/**
 * Puts each of [lyrics], tap targets of syllables, in [hits] in reading order: after its note's or chord's (and any
 * marks read with it), in verse order.
 */
internal fun placeLyrics(hits: MutableList<HitTarget>, lyrics: List<HitTarget>) {
    for (lyric in lyrics) {
        val event = (lyric.ref as ElementRef.LyricRef).eventId
        val after = hits.indexOfLast { h ->
            when (val r = h.ref) {
                is ElementRef.NoteRef -> r.eventId == event
                is ElementRef.LyricRef -> r.eventId == event
                else -> false
            }
        }
        if (after < 0) hits += lyric else hits.add(after + 1, lyric)
    }
}

/** A line of music's [measures], where its music starts and ends, and where its notes and syllables are. */
private class LyricLine(private val measures: List<MeasureGeometry>) {
    val range = measures.first().index..measures.last().index
    val left = measures.first().contentLeft
    val right = measures.last().right

    fun x(note: NoteAt): Float = measures.first { it.index == note.measure }.xAt(note.offset)

    fun left(syllable: Syllable): Float = LyricMetrics.left(syllable.lyric, x(syllable.note))
}

/**
 * Draws [span] on [line], at [baseline]: a hyphen, or an extender, from its syllable, or from the line's start where
 * it runs on into it, to the next syllable, or the end of the last note held, or the line's end where it runs on.
 */
private fun StaffDrawer.lyricSpan(span: LyricSpan, line: LyricLine, baseline: Float) {
    val startsHere = span.from.note.measure in line.range
    val endsHere = span.to.measure in line.range
    val from = if (startsHere) line.left(span.from) + LyricMetrics.width(span.from.lyric.text) else line.left
    val next = span.next
    if (next != null) {
        val to = if (endsHere) LyricMetrics.left(next, line.x(span.to)) else line.right
        // Into a line, just before its first syllable, under the clef and key if need be.
        val start = if (startsHere) from else to - LyricMetrics.HYPHEN - 2 * LyricMetrics.HYPHEN_CLEARANCE
        hyphens(start, to, baseline, span.from.ref)
    } else {
        val to = if (endsHere) line.x(span.to) + Engraving.headWidth else line.right
        val start = from + if (startsHere) LyricMetrics.EXTENDER_GAP else 0f
        if (to > start) line(start, baseline, to, baseline, LyricMetrics.THICKNESS, span.from.ref)
    }
}

/**
 * Hyphens in the gap from [from] to [to] on [baseline]: one in the middle, or in a wide gap, several, evenly; none
 * where there's too little room, as engravers leave them out between syllables set close.
 */
private fun StaffDrawer.hyphens(from: Float, to: Float, baseline: Float, owner: ElementRef) {
    val gap = to - from
    if (gap < LyricMetrics.HYPHEN + 2 * LyricMetrics.HYPHEN_CLEARANCE - EPSILON) return
    val count = maxOf(1, (gap / LyricMetrics.HYPHEN_SPACING).toInt())
    val y = baseline - LyricMetrics.HYPHEN_RISE
    for (i in 0 until count) {
        val middle = from + gap * (2 * i + 1) / (2 * count)
        line(middle - LyricMetrics.HYPHEN / 2, y, middle + LyricMetrics.HYPHEN / 2, y, LyricMetrics.THICKNESS, owner)
    }
}

/** Allowance for rounding, so a hyphen placed in a gap exactly its size is drawn. */
private const val EPSILON = 0.001f
