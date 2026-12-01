package org.soscore.musicxml

import org.soscore.model.Score

/** A score read from MusicXML, with anything that couldn't be kept. */
data class ImportResult(val score: Score, val warnings: List<ImportWarning>)

/**
 * Something in the file that soscore can't show or keep yet, and where it was.
 * [message] is plain words for the user, e.g. "Slurs were left out: Flute, measures 3, 5 and 7."
 */
data class ImportWarning(
    /** What was lost, as the start of a sentence, e.g. "Slurs were left out". */
    val what: String,
    /** The parts it was in, by name, in score order. */
    val parts: List<String>,
    /** The measures it was in, by the numbers printed in the file, in order. */
    val measures: List<String>,
) {
    val message: String
        get() {
            val where = listOfNotNull(
                parts.takeIf { it.isNotEmpty() }?.let(::joinWords),
                measures.takeIf { it.isNotEmpty() }?.let {
                    (if (it.size == 1) "measure " else "measures ") +
                        joinWords(it)
                },
            )
            return if (where.isEmpty()) "$what." else "$what: ${where.joinToString(", ")}."
        }

    private fun joinWords(items: List<String>): String {
        val shown = items.take(MAX_LISTED)
        val more = items.size - shown.size
        val words = if (more > 0) shown + "$more more" else shown
        return if (words.size == 1) words[0] else words.dropLast(1).joinToString(", ") + " and " + words.last()
    }

    private companion object {
        const val MAX_LISTED = 5
    }
}

/** Collects warnings while reading, one per kind of lost content. */
internal class WarningCollector {
    private class Places {
        val parts = LinkedHashSet<String>()
        val measures = LinkedHashSet<String>()
    }

    private val byWhat = LinkedHashMap<String, Places>()

    fun add(what: String, part: String? = null, measure: String? = null) {
        val places = byWhat.getOrPut(what) { Places() }
        part?.takeIf { it.isNotBlank() }?.let(places.parts::add)
        measure?.let(places.measures::add)
    }

    fun toList(): List<ImportWarning> = byWhat.map { (what, p) ->
        ImportWarning(what, p.parts.toList(), p.measures.toList())
    }
}
