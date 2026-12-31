package org.soscore.app.editor

import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.StateFlow
import org.soscore.editing.ChordEdits
import org.soscore.editing.Clip
import org.soscore.editing.Clipboard
import org.soscore.editing.Cursors
import org.soscore.editing.Edit
import org.soscore.editing.Edits
import org.soscore.editing.LengthEdits
import org.soscore.editing.LyricEdits
import org.soscore.editing.MarkEdits
import org.soscore.editing.MeasureEdits
import org.soscore.editing.MoveEdits
import org.soscore.editing.NoteEdits
import org.soscore.editing.Ranges
import org.soscore.editing.SlurEdits
import org.soscore.editing.TupletEdits
import org.soscore.layout.ElementRef
import org.soscore.model.Event
import org.soscore.model.NoteEvent
import org.soscore.model.RestEvent
import org.soscore.model.Score
import org.soscore.render.Ghost
import org.soscore.render.ScoreTap
import org.soscore.render.SymbolDragging

/** The menu item and action that open the articulations panel. */
internal const val ARTICULATIONS = "Articulations…"
internal const val ARPEGGIOS = "Arpeggios and glissandos…"
internal const val GRACES = "Grace notes…"

/** The menu items and actions that open the chord symbols field. */
internal const val ADD_CHORD = "Add chord symbol"

/** The menu item and inspector button that open the lyrics field. */
internal const val ADD_LYRICS = "Add lyrics"
internal const val CHANGE_CHORD = "Change chord symbol"

/** Whether [ref], not a range, has a context menu: a note, a rest, a syllable, or a mark ([markMenu]). */
private fun hasMenu(score: Score, ref: ElementRef): Boolean =
    Edits.selectedEvent(score, setOf(ref)) != null || ref is ElementRef.LyricRef || markMenu(score, ref) != null

/** The context menu of [ref], open at ([x], [y]) on the score view, in pixels. */
data class ContextMenu(val ref: ElementRef, val x: Float, val y: Float)

/** One item of the context menu: its [label], whether it can be used, and what it does. */
class MenuItem(val label: String, val enabled: Boolean, val run: () -> Unit)

/**
 * The context menu of a note, rest, mark ([markMenu]) or range in Edit mode, and the clipboard: opened by a
 * long press, a screen reader's long click, `Shift+F10` or the menu key. Copy and paste work on one note or rest for
 * now.
 */
