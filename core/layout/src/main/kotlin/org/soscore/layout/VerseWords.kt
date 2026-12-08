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
                        unsung[j] = if (e is NoteEvent && e.lyric(verse) == null) unsung[j + 1] + 1 else 0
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
        val start = word(sung, i).first()
        val last = through(sung[i].measure)
        val words = StringBuilder()
        for (s in sung.subList(sung.indexOf(start), sung.size)) {
            if (s.measure > last && !s.lyric.syllabic.joinsPrevious) break
            if (words.isNotEmpty() && !s.lyric.syllabic.joinsPrevious) words.append(' ')
            words.append(s.lyric.text)
        }
        return Descriptions.text(words.toString())
    }

    /** The syllables of the word the [i]th of [sung] is in. */
    private fun word(sung: List<Sung>, i: Int): List<Sung> {
        var first = i
        while (first > 0 && sung[first].lyric.syllabic.joinsPrevious && sung[first - 1].lyric.syllabic.joinsNext) {
            first--
        }
        var last = i
        while (last < sung.lastIndex && sung[last].lyric.syllabic.joinsNext &&
            sung[last + 1].lyric.syllabic.joinsPrevious
        ) {
            last++
        }
        return sung.subList(first, last + 1)
    }
}
