package org.soscore.app.editor

import org.soscore.editing.Edit
import org.soscore.editing.InputCursor
import org.soscore.model.Arpeggio
import org.soscore.model.Articulation
import org.soscore.model.Glide

/**
 * What a tap on a staff in Add mode, or Enter at the input cursor, places in place of a note or rest: a sign chosen
 * from one of the palette's panels, or a triplet. Like a note length, it stays chosen, so a dynamic or a staccato can
 * be placed again and again, until a note length, Rests, the same item again, or Escape goes back to notes; a triplet,
 * which the notes entered next fill, goes back to notes once it's placed. [name] is how the status line and screen
 * readers say it ("piano"); [kind] is the panel it's from, whose button shows it's chosen.
 */
sealed class Armed(val name: String, val kind: SignKind?) {
    /** A clef, key, time signature, barline, ending, dynamic, text or tempo mark, which [make] makes at a cursor. */
    class Sign(name: String, kind: SignKind, val make: (InputCursor?) -> Edit) : Armed(name, kind)

    /** An articulation, put on the note placed on, or taken off it. */
    class Mark(name: String, val mark: Articulation) : Armed(name, SignKind.ARTICULATIONS)

    /** An arpeggio, put on the chord placed on, or taken off it. */
    class Roll(name: String, val arpeggio: Arpeggio) : Armed(name, SignKind.ARPEGGIOS)

    /** A glissando or slide, put on the note placed on, going on to the next, or taken off it. */
    class Line(name: String, val glide: Glide) : Armed(name, SignKind.ARPEGGIOS)

    /** A hairpin, a [crescendo] or a diminuendo: placed once where it starts, and again where it ends. */
    class Hairpin(name: String, val crescendo: Boolean) : Armed(name, SignKind.DYNAMICS)

    /** A tuplet of [actual] notes, in the time of the note length chosen. */
    class Tuplet(name: String, val actual: Int) : Armed(name, null)

    /** Whether [other] is the same item, so choosing it again goes back to notes. */
    fun same(other: Armed?): Boolean = other != null && other::class == this::class && other.name == name &&
        other.kind == kind

    companion object {
        /** What choosing [choice] from [kind]'s panel arms, in Add mode; null for "Other…", which asks first. */
        fun of(kind: SignKind, choice: SignChoice): Armed? {
            val name = choice.spoken.lowercaseUnlessProper()
            val make = choice.make
            return when {
                choice.mark != null -> Mark(name, choice.mark)
                choice.arpeggio != null -> Roll(name, choice.arpeggio)
                choice.glide != null -> Line(name, choice.glide)
                choice.hairpin != null -> Hairpin(name, choice.hairpin)
                make != null -> Sign(name, kind, make)
                else -> null
            }
        }

        /** "Treble clef" said mid-sentence; key names ("A major or F sharp minor") keep their capitals. */
        private fun String.lowercaseUnlessProper(): String =
            if (length > 1 && this[1].isLowerCase()) replaceFirstChar { it.lowercase() } else this
    }
}

/** What the status line says when [armed] is chosen: what it is, and how to place it. */
internal fun armedStatus(armed: Armed): String {
    val what = armed.name.replaceFirstChar { it.uppercase() }
    return when (armed) {
        is Armed.Mark -> "$what chosen. Tap a note to put a ${armed.name} on it, or press Enter at the cursor."

        is Armed.Roll -> "$what chosen. Tap a chord to put an ${armed.name} on it, or press Enter at the cursor."

        is Armed.Line ->
            "$what chosen. Tap a note to put a ${armed.name} on it, to the next, or press Enter at the cursor."

        is Armed.Hairpin -> "$what chosen. Tap where it starts, then where it ends, or press Enter at each."

        else -> "$what chosen. Tap the score to place it there, or press Enter to place it at the cursor."
    }
}
