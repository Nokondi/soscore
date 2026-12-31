package org.soscore.layout

import org.soscore.model.ChordDegree
import org.soscore.model.ChordKind
import org.soscore.model.ChordNote
import org.soscore.model.DegreeChange
import org.soscore.model.DirectionContent.ChordSymbol
import org.soscore.model.Pitch
import org.soscore.model.Step

/**
 * Chord symbols typed as they're written on lead sheets, with `b` and `#` for flat and sharp: "Bbm7b5/F", "G7#9",
 * "Cmaj7", "F#m(maj7)", "Dsus4", "Eadd9", "N.C.". The kinds are read in the abbreviations drawn ([ChordText]) and
 * the usual others ("min", "-", "M7", "Δ", "°", "ø", "aug", "+"); an alteration after the kind ("b5", "#9") alters
 * that note, "add9" adds one, "no3" leaves one out, and "/" and a letter is the bass. What's drawn is typed back by
 * [typed], so a chord symbol can be changed in its own words.
 */
object ChordTyping {
    /** What [read] made of some text. */
    sealed interface Read {
        /** A chord symbol. */
        data class Chord(val chord: ChordSymbol) : Read

        /** Nothing: the chord symbol is to go. */
        data object Empty : Read

        /** Text that isn't a chord symbol, with what was understood of it and what to try, in words. */
        data class Unreadable(val reason: String) : Read
    }

    fun read(text: String): Read {
        val t = text.trim()
        if (t.isEmpty()) return Read.Empty
        if (t.uppercase().filter { it.isLetter() } == "NC" && t.length <= NO_CHORD_LENGTH) {
            return Read.Chord(ChordSymbol(null, ChordKind.NONE))
        }
        val reader = Reader(t)
        val root = reader.note() ?: return Read.Unreadable(START)
        val kind = reader.kind()
        val degrees = mutableListOf<ChordDegree>()
        while (true) degrees += reader.degree() ?: break
        val bass = reader.bass()
        val chord = ChordSymbol(root, kind, degrees = degrees, bass = bass)
        val rest = t.substring(reader.at)
        if (rest.isEmpty()) return Read.Chord(chord)
        return Read.Unreadable("I can read ${ChordNames.of(chord)}, but not \"$rest\". Try ${typed(chord)}.")
    }

    /** [c] as it would be typed: "Bbm7b5/F", an inversion as its slash chord. */
    fun typed(c: ChordSymbol): String {
        val root = c.root ?: return "N.C."
        val kind = (if (c.kind == ChordKind.OTHER) c.text.orEmpty() else ChordText.KINDS.getValue(c.kind)).signs()
        val degrees = c.degrees.joinToString("") { d ->
            val sign = sign(d.alter)
            when (d.change) {
                DegreeChange.ALTER -> "$sign${d.value}"
                DegreeChange.ADD -> "add$sign${d.value}"
                DegreeChange.SUBTRACT -> "no${d.value}"
            }
        }
        val bass = (c.bass ?: ChordText.inversionBass(c, root))?.let { "/${note(it)}" }.orEmpty()
        return note(root) + kind + degrees + bass
    }

    private fun note(n: ChordNote) = n.step.name + sign(n.alter)

    private fun sign(alter: Int) = if (alter < 0) "b".repeat(-alter) else "#".repeat(alter)

    private fun String.signs() = replace('♭', 'b').replace('♯', '#')

    /** Reads [text] from its start, piece by piece; [at] is how far it's read. */
    private class Reader(private val text: String) {
        var at = 0

        private fun peek(n: Int = 0) = text.getOrNull(at + n)

        /** A letter and its sharps or flats. */
        fun note(): ChordNote? {
            val step = peek()?.uppercaseChar()?.let { c -> Step.entries.firstOrNull { it.name.single() == c } }
                ?: return null
            at++
            return ChordNote(step, alter())
        }

        /** Up to two sharps or two flats. */
        private fun alter(): Int {
            var alter = 0
            var sign = SIGNS[peek()]
            // Signs alike, and no more than two.
            while (sign != null && fits(alter, sign)) {
                alter += sign
                at++
                sign = SIGNS[peek()]
            }
            return alter
        }

        /** Whether [sign] can go after [alter]'s: alike, and no more than two. */
        private fun fits(alter: Int, sign: Int) =
            (alter == 0 || sign == alter.sign()) && alter * sign < Pitch.DOUBLE_SHARP

        private fun Int.sign() = if (this < 0) -1 else 1

        /** The longest kind written here, or major, written as nothing. */
        fun kind(): ChordKind {
            val (token, kind) = KIND_TOKENS.firstOrNull { (token, _) ->
                text.regionMatches(at, token, 0, token.length, ignoreCase = WORDS.any { token.startsWith(it) })
            } ?: return ChordKind.MAJOR
            at += token.length
            return kind
        }