class Menus internal constructor(
    private val state: StateFlow<EditorUiState>,
    private val setState: ((EditorUiState) -> EditorUiState) -> Unit,
    private val select: (ElementRef) -> Unit,
    private val editing: EditorViewModel.Editing,
    private val ranges: RangeSelection,
    private val play: (PlayStart) -> Unit = {},
    /** Opens a sign panel (articulations, dynamics), for the selection. */
    private val signs: (SignKind) -> Unit = {},
    /** Opens a sign's dialog filled with the selected mark's values, to change it. */
    private val change: (SignKind, List<String>) -> Unit = { _, _ -> },
    /** Reads the selection's verse ([VerseReading]). */
    private val readVerse: () -> Unit = {},
    /** Opens the lyrics field under a note or syllable ([LyricsEntering]). */
    private val enterLyrics: (ElementRef) -> Unit = {},
    /** Opens the chord symbols field at a note, rest or chord symbol ([ChordsEntering]). */
    private val enterChords: (ElementRef) -> Unit = {},
) {
    private var copied: Event? = null
    private var copiedMeasures: Clip? = null

    /** What was selected before the menu was opened on a symbol, for "Select from there to here". */
    private var before: Set<ElementRef> = emptySet()

    /** Opens the menu of what [tap] hit, selecting it, in Edit mode. */
    fun openAt(tap: ScoreTap) {
        val ref = tap.hit?.ref ?: return
        if (ref is ElementRef.RangeRef) {
            setState { it.copy(menu = ContextMenu(ref, tap.screen.x, tap.screen.y)) }
            return
        }
        if (state.value.mode != EditMode.EDIT || !hasMenu(state.value.score, ref)) return
        before = state.value.selection
        select(ref)
        setState { it.copy(menu = ContextMenu(ref, tap.screen.x, tap.screen.y)) }
    }

    /** Opens the menu of the selection, at ([x], [y]) on the view, from the keyboard. */
    fun openForSelection(x: Float, y: Float) {
        val ref = state.value.selection.firstOrNull()
        val range = ref is ElementRef.RangeRef
        before = emptySet()
        if (ref == null || (!range && !hasMenu(state.value.score, ref))) {
            setState { it.copy(status = "Select a note, rest or hairpin first, then open its menu.") }
            return
        }
        setState { it.copy(menu = ContextMenu(ref, x, y)) }
    }

    fun close() = setState { it.copy(menu = null) }

    /** Swaps the selected note or rest with the next one, or the previous. */
    fun swap(next: Boolean) = editing.edit(if (next) MoveEdits.swapNext else MoveEdits.swapPrevious)

    fun copy() {
        val clip = Clipboard.copy(state.value.score, state.value.selection)
        if (clip != null) {
            copiedMeasures = clip
            copied = null
            val words = if (clip.measures == 1) "1 measure" else "${clip.measures} measures"
            setState { it.copy(canPaste = true, status = "Copied $words") }
            return
        }
        val event = Edits.selectedEvent(state.value.score, state.value.selection)
        if (event == null) {
            setState { it.copy(status = LengthEdits.SELECT_A_NOTE_OR_REST) }
            return
        }
        copied = event
        copiedMeasures = null
        setState { it.copy(canPaste = true, status = "Copied ${kindOf(event)}") }
    }

    /** Copies the selected note or rest, then turns a note into a rest. */
    fun cut() {
        if (state.value.selection.firstOrNull() is ElementRef.RangeRef) {
            copy()
            editing.edit(MeasureEdits.clear)
            return
        }
        val event = Edits.selectedEvent(state.value.score, state.value.selection) ?: return copy()
        copy()
        if (event is NoteEvent) editing.edit(LengthEdits.toRest)
    }

    fun paste() {
        copiedMeasures?.let { return editing.edit(Clipboard.paste(it)) }
        val event = copied
        if (event == null) {
            setState { it.copy(status = "Nothing copied yet.") }
            return
        }
        editing.edit(MoveEdits.paste(event))
    }

    /** The items of the menu of [ref]: those that can't be used are there but disabled. */
    fun items(ref: ElementRef): List<MenuItem> {
        val start = PlayStart.at(state.value.score, ref)
        val mark = markMenu(state.value.score, ref)
        if (mark != null) {
            // A mark's menu: changing it, removing it, and playing from it.
            val changeItem = mark.change?.let { c ->
                MenuItem(c.label, true) { c.values?.let { change(c.kind, it) } ?: signs(c.kind) }
            }
            val chordItem = MenuItem(CHANGE_CHORD, true) { enterChords(ref) }
                .takeIf { ChordEdits.chordOf(state.value.score, ref) != null }
            return listOfNotNull(changeItem, chordItem) +
                mark.edits.map { edit -> MenuItem(edit.name, true) { editing.edit(edit) } } +
                MenuItem(MarkEdits.remove.name, mark.removable) { editing.edit(MarkEdits.remove) } +
                MenuItem("Play from here", start != null) { start?.let(play) }
        }
        val read = MenuItem("Read the verse", true) {
            select(ref)
            readVerse()
        }.takeIf { VerseReading.canRead(state.value.score, ref) }
        // A syllable's menu: changing it, reading its verse, and playing from its note.
        if (ref is ElementRef.LyricRef) {
            val remove = MenuItem(LyricEdits.remove.name, true) {
                select(ref)
                editing.edit(LyricEdits.remove)
            }
            return listOf(MenuItem("Change lyric", true) { enterLyrics(ref) }, remove) + listOfNotNull(read) +
                MenuItem("Play from here", start != null) { start?.let(play) }
        }
        if (ref !is ElementRef.RangeRef) {
            return symbolItems(ref) + measureItems(ref) + listOfNotNull(read) +
                MenuItem("Play from here", start != null) { start?.let(play) }
        }
        // A range's menu: the clipboard, changes to its measures, and playing them.
        return listOf(
            MenuItem("Cut", true, ::cut),
            MenuItem("Copy", true, ::copy),
            MenuItem("Paste", state.value.canPaste, ::paste),
            MenuItem("Clear", true) { editing.edit(MeasureEdits.clear) },
            MenuItem(ARTICULATIONS, true) { signs(SignKind.ARTICULATIONS) },
            MenuItem("Insert measures before", true, ranges::insert),
            MenuItem("Delete measures", true, ranges::delete),
            MenuItem("Play these measures", start != null) { start?.let(play) },
        )
    }

    /** What a symbol's menu offers for its measure: selecting it, or a range up to it, inserting and deleting. */
    private fun measureItems(ref: ElementRef): List<MenuItem> {
        val from = before.takeIf { it.isNotEmpty() && it != setOf(ref) }
        return listOf(
            MenuItem("Select this measure", true) {
                ranges.selected(Ranges.extended(state.value.score, setOf(ref), 0, 0).orEmpty())
            },
            MenuItem("Select from there to here", from != null) { from?.let { ranges.between(it, ref) } },
            MenuItem("Insert a measure before", true, ranges::insert),
            MenuItem("Delete this measure", true, ranges::delete),
        )
    }

    private fun symbolItems(ref: ElementRef): List<MenuItem> {
        val score = state.value.score
        val selection = setOf(ref)
        val event = Edits.selectedEvent(score, selection)
        val note = event is NoteEvent
        fun item(edit: Edit, enabled: Boolean = event != null) = MenuItem(edit.name, enabled) { editing.edit(edit) }
        return listOf(
            item(LengthEdits.deletion(score, selection), enabled = note),
            MenuItem("Cut", event != null, ::cut),
            MenuItem("Copy", event != null, ::copy),
            MenuItem("Paste", state.value.canPaste, ::paste),
            item(LengthEdits.longer),
            item(LengthEdits.shorter),
            item(LengthEdits.dotOrUndot(score, selection)),
            item(MoveEdits.swapPrevious),
            item(MoveEdits.swapNext),
        ) + (TupletEdits.available(score, selection) + SlurEdits.available(score, selection)).map { item(it) } +
            MenuItem(ARTICULATIONS, event != null) { signs(SignKind.ARTICULATIONS) } +
            MenuItem(ARPEGGIOS, event != null) { signs(SignKind.ARPEGGIOS) } +
            MenuItem(GRACES, event != null) { signs(SignKind.GRACES) } +
            MenuItem(ADD_LYRICS, note) { enterLyrics(ref) } +
            MenuItem(ADD_CHORD, event != null) { enterChords(ref) }
    }

    private fun kindOf(event: Event): String = if (event is RestEvent) "the rest" else "the note"
}

