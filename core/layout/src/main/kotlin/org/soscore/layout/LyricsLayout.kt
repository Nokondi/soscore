package org.soscore.layout

import org.soscore.model.Event
import org.soscore.model.Lyric
import org.soscore.model.NoteEvent
import org.soscore.model.RestEvent

/** Sizes and gaps for lyrics, in staff spaces. */
internal object LyricMetrics {
    /** The text's size, and from one verse's baseline to the next. */
    const val SIZE = 1.8f
    const val LINE = 2.4f

    /** The least distance from the staff's bottom line to the first verse's text, and its gap below what's above. */
    const val BELOW_STAFF = 1.5f
    const val GAP = 0.8f

    /** The least room after a word, and after a syllable joined to the next by a hyphen. */
    const val WORD_GAP = 0.8f
    const val HYPHEN_ROOM = 1.6f

    /** A hyphen: its length, how far above the baseline it is, and in a wide gap, one about every this far. */
    const val HYPHEN = 0.6f
    const val HYPHEN_RISE = 0.45f
    const val HYPHEN_SPACING = 6f

    /** The least room either side of a hyphen: in a narrower gap, none is drawn, as engravers do. */
    const val HYPHEN_CLEARANCE = 0.15f

    /** The thickness of hyphens and extenders; the gap between a syllable and its extender. */
    const val THICKNESS = 0.12f
    const val EXTENDER_GAP = 0.25f

    /** The gap between a verse number and the verse's first syllable. */
    const val NUMBER_GAP = 0.5f

    fun width(text: String): Float = TextMetrics.width(text, SIZE)

    /**
     * Where [lyric]'s text starts, sung to a note at [x]: centred under the notehead, or starting at it where it's
     * held over the notes after it, as Gould sets them.
     */
    fun left(lyric: Lyric, x: Float): Float = if (lyric.held) x else x + Engraving.headWidth / 2 - width(lyric.text) / 2

    /** How far [lyrics], sung to a note at 0, reach left of it. */
    fun leftOf(lyrics: List<Lyric>): Float = lyrics.maxOfOrNull { -left(it, 0f) }?.coerceAtLeast(0f) ?: 0f

    /** How far [lyrics], sung to a note at 0, and the room after each (for a hyphen, or between words) reach right. */
    fun rightOf(lyrics: List<Lyric>): Float = lyrics.maxOfOrNull {
        left(it, 0f) + width(it.text) + if (it.syllabic.joinsNext) HYPHEN_ROOM else WORD_GAP
    } ?: 0f
}

/** A note on a staff: in measure [measure], [offset] ticks in. */
internal class NoteAt(val measure: Int, val offset: Int, val event: NoteEvent)

/** [lyric], sung to [note]. */
internal class Syllable(val note: NoteAt, val lyric: Lyric) {
    val ref: ElementRef.LyricRef get() = ElementRef.LyricRef(note.event.id, lyric.verse)
}

/**
 * A line from syllable [from]: a hyphen to [next], the next syllable of its word, sung to [to]; or, without [next], an
 * extender to the end of [to], the last note it's held over.
 */
internal class LyricSpan(val from: Syllable, val to: NoteAt, val next: Lyric? = null) {
    val hyphen: Boolean get() = next != null

    /** What the drawing of a line of music it runs into or out of depends on. */
    val key: List<Any> get() = listOf(from.note.event.id, from.lyric.verse, to.event.id, hyphen)
}

/**
 * One staff's lyrics: the [verses] it has, in order, each drawn on its own line under the staff; every [syllables],
 * in order; the hyphens and extenders between them ([spans]); and the [firsts] of each verse, which a verse number
 * goes before where there's more than one, unless its text starts with one already.
 */
