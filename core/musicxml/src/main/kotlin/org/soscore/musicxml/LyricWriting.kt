package org.soscore.musicxml

import org.soscore.model.Lyric
import org.soscore.model.NoteEvent
import org.soscore.model.Syllabic

/**
 * [event]'s lyrics, verse by verse: each syllable, and where a held syllable's extender stops on it, a `<lyric>` with
 * only `<extend type="stop"/>`.
 */
internal fun Xml.lyrics(event: NoteEvent) {
    val verses = (event.lyrics.map { it.verse } + event.extenderEnds).toSortedSet()
    for (verse in verses) {
        val l = event.lyric(verse)
        if (l != null) lyric(l) else tag("lyric", "number" to "$verse") { tag("extend", "type" to "stop") }
    }
}

/** [l] as a `<lyric>`: its verse, where it falls in its word, its text, and its extender if it's held. */
private fun Xml.lyric(l: Lyric) = tag("lyric", "number" to "${l.verse}", "name" to l.name) {
    text("syllabic", SYLLABICS.getValue(l.syllabic))
    words("text", l.text)
    if (l.held) tag("extend")
}

private val SYLLABICS = mapOf(
    Syllabic.WHOLE to "single",
    Syllabic.FIRST to "begin",
    Syllabic.MIDDLE to "middle",
    Syllabic.LAST to "end",
)
