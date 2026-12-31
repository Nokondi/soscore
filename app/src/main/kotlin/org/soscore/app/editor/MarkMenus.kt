package org.soscore.app.editor

import org.soscore.editing.Edit
import org.soscore.editing.HairpinEdits
import org.soscore.editing.MarkEdits
import org.soscore.editing.PedalEdits
import org.soscore.layout.AttributeKind
import org.soscore.layout.ElementRef
import org.soscore.model.DirectionContent
import org.soscore.model.ElementId
import org.soscore.model.Score

/** The menu item that opens the Dynamics panel, to change the selected dynamic. */
internal const val CHANGE_DYNAMIC = "Change dynamic…"

/** The menu item that opens the text dialog, filled with the selected text mark's text, to change it. */
internal const val CHANGE_TEXT = "Change text…"

/**
 * A menu item, [label], that opens the sign panel [kind], whose choice replaces the selected mark; or, given the
 * mark's [values], [kind]'s dialog filled with them.
 */
internal class MarkChange(val label: String, val kind: SignKind, val values: List<String>? = null)

/**
 * A mark's context menu: [change], opening the panel that replaces it, if it has one; [edits] to it, such as a
 * hairpin's or pedal's length; then removing it, disabled where it can't be ([removable]: a score's first clef, say).
 */
internal class MarkMenu(val change: MarkChange?, val edits: List<Edit>, val removable: Boolean)

/**
 * The menu of [ref] if it's a mark: a clef, key or time change, a barline, a dynamic, text or tempo mark, a hairpin,
 * a pedal or an ending. Null for anything else.
 */
internal fun markMenu(score: Score, ref: ElementRef): MarkMenu? {
    if (!MarkEdits.isMark(ref)) return null
    val lengths = HairpinEdits.available(score, setOf(ref)) + PedalEdits.available(score, setOf(ref))
    val change = changeOf(score, ref)
    // An ending has nothing to change from here, nor a chord symbol from a panel (its menu opens its field instead),
    // but its menu still removes it and plays from it.
    val plain = ref is ElementRef.EndingRef || ref is ElementRef.DirectionRef
    if (change == null && lengths.isEmpty() && !plain) return null
    return MarkMenu(change, lengths, MarkEdits.available(score, setOf(ref)).isNotEmpty())
}

private fun changeOf(score: Score, ref: ElementRef): MarkChange? = when (ref) {
    is ElementRef.AttributeRef -> when (ref.kind) {
        AttributeKind.CLEF -> MarkChange("Change clef…", SignKind.CLEF)
        AttributeKind.KEY -> MarkChange("Change key signature…", SignKind.KEY)
        AttributeKind.TIME -> MarkChange("Change time signature…", SignKind.TIME)
    }

    is ElementRef.BarlineRef -> MarkChange("Change barline…", SignKind.BARLINE)

    is ElementRef.DirectionRef -> when (val content = contentOf(score, ref.directionId)) {
        is DirectionContent.Dynamic -> MarkChange(CHANGE_DYNAMIC, SignKind.DYNAMICS)
        is DirectionContent.Text -> MarkChange(CHANGE_TEXT, SignKind.TEXT, listOf(content.text))
        is DirectionContent.Tempo -> MarkChange("Change tempo…", SignKind.TEMPO)
        is DirectionContent.Hairpin, is DirectionContent.Pedal, is DirectionContent.ChordSymbol, null -> null
    }

    else -> null
}

private fun contentOf(score: Score, id: ElementId): DirectionContent? = score.parts.asSequence()
    .flatMap { it.measures }
    .flatMap { it.directions }
    .firstOrNull { it.id == id }
    ?.content