        /** An added, altered or left-out note: "add9", "b5", "#11", "no3"; in brackets, or after "/" or ",". */
        fun degree(): ChordDegree? {
            val start = at
            while (peek() in SEPARATORS || (peek() == '/' && peek(1)?.isDigit() == true)) at++
            val change = change()
            val alter = if (change == DegreeChange.SUBTRACT) 0 else alter()
            val digits = text.drop(at).takeWhile { it.isDigit() }
            val value = digits.toIntOrNull()?.takeIf { it in DEGREES }
            if (value == null) {
                at = start
                return null
            }
            at += digits.length
            while (peek() == ')') at++
            val kind = change ?: if (alter != 0) DegreeChange.ALTER else DegreeChange.ADD
            return ChordDegree(value, alter, kind)
        }

        /** "add", "no" or "omit", before a degree; null if there's none. */
        private fun change(): DegreeChange? {
            val (word, change) = CHANGES.firstOrNull { (word, _) -> text.startsWith(word, at, ignoreCase = true) }
                ?: return null
            at += word.length
            return change
        }

        /** "/" and the bass note. */
        fun bass(): ChordNote? {
            if (peek() != '/') return null
            val start = at
            at++
            return note() ?: run {
                at = start
                null
            }
        }
    }

    private const val START = "A chord symbol starts with its root, a letter from A to G, as in C, Bbm7 or G/B."

    /** "N.C." and its ways of being written: "NC", "N.C", "n.c.". */
    private const val NO_CHORD_LENGTH = 4

    private val SIGNS = mapOf('b' to -1, '♭' to -1, '#' to 1, '♯' to 1)
    private val SEPARATORS = setOf('(', ',', ' ')
    private val DEGREES = 2..13
    private val CHANGES = listOf(
        "add" to DegreeChange.ADD,
        "omit" to DegreeChange.SUBTRACT,
        "no" to DegreeChange.SUBTRACT,
    )

    /** Kinds written in words, read whatever their case: "Maj7", "MIN", "Sus4". */
    private val WORDS = setOf("maj", "min", "dim", "aug", "sus", "add")

    /** Each way of writing each kind, longest first, so "m7b5" is read whole, not as "m7" and a flat five. */
    private val KIND_TOKENS: List<Pair<String, ChordKind>> = (
        ChordText.KINDS.filterKeys { it !in setOf(ChordKind.MAJOR, ChordKind.OTHER, ChordKind.NONE) }
            .flatMap { (kind, token) -> setOf(token, token.signs()).map { it to kind } } +
            listOf(
                "maj" to ChordKind.MAJOR, "M" to ChordKind.MAJOR,
                "min" to ChordKind.MINOR, "mi" to ChordKind.MINOR, "-" to ChordKind.MINOR,
                "aug" to ChordKind.AUGMENTED,
                "°" to ChordKind.DIMINISHED, "o" to ChordKind.DIMINISHED,
                "M7" to ChordKind.MAJOR_SEVENTH, "ma7" to ChordKind.MAJOR_SEVENTH, "Δ7" to ChordKind.MAJOR_SEVENTH,
                "Δ" to ChordKind.MAJOR_SEVENTH,
                "min7" to ChordKind.MINOR_SEVENTH, "mi7" to ChordKind.MINOR_SEVENTH, "-7" to ChordKind.MINOR_SEVENTH,
                "°7" to ChordKind.DIMINISHED_SEVENTH, "o7" to ChordKind.DIMINISHED_SEVENTH,
                "aug7" to ChordKind.AUGMENTED_SEVENTH,
                "ø" to ChordKind.HALF_DIMINISHED, "ø7" to ChordKind.HALF_DIMINISHED,
                "min7b5" to ChordKind.HALF_DIMINISHED, "-7b5" to ChordKind.HALF_DIMINISHED,
                "mmaj7" to ChordKind.MAJOR_MINOR, "mM7" to ChordKind.MAJOR_MINOR, "m(M7)" to ChordKind.MAJOR_MINOR,
                "minmaj7" to ChordKind.MAJOR_MINOR, "-maj7" to ChordKind.MAJOR_MINOR,
                "min6" to ChordKind.MINOR_SIXTH, "-6" to ChordKind.MINOR_SIXTH,
                "M9" to ChordKind.MAJOR_NINTH, "Δ9" to ChordKind.MAJOR_NINTH,
                "min9" to ChordKind.MINOR_NINTH, "-9" to ChordKind.MINOR_NINTH,
                "M11" to ChordKind.MAJOR_11TH, "min11" to ChordKind.MINOR_11TH, "-11" to ChordKind.MINOR_11TH,
                "M13" to ChordKind.MAJOR_13TH, "min13" to ChordKind.MINOR_13TH, "-13" to ChordKind.MINOR_13TH,
                "sus" to ChordKind.SUSPENDED_FOURTH,
            )
        ).sortedByDescending { it.first.length }
}