/**
 * Dragging notes and rests in Edit mode: up or down moves a note by steps in the key, as one edit; sideways, past
 * [SWAP_DISTANCE] staff spaces, swaps it with its neighbour. While the finger is down, a ghost shows where it would go.
 */
class Drags internal constructor(
    private val state: StateFlow<EditorUiState>,
    private val select: (ElementRef) -> Unit,
    private val editing: EditorViewModel.Editing,
) {
    private var origin: ScoreTap? = null

    private fun start(tap: ScoreTap): Boolean {
        val ref = tap.hit?.ref ?: return false
        val draggable = ref is ElementRef.NoteRef || (ref is ElementRef.EventRef && isEvent(state.value.score, ref))
        if (state.value.mode != EditMode.EDIT || !draggable) return false
        origin = tap
        return true
    }

    private fun preview(page: Int, x: Float, y: Float): Ghost? {
        val from = origin ?: return null
        val ref = from.hit?.ref ?: return null
        val score = state.value.score
        return when (val move = move(from, page, x, y, ref)) {
            is Move.Steps -> ghost(score, ref, stepBy = move.steps)
            is Move.Swap -> Edits.neighbour(score, ref, move.by)?.let { ghost(score, it, stepFrom = ref) }
            Move.None -> null
        }
    }

    private fun finish(page: Int, x: Float, y: Float) {
        val from = origin ?: return
        origin = null
        val ref = from.hit?.ref ?: return
        val edit = when (val move = move(from, page, x, y, ref)) {
            is Move.Steps -> NoteEdits.steps(move.steps)
            is Move.Swap -> if (move.by > 0) MoveEdits.swapNext else MoveEdits.swapPrevious
            Move.None -> return
        }
        select(ref)
        editing.edit(edit)
    }

    /** For the view: dragging symbols, in Edit mode. */
    val dragging = SymbolDragging(::start, ::preview, ::finish)

    private sealed interface Move {
        class Steps(val steps: Int) : Move

        class Swap(val by: Int) : Move

        data object None : Move
    }

    /** What dragging [ref] from [from] to ([x], [y]) on [page] does: sideways swaps, up or down moves a note. */
    private fun move(from: ScoreTap, page: Int, x: Float, y: Float, ref: ElementRef): Move {
        val dx = x - from.x
        val dy = if (page == from.pageIndex) y - from.y else 0f
        val steps = (-dy * STEPS_PER_SPACE).roundToInt()
        return when {
            abs(dx) > abs(dy) && abs(dx) > SWAP_DISTANCE -> Move.Swap(if (dx > 0) 1 else -1)
            ref is ElementRef.NoteRef && steps != 0 -> Move.Steps(steps)
            else -> Move.None
        }
    }

    /** A ghost at [ref]'s place, at its staff position moved [stepBy], or at [stepFrom]'s staff position. */
    private fun ghost(score: Score, ref: ElementRef, stepBy: Int = 0, stepFrom: ElementRef? = null): Ghost? {
        val at = Cursors.at(score, ref) ?: return null
        val step = (stepFrom?.let { Cursors.at(score, it)?.step } ?: at.step) + stepBy
        val measures = score.parts.first().measures
        val rest = Edits.selectedEvent(score, setOf(stepFrom ?: ref)) is RestEvent
        return Ghost(measures[at.measure.coerceAtMost(measures.lastIndex)].id, at.part, at.staff, at.tick, step, rest)
    }

    private fun isEvent(score: Score, ref: ElementRef): Boolean = Edits.selectedEvent(score, setOf(ref)) != null

    private companion object {
        /** How far sideways, in staff spaces, a drag goes before it swaps. */
        const val SWAP_DISTANCE = 1.5f

        /** Staff positions per staff space: a line and a space. */
        const val STEPS_PER_SPACE = 2
    }
}