internal class StaffLyrics(
    val verses: List<Int>,
    val syllables: List<Syllable>,
    val spans: List<LyricSpan>,
    val firsts: Set<Syllable>,
) {
    /** The spans on the line of measures [range]: those starting, ending or running through it. */
    fun spans(range: IntRange): List<LyricSpan> =
        spans.filter { it.from.note.measure <= range.last && it.to.measure >= range.first }

    /**
     * What the drawing of the line of measures [range] depends on, beyond its own measures: the hyphens and extenders
     * running into or out of it, not those elsewhere, so an edit redraws only the lines it reaches.
     */
    fun key(range: IntRange): List<Any> = listOf(
        verses,
        spans(range).filter { it.from.note.measure < range.first || it.to.measure > range.last }.map { it.key },
        firsts.filter { it.note.measure in range }.map { it.note.event.id to it.lyric.verse },
    )

    companion object {
        val NONE = StaffLyrics(emptyList(), emptyList(), emptyList(), emptySet())
    }
}

/**
 * Staff [s]'s lyrics in [plan]. A syllable joined to the next of its word has a hyphen to it; one held over the notes
 * after it has an extender to the last of them before the next note with a syllable in its verse, or a rest, or to a
 * note its extender stops on ([NoteEvent.extenderEnds]).
 */
internal fun staffLyrics(plan: LayoutPlan, s: Int): StaffLyrics {
    val staffInPart = plan.staves[s].staffInPart
    val events = plan.staves[s].part.measures.flatMapIndexed { m, measure ->
        var t = 0
        measure.staves.getOrNull(staffInPart)?.events.orEmpty().map { e ->
            Triple(m, t, e).also { t += e.duration.ticks }
        }
    }
    val verses = events.flatMap { (_, _, e) ->
        (e as? NoteEvent)?.lyrics.orEmpty().map { it.verse }
    }.distinct().sorted()
    if (verses.isEmpty()) return StaffLyrics.NONE
    val scans = verses.map { verse -> VerseScan(verse).apply { events.forEach { (m, t, e) -> next(m, t, e) } } }
    val syllables = scans.flatMap { it.syllables }
        .sortedWith(compareBy({ it.note.measure }, { it.note.offset }, { it.lyric.verse }))
    // A file may number its verses in their text already ("1. Glo"), and then gets no second number.
    val numbered = scans.mapNotNull { it.syllables.firstOrNull() }.filterNot { it.lyric.text.first().isDigit() }
    return StaffLyrics(
        verses,
        syllables,
        scans.flatMap { it.spans() },
        if (verses.size >
            1
        ) {
            numbered.toSet()
        } else {
            emptySet()
        },
    )
}

/** One verse's syllables, and its hyphens and extenders, found event by event along its staff. */
private class VerseScan(private val verse: Int) {
    val syllables = mutableListOf<Syllable>()
    private val spans = mutableListOf<LyricSpan>()

    /** The last syllable, and while it's held, the last note it's held over. */
    private var open: Syllable? = null
    private var holding = false
    private var heldTo: NoteAt? = null

    /** Takes in event [e] of measure [m], [t] ticks in. */
    fun next(m: Int, t: Int, e: Event) {
        val note = (e as? NoteEvent)?.let { NoteAt(m, t, it) }
        val lyric = note?.event?.lyric(verse)
        when {
            note != null && lyric != null -> sung(Syllable(note, lyric))

            note != null -> if (holding) {
                heldTo = note
                // The file says the extender stops here.
                if (verse in note.event.extenderEnds) endExtender()
            }

            e is RestEvent -> endExtender()
        }
    }

    private fun sung(syllable: Syllable) {
        endExtender()
        open?.takeIf { it.lyric.syllabic.joinsNext }?.let { spans += LyricSpan(it, syllable.note, syllable.lyric) }
        syllables += syllable
        open = syllable
        heldTo = null
        holding = syllable.lyric.held
    }

    private fun endExtender() {
        val from = open
        val to = heldTo
        if (holding && from != null && to != null) spans += LyricSpan(from, to)
        holding = false
    }

    /** Its hyphens and extenders, once every event is taken in. */
    fun spans(): List<LyricSpan> {
        endExtender()
        return spans
    }
}
