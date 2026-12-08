package org.soscore.musicxml

import org.soscore.model.Lyric
import org.soscore.model.Syllabic

/** [l] as a `<lyric>`: its verse, where it falls in its word, its text, and its extender if it's held. */
internal fun Xml.lyric(l: Lyric) = tag("lyric", "number" to "${l.verse}", "name" to l.name) {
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
