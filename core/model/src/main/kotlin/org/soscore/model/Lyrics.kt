package org.soscore.model

/** Where a syllable falls in its word: the [WHOLE] word, or its [FIRST], a [MIDDLE] or its [LAST] syllable. */
enum class Syllabic {
    WHOLE,
    FIRST,
    MIDDLE,
    LAST,
    ;

    /** Whether the word goes on to the next syllable, joined to it by a hyphen. */
    val joinsNext: Boolean get() = this == FIRST || this == MIDDLE

    /** Whether it carries on a word from the syllable before. */
    val joinsPrevious: Boolean get() = this == MIDDLE || this == LAST

    companion object {
        /** The place in its word of a syllable that does or doesn't carry on from one before and go on to one after. */
        fun of(joinsPrevious: Boolean, joinsNext: Boolean): Syllabic = when {
            joinsPrevious && joinsNext -> MIDDLE
            joinsPrevious -> LAST
            joinsNext -> FIRST
            else -> WHOLE
        }
    }
}

/**
 * The syllable of verse [verse] (numbered from 1) sung to a note or chord: its [text], where it falls in its word
 * ([syllabic]), and whether it's [held] over the notes after it, up to the next with a lyric in its verse (a melisma,
 * drawn with an extender line). [name] is what a file calls its verse, such as "chorus", kept to be saved back.
 */
data class Lyric(
    val verse: Int,
    val text: String,
    val syllabic: Syllabic = Syllabic.WHOLE,
    val held: Boolean = false,
    val name: String? = null,
) {
    init {
        require(verse >= 1) { "verses are numbered from 1" }
        require(text.isNotEmpty()) { "a lyric has text" }
    }
}
