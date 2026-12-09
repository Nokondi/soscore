package org.soscore.musicxml

import org.soscore.model.Lyric
import org.soscore.model.NoteEvent
import org.soscore.model.Part
import org.soscore.model.Syllabic

/**
 * Reads one part's `<lyric>`s, note by note, numbering its verses: a verse numbered in the file keeps its number,
 * wherever in the part it's first met; one named instead ("verse1", "chorus") is numbered once the part is read
 * ([applied]), after the highest number the part's verses have, in the order they're first met.
 */
internal class LyricReading(private val part: PartReader) {
    /** The verse numbers the file gives. */
    private val numbered = HashSet<Int>()

    /** A number for each named verse while the part is read, standing in for the one [applied] gives it. */
    private val named = LinkedHashMap<String, Int>()

    /** The lyrics of note [n], one in a verse, in verse order; none on a [rest], which can't have them. */
    fun of(n: XmlNode, rest: Boolean): List<Lyric> {
        val lyrics = n.children("lyric").mapNotNull(::lyric)
        if (rest && lyrics.isNotEmpty()) part.warn(ON_RESTS)
        return if (rest) emptyList() else lyrics.distinctBy { it.verse }.sortedBy { it.verse }
    }

    /**
     * The verses whose extender stops on note [n]: a `<lyric>` there with no text and `<extend type="stop"/>`, the
     * last note a syllable before it is held over. None on a rest, which ends a held syllable anyway.
     */
    fun extenderEnds(n: XmlNode, rest: Boolean): Set<Int> = if (rest) {
        emptySet()
    } else {
        n.children("lyric")
            .filter { l -> l.children("text").none { it.words.isNotEmpty() } }
            .filter { l -> l.children("extend").any { it.attr("type") == "stop" } }
            .map { verse(it.attr("number") ?: "1") }
            .toSet()
    }

    /** Warns that grace note [n]'s lyrics were left out, if it has any. */
    fun leaveOut(n: XmlNode) {
        if (n.children("lyric").any { it.has("text") }) part.warn(ON_GRACES)
    }

    /**
     * The lyric [l] stands for, or null if it has no text: an extender's continuation or end on a later note, or
     * humming or laughing (left out, with a warning). Syllables joined by an elision are kept as one, with a space.
     */
    private fun lyric(l: XmlNode): Lyric? {
        if (l.has("humming") || l.has("laughing")) part.warn(HUMMING)
        val texts = l.children("text").map { it.words }
        if (texts.none { it.isNotEmpty() }) return null
        if (l.has("elision")) part.warn(ELISION)
        if (l.attr("placement") == "above") part.warn(ABOVE)
        val syllabics = l.children("syllabic").map { it.text }
        val syllabic = Syllabic.of(
            joinsPrevious = syllabics.firstOrNull() in setOf("middle", "end"),
            joinsNext = syllabics.lastOrNull() in setOf("begin", "middle"),
        )
        val held = l.children("extend").any { (it.attr("type") ?: "start") == "start" }
        return Lyric(verse(l.attr("number") ?: "1"), texts.joinToString(" "), syllabic, held, l.attr("name"))
    }

    private fun verse(number: String): Int {
        number.toIntOrNull()?.takeIf { it in 1 until STAND_IN }?.let {
            numbered += it
            return it
        }
        return named.getOrPut(number) { STAND_IN + named.size }
    }

    /**
     * [p], read, with its named verses numbered: after the highest number its numbered verses have, in the order
     * they're first met, so a verse named before one numbered doesn't take its number.
     */
    fun applied(p: Part): Part {
        if (named.isEmpty()) return p
        val after = numbered.maxOrNull() ?: 0
        val numbers = named.values.withIndex().associate { (i, standIn) -> standIn to after + 1 + i }
        return p.copy(
            measures = p.measures.map { m ->
                m.copy(
                    staves = m.staves.map { s ->
                        s.copy(
                            events = s.events.map { e ->
                                if (e is NoteEvent && (e.lyrics.isNotEmpty() || e.extenderEnds.isNotEmpty())) {
                                    e.copy(
                                        lyrics = e.lyrics.map { l -> l.copy(verse = numbers[l.verse] ?: l.verse) },
                                        extenderEnds = e.extenderEnds.map { numbers[it] ?: it }.toSet(),
                                    )
                                } else {
                                    e
                                }
                            },
                        )
                    },
                )
            },
        )
    }

    companion object {
        const val ON_RESTS = "Lyrics on rests were left out"
        const val ON_GRACES = "Lyrics on grace notes were left out"
        const val HUMMING = "Humming and laughing marks in lyrics were left out"
        const val ELISION = "Syllables sung to one note (an elision) were shown as words with a space between them"
        const val ABOVE = "Lyrics above the staff were put below it"

        /** Named verses are numbered from here while the part is read: beyond any verse number a file gives. */
        private const val STAND_IN = 1_000_000
    }
}
