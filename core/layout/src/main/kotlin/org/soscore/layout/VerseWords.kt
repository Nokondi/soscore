package org.soscore.layout

import org.soscore.model.ElementId
import org.soscore.model.Lyric
import org.soscore.model.NoteEvent
import org.soscore.model.Score

/**
 * The words sung on each staff of a [Score], verse by verse, so a syllable is spoken with its word, as a listener
 * hears it ("ri, in Gloria"), and a verse can be read back as words, for proof-reading.
 */
class VerseWords internal constructor(score: Score) {
    /** [lyric], sung to [event] in measure [measure] of its part, and held over [held] notes after it. */
    private class Sung(val event: NoteEvent, val measure: Int, val lyric: Lyric, val held: Int)

    /** Each syllable's verse on its staff, in order, and where it is in it, by its note and verse. */
    private val places = HashMap<Pair<ElementId, Int>, Pair<List<Sung>, Int>>()

    init {
        for (part in score.parts) {
            for (staff in 0 until part.staves) {
                val events = part.measures.flatMapIndexed { m, measure ->
                    measure.staves.getOrNull(staff)?.events.orEmpty().map { m to it }
                }
                val verses = events.flatMap { (_, e) -> (e as? NoteEvent)?.lyrics.orEmpty().map { it.verse } }.toSet()
                for (verse in verses) {
                    // How many notes with nothing sung to them in this verse run on from each event.
                    val unsung = IntArray(events.size + 1)
                    for (j in events.indices.reversed()) {
                        val e = events[j].second
                        unsung[j] = when {
                            e !is NoteEvent || e.lyric(verse) != null -> 0

                            // A held syllable's extender stops on it: the last note held.
                            verse in e.extenderEnds -> 1

                            else -> unsung[j + 1] + 1
                        }
                    }
                    val sung = events.withIndex().mapNotNull { (i, pair) ->
                        val (m, e) = pair
                        val lyric = (e as? NoteEvent)?.lyric(verse) ?: return@mapNotNull null
                        Sung(e, m, lyric, if (lyric.held) unsung[i + 1] else 0)
                    }
                    sung.forEachIndexed { i, s -> places[s.event.id to verse] = sung to i }
                }
            }
        }
    }

    /**
     * The syllable [ref], as it's spoken, then [where] its note is: "lyric, ri, in Gloria, verse 1, beat 2, measure 3",
     * "lyric, and, verse 2, …", with ", held over 3 notes" where it's held. Its text is marked as words
     * ([Descriptions.text]).
     */
    fun describe(ref: ElementRef.LyricRef, where: (ElementId) -> String?): String? {
        val (sung, i) = places[ref.eventId to ref.verse] ?: return null
        val lyric = sung[i].lyric
        val word = word(sung, i)
        val text = Descriptions.text(lyric.text)
        val inWord = if (word.size > 1) ", in ${Descriptions.text(word.joinToString("") { it.lyric.text })}" else ""
        val held = sung[i].held
        val holding = when (held) {
            0 -> ""
            1 -> ", held over 1 note"
            else -> ", held over $held notes"
        }
        return "lyric, $text$inWord, verse ${ref.verse}$holding, ${where(ref.eventId) ?: return null}"
    }

    /**
     * Verse [verse] as words, from the word sung to [eventId] to the end of the measure [through] gives the line of
     * music it's on: "Gloria in excelsis Deo", without the breaks between syllables. Null if nothing is sung to it in
     * that verse.
     */
    fun read(eventId: ElementId, verse: Int, through: (Int) -> Int): String? {
        val (sung, i) = places[eventId to verse] ?: return null
        val last = through(sung[i].measure)
        val words = StringBuilder()
        for (j in wordStart(sung, i) until sung.size) {
            val joined = joinsBefore(sung, j)
            // Past the line, only to finish the word it ends with.
            if (sung[j].measure > last && !joined) break
            if (words.isNotEmpty() && !joined) words.append(' ')
            words.append(sung[j].lyric.text)
        }
        return Descriptions.text(words.toString())
    }

    /** The syllables of the word the [i]th of [sung] is in. */
    private fun word(sung: List<Sung>, i: Int): List<Sung> {
        var last = i
        while (last < sung.lastIndex && joinsBefore(sung, last + 1)) last++
        return sung.subList(wordStart(sung, i), last + 1)
    }

    /** Where the word the [i]th of [sung] is in starts. */
    private fun wordStart(sung: List<Sung>, i: Int): Int {
        var first = i
        while (joinsBefore(sung, first)) first--
        return first
    }

    /**
     * Whether the [j]th of [sung] carries on the word of the syllable before it: only where both say so, the one
     * before going on and this one carrying on, as the lyrics are drawn with a hyphen between them.
     */
    private fun joinsBefore(sung: List<Sung>, j: Int): Boolean =
        j > 0 && sung[j].lyric.syllabic.joinsPrevious && sung[j - 1].lyric.syllabic.joinsNext
}
