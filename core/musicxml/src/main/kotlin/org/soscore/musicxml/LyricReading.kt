package org.soscore.musicxml

import org.soscore.model.Lyric
import org.soscore.model.Syllabic

/**
 * Reads one part's `<lyric>`s, note by note, numbering its verses: a verse numbered in the file keeps its number; one
 * named instead ("verse1", "chorus") takes the next number free, the first time it's met, and keeps it.
 */
internal class LyricReading(private val part: PartReader) {
    /** Each verse's number, by what the file calls it. */
    private val verses = HashMap<String, Int>()

    /** The lyrics of note [n], one in a verse, in verse order; none on a [rest], which can't have them. */
    fun of(n: XmlNode, rest: Boolean): List<Lyric> {
        val lyrics = n.children("lyric").mapNotNull(::lyric)
        if (rest && lyrics.isNotEmpty()) part.warn(ON_RESTS)
        return if (rest) emptyList() else lyrics.distinctBy { it.verse }.sortedBy { it.verse }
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

    private fun verse(number: String): Int = verses.getOrPut(number) {
        number.toIntOrNull()?.takeIf { it >= 1 && it !in verses.values }
            ?: ((verses.values.maxOrNull() ?: 0) + 1)
    }

    companion object {
        const val ON_RESTS = "Lyrics on rests were left out"
        const val ON_GRACES = "Lyrics on grace notes were left out"
        const val HUMMING = "Humming and laughing marks in lyrics were left out"
        const val ELISION = "Syllables sung to one note (an elision) were shown as words with a space between them"
        const val ABOVE = "Lyrics above the staff were put below it"
    }
}
