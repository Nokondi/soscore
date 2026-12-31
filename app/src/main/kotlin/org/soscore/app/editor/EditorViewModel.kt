package org.soscore.app.editor

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.soscore.app.files.DocumentStore
import org.soscore.app.files.OpenResult
import org.soscore.app.files.PickedFile
import org.soscore.app.files.SaveResult
import org.soscore.app.files.ScoreFile
import org.soscore.app.files.ScoreOpener
import org.soscore.app.files.ScoreSaver
import org.soscore.app.sample.SampleScore
import org.soscore.editing.ArpeggioEdits
import org.soscore.editing.ArticulationEdits
import org.soscore.editing.ChordEdits
import org.soscore.editing.Cursors
import org.soscore.editing.Edit
import org.soscore.editing.EditSession
import org.soscore.editing.Edits
import org.soscore.editing.Entry
import org.soscore.editing.GlideEdits
import org.soscore.editing.HairpinEdits
import org.soscore.editing.InputCursor
import org.soscore.editing.MeasureCheck
import org.soscore.editing.MeasureProblem
import org.soscore.editing.NewScore
import org.soscore.editing.NewScores
import org.soscore.editing.Ranges
import org.soscore.editing.Snapped
import org.soscore.editing.Snapping
import org.soscore.editing.TupletEdits
import org.soscore.editing.eventAt
import org.soscore.layout.Descriptions
import org.soscore.layout.ElementRef
import org.soscore.layout.HairpinNames
import org.soscore.layout.LayoutOptions
import org.soscore.layout.ScoreDescriber
import org.soscore.layout.ScoreLayout
import org.soscore.layout.ScoreLayouter
import org.soscore.model.Duration
import org.soscore.model.ElementId
import org.soscore.model.NoteEvent
import org.soscore.model.NoteValue
import org.soscore.model.Score
import org.soscore.model.Step
import org.soscore.render.Ghost
import org.soscore.render.Placing
import org.soscore.render.ScoreAction
import org.soscore.render.ScoreTap

/** The two editing modes from the plan. */
enum class EditMode(val label: String) {
    ADD("Add"),
    EDIT("Edit"),
}

/** A hairpin being entered in Add mode: a [crescendo] or a diminuendo, from the cursor [from]. */
data class HairpinStart(val crescendo: Boolean, val from: InputCursor)

data class EditorUiState(
    val score: Score,
    val layout: ScoreLayout,
    val mode: EditMode = EditMode.EDIT,
    val selection: Set<ElementRef> = emptySet(),
    /** One line describing the last action. Shown at the bottom of the screen and read out by screen readers. */
    val status: String = "",
    /** Counts the scores shown, so the view can fit a newly opened one to the screen. */
    val document: Int = 0,
    /** The name of the open file, or null for the sample score. */
    val fileName: String? = null,
    /** True while a file is being opened. */
    val opening: Boolean = false,
    /** What the open file had that soscore can't show yet, in plain words. */
    val warnings: List<String> = emptyList(),
    /** Whether the notice about [warnings] is showing above the score, and whether their details are open. */
    val warningsNotice: Boolean = false,
    val warningDetails: Boolean = false,
    /** Why the last file couldn't be opened, while that message is showing. */
    val openError: OpenResult.Failed? = null,
    /** The names of the edits undo and redo would undo and redo ("Move up a step"), or null if there's none. */
    val undoName: String? = null,
    val redoName: String? = null,
    /** Whether the list of keyboard shortcuts is showing. */
    val shortcuts: Boolean = false,
    /** Where Add mode enters music. */
    val cursor: InputCursor = InputCursor.START,
    /** How long the notes and rests Add mode enters are. */
    val inputDuration: Duration = Duration.QUARTER,
    /** Whether tapping the page in Add mode places rests rather than notes. */
    val inputRest: Boolean = false,
    /** In Add mode, the sign chosen in the palette that a tap or Enter places, instead of a note or rest. */
    val armed: Armed? = null,
    /** In Add mode, the note a slur starts on that the notes entered next join, after `S`; null if none is open. */
    val slurFrom: ElementId? = null,
    /** In Add mode, the hairpin being entered: where it starts, and its kind. */
    val hairpinFrom: HairpinStart? = null,
    /** The context menu, while it's open. */
    val menu: ContextMenu? = null,
    /** Whether something has been copied, so paste can be offered. */
    val canPaste: Boolean = false,
    /** The palette's sign panel that's open, if one is. */
    val signPanel: SignKind? = null,
    /** The dialog asking for a sign the panels don't list, if it's open. */
    val signDialog: SignKind? = null,
    /** What [signDialog]'s fields start with: the mark it changes, from its menu; empty for a new one. */
    val signDialogValues: List<String> = emptyList(),
    /** Measures too short or too long for their time signature. */
    val measureProblems: List<MeasureProblem> = emptyList(),
    /** Whether the notice about [measureProblems] is hidden, until their number changes. */
    val measureNoticeHidden: Boolean = false,
    /** Whether the list of [measureProblems] is open. */
    val measureList: Boolean = false,
    /** Whether the inspector is shown, or null until it's shown or hidden: then it's shown in wide windows. */
    val inspector: Boolean? = null,
    /** Whether the score is shown as one long line, scrolled sideways, rather than in pages. */
    val continuous: Boolean = false,
    /** Whether the score is playing, or about to: from Play until it stops. */
    val playing: Boolean = false,
    /** The index of the measure playing now, outlined and followed, or null when nothing is heard yet. */
    val playingMeasure: Int? = null,
    /** Whether the New Score form is open. */
    val choosingNew: Boolean = false,
    /** What the user wants to do that would lose unsaved changes, while they're asked whether to save them. */
    val askSave: Leaving? = null,
    /** What to carry on with now that the changes are saved or let go: for the screen to do, then forget. */
    val proceed: Leaving? = null,
    /** Whether the score has changes since it was last saved, opened or started. */
    val unsaved: Boolean = false,
    /** Whether the score is being saved. */
    val saving: Boolean = false,
    /** A request for the system's picker to ask where to save the score, while it's waiting to be shown. */
    val saveAs: SaveAsRequest? = null,
    /** Whether to ask before saving over a file that has content soscore can't show, which saving would drop. */
    val confirmOverwrite: Boolean = false,
    /** The name to suggest for a MIDI file, while the system's picker is waiting to ask where to export one. */
    val exportMidi: String? = null,
    /** The lyrics field, while it's open. */
    val lyricEntry: LyricEntry? = null,
    /** The chord symbols field, while it's open. */
    val chordEntry: ChordEntry? = null,
) {
    /**
     * Whether a sign panel, its dialog or the lyrics or chord symbols field has the keys, which go back to the score
     * when it closes.
     */
    val awayFromScore: Boolean
        get() = signPanel != null || signDialog != null || lyricEntry != null || chordEntry != null

    /** What the top bar calls the score: its title, else the file's name. */
    val title: String get() = score.metadata.title.ifBlank { fileName ?: "" }
}

/**
 * Shows the sample score, or a MusicXML file the user opens, and edits it. Edit mode selects what was tapped (or
 * moved to with the keyboard), and changes the selected notes; Add mode enters notes and rests at its input cursor,
 * moved with the keyboard, accessibility actions, or by tapping a symbol. Every edit can be undone.
 */
class EditorViewModel : ViewModel() {
    /** Lays out the score in pages, or as one line for the continuous view, whichever is shown. */
    private val pages = ScoreLayouter()
    private val line = ScoreLayouter(LayoutOptions(continuous = true))

    /** Whether the continuous view is shown: set only on [editor], and read by layouts made anywhere. */
    @Volatile
    private var continuous = false
    private val layouter: ScoreLayouter get() = if (continuous) line else pages
    private val opener = ScoreOpener { layouter }

    /**
     * The score being edited. It's used only on [editor], one task at a time and in the order they were asked for,
     * so edits, undo, redo and selection changes happen in the order the user made them, and laying out a long
     * score never holds up drawing or scrolling.
     */
    private var session = EditSession(SampleScore.create())
    private val editor = Dispatchers.Default.limitedParallelism(1)

    private val _state = MutableStateFlow(
        EditorUiState(
            session.score,
            layouter.layout(session.score),
            measureProblems = MeasureCheck.problems(session.score),
        ),
    )
    val state: StateFlow<EditorUiState> = _state.asStateFlow()

    /** Describes the score shown, which may be a moment behind the session while an edit is laid out. */
    @Volatile
    private var describer = session.describer

    /** Spoken description of [ref], for the status line and screen readers. */
    fun describe(ref: ElementRef): String = describer.describe(ref)

    /** Changes the state, keeping the edit session's selection the same as the state's. */
    private fun update(change: (EditorUiState) -> EditorUiState) {
        _state.update(change)
        val selection = _state.value.selection
        val session = session
        viewModelScope.launch(editor) { session.select(selection) }
    }

    /** Playing the score. */
    val playback = Playback(state, { change -> _state.update(change) }, viewModelScope)

    /** Exporting the score as a MIDI file. */
    val midiExport = MidiExport(state, { change -> _state.update(change) }, viewModelScope)

    // Playing stops when the editor's gone for good.
    init {
        addCloseable { playback.stopQuietly() }
    }

    /** Edits to the score, and undo and redo. */
    val editing = Editing()

    /** Dragging notes and rests in Edit mode. */
    val drags = Drags(state, ::selectOnly, editing)

    /** Makes the edit it's given: at the input cursor in Add mode, or to the selection in Edit mode. */
    private val placeEdit: ((InputCursor?) -> Edit) -> Unit = { make ->
        if (_state.value.mode == EditMode.ADD) runEdit { it.perform(make(it.cursor)) } else editing.edit(make(null))
    }

    /** The palette's sign panels: clefs, keys, time signatures, barlines, dynamics, text and tempo. */
    val signs = SignPlacing(
        state,
        { change -> _state.update(change) },
        placeEdit,
        { make -> editing.edit(make(null)) },
        { toggle -> editing.chosen(toggle) },
        { crescendo -> hairpinning.key(crescendo) },
        { armed -> arming.toggle(armed) },
    )

    /** Selecting ranges of measures, and inserting, adding and deleting measures. */
    val ranges = RangeSelection(
        state,
        { selection, status -> update { it.copy(selection = selection, status = status ?: it.status) } },
        placeEdit,
        ::describe,
    )

    /** The context menu and the clipboard. */
    val menus = Menus(
        state,
        { change -> _state.update(change) },
        ::selectOnly,
        editing,
        ranges,
        playback::play,
        signs = { signs.open(it) },
        change = { kind, values -> signs.change(kind, values) },
        readVerse = { selector.readVerse() },
        enterLyrics = { ref ->
            selectOnly(ref)
            lyrics.open()
        },
        enterChords = { ref ->
            selectOnly(ref)
            chords.open()
        },
    )

    /** The lyrics field: entering a verse syllable by syllable. */
    val lyrics =
        LyricsEntering(state, ::update, { e, changes, otherwise -> editing.editIf(e, changes, otherwise) }, ::describe)

    /** The chord symbols field: entering chord symbols beat by beat. */
    val chords = ChordsEntering(state, ::update) { e, changes, otherwise -> editing.editIf(e, changes, otherwise) }

    /** Selects [ref] alone, without saying so: what an edit to it made by touch starts with. */
    private fun selectOnly(ref: ElementRef) = update { it.copy(selection = setOf(ref)) }

    inner class Editing {
        /** Makes [edit] to the selection, and says what was done, or why it couldn't be. */
        fun edit(edit: Edit) = runEdit { it.perform(edit) }

        /**
         * Makes the edit [choice] picks from the score and selection as they are when it's made, after any edits
         * still being made: tie or untie, for one.
         */
        fun chosen(choice: (Score, Set<ElementRef>) -> Edit) = runEdit { it.perform(choice(it.score, it.selection)) }

        /**
         * Makes [edit] if, once any edits still being made are made, [changes] says it changes the score; else says
         * [otherwise], and changes nothing, so nothing is added to undo.
         */
        fun editIf(edit: Edit, changes: (Score) -> Boolean, otherwise: String) =
            runEdit { if (changes(it.score)) it.perform(edit) else otherwise }

        fun undo() = runEdit { it.undo() }

        fun redo() = runEdit { it.redo() }

        /**
         * The edits offered for [ref] as accessibility actions, so TalkBack and Switch Access users can make them
         * without a keyboard: each selects [ref], then makes the edit. Edits are made in Edit mode.
         */
        fun actionsFor(ref: ElementRef): List<ScoreAction> {
            if (_state.value.mode != EditMode.EDIT) return emptyList()
            val score = _state.value.score
            // A range's actions change everything in it.
            val selection = if (ref is ElementRef.RangeRef) Ranges.selection(score, ref) else setOf(ref)
            val edits = Edits.available(score, selection).map { action ->
                ScoreAction(action.name) {
                    update { it.copy(selection = selection) }
                    edit(action)
                }
            }
            // The articulations and arpeggios panels, to put one on or take one off: those on it are also taken off
            // as actions.
            val panels = listOf(SignKind.ARTICULATIONS, SignKind.ARPEGGIOS, SignKind.GRACES).map { kind ->
                ScoreAction("${kind.label}…") {
                    update { it.copy(selection = selection) }
                    signs.open(kind)
                }
            }.takeIf { ArticulationEdits.events(score, selection).isNotEmpty() }.orEmpty()
            val play = PlayStart.at(score, ref)?.let { start ->
                ScoreAction(if (ref is ElementRef.RangeRef) "Play these measures" else "Play from here") {
                    playback.play(start)
                }
            }
            val enter = ScoreAction(if (ref is ElementRef.LyricRef) "Change lyric" else "Add lyrics") {
                update { it.copy(selection = selection) }
                lyrics.open()
            }.takeIf { ref is ElementRef.LyricRef || Edits.selectedEvent(score, selection) is NoteEvent }
            val chord = ChordEdits.chordOf(score, ref) != null
            val enterChord = ScoreAction(if (chord) CHANGE_CHORD else ADD_CHORD) {
                update { it.copy(selection = selection) }
                chords.open()
            }.takeIf { chord || Edits.selectedEvent(score, selection) != null }
            val read = ScoreAction("Read the verse") {
                update { it.copy(selection = selection) }
                selector.readVerse()
            }.takeIf { VerseReading.canRead(score, ref) }
            val all = (if (ref is ElementRef.RangeRef) edits + rangeActions() else edits) + panels
            return all + listOfNotNull(enter, enterChord, read, play)
        }

        /** Growing and shrinking a range, for those who can't use Shift and the arrows. */
        private fun rangeActions(): List<ScoreAction> = listOf(
            ScoreAction("Extend to the next measure") { ranges.extend(1, 0) },
            ScoreAction("Extend to the previous measure") { ranges.extend(-1, 0) },
            ScoreAction("Extend to the staff below") { ranges.extend(0, 1) },
            ScoreAction("Extend to the staff above") { ranges.extend(0, -1) },
        )
    }

    /**
     * Runs [action] on the session, in turn with everything else asked of it, and lays out the result, both on
     * [editor]. Then shows the score, the selection, the input cursor, and the status [action] returns, saying what
     * happened.
     */
    private fun runEdit(action: (EditSession) -> String) {
        val session = session
        val selected = _state.value.selection
        // What's heard is never out of date: an edit stops the score playing first.
        val stopped = playback.stopQuietly()
        viewModelScope.launch {
            val timing = EditTiming()
            val shown = withContext(editor) {
                val status = action(session)
                timing.mark("action")
                // Laying out an edited score redoes only the lines it changed.
                val layout = layouter.layout(session.score)
                timing.mark("layout")
                val problems = MeasureCheck.problems(session.score)
                timing.mark("check")
                Shown(
                    session.score,
                    layout,
                    session.selection to session.cursor,
                    status,
                    session.describer,
                    session.undoName to session.redoName,
                    problems,
                    session.unsaved,
                )
            }
            // Another file was opened meanwhile: this edit was to the score it replaced.
            if (session !== this@EditorViewModel.session) return@launch
            // And again now: playing started while the edit was being made is of the score before it.
            val stoppedSince = playback.stopQuietly()
            describer = shown.describer
            _state.update { s ->
                s.copy(
                    score = shown.score,
                    layout = shown.layout,
                    // Unless something else was selected meanwhile, which the session will catch up with.
                    selection = if (s.selection == selected) shown.place.first else s.selection,
                    cursor = shown.place.second,
                    status = if (stopped || stoppedSince) "Stopped playing. ${shown.status}" else shown.status,
                    undoName = shown.undoRedo.first,
                    redoName = shown.undoRedo.second,
                    measureProblems = shown.problems,
                    unsaved = shown.unsaved,
                    measureNoticeHidden = s.measureNoticeHidden && shown.problems.size == s.measureProblems.size,
                )
            }
            timing.total("shown")
            drafts.changed()
        }
    }

    /**
     * Moves the input cursor with [move], on [editor] after any edits still being made, so it moves from where they
     * left it. Then shows it, with the status [move] returns.
     */
    private fun moveCursor(move: (EditSession) -> String) {
        val session = session
        viewModelScope.launch {
            val (cursor, status) = withContext(editor) { move(session).let { session.cursor to it } }
            if (session !== this@EditorViewModel.session) return@launch
            _state.update { it.copy(cursor = cursor, status = status) }
        }
    }

    /** What an edit, undo or redo left, laid out and described, ready to show. */
    private class Shown(
        val score: Score,
        val layout: ScoreLayout,
        /** What's selected, and where the input cursor is. */
        val place: Pair<Set<ElementRef>, InputCursor>,
        val status: String,
        val describer: ScoreDescriber,
        /** The names of the edits undo and redo would undo and redo next. */
        val undoRedo: Pair<String?, String?>,
        /** Measures too short or too long. */
        val problems: List<MeasureProblem>,
        /** Whether the score has changes since it was saved. */
        val unsaved: Boolean,
    )

    /**
     * Opens [file] off the main thread, looking up its name there too. The status line says it's opening, then
     * what was opened or why it couldn't be.
     */
    fun open(file: PickedFile) {
        if (_state.value.opening) return
        _state.update { it.copy(opening = true, status = "Opening the file") }
        viewModelScope.launch {
            when (val result = withContext(Dispatchers.IO) { opener.open(file) }) {
                is OpenResult.Opened -> show(result)

                is OpenResult.Failed -> _state.update {
                    it.copy(
                        opening = false,
                        openError = result,
                        status = "Couldn't open ${result.name}. ${result.message}",
                    )
                }
            }
        }
    }

    /** The page view, or the continuous view of one long line, for narrow screens. */
    val views = Views()

    inner class Views {
        /** Whether the user has chosen a view: until then, the view follows the window's width. */
        private var chosen = false

        /**
         * Shows the continuous view in a [compact] window, such as a phone's, and pages otherwise, until a view is
         * chosen.
         */
        fun follow(compact: Boolean) {
            if (!chosen) show(compact, status = null)
        }

        /** Switches between the page view and the continuous view, and says which is shown. */
        fun toggle() {
            chosen = true
            val on = !_state.value.continuous
            show(on, if (on) CONTINUOUS_VIEW else PAGE_VIEW)
        }

        private fun show(on: Boolean, status: String?) {
            if (on == _state.value.continuous && status == null) return
            viewModelScope.launch {
                val (score, layout) = withContext(editor) {
                    continuous = on
                    val score = session.score
                    score to layouter.layout(score)
                }
                _state.update { s ->
                    // An edit still being laid out will be laid out in the new view.
                    val shown = if (s.score === score) s.copy(layout = layout) else s
                    shown.copy(continuous = on, status = status ?: s.status)
                }
            }
        }
    }

    /** New scores. Opening files is [open]. */
    val documents = Documents()

    /** Saving the score, to the file it came from or a new one. */
    val saving = Saving()

    inner class Saving {
        private val saver = ScoreSaver()

        /** Where Save writes, or null if the score has never been saved: a new score. */
        private var file: ScoreFile? = null

        /** Whether [file] has content soscore can't show, which saving over it would drop. */
        private var dropsContent = false

        /**
         * Where the score's file is, to find it again: the file saved to, or the file opened, if it can be found again
         * but not written back to.
         */
        private var source: String? = null

        /** Starts over with what was just opened or started. */
        internal fun opened(opened: OpenResult.Opened) {
            file = opened.file
            source = opened.source ?: opened.file?.uri()
            dropsContent = opened.warnings.isNotEmpty()
        }

        /** Notes whether the file has content soscore can't show, as a recovered draft's file had. */
        internal fun dropsContent(drops: Boolean) {
            dropsContent = drops
        }

        /** The score's file, as kept between runs, by [name]: the one shown, unless the score's just been opened. */
        internal fun document(name: String = _state.value.fileName ?: UNTITLED) = DocumentStore.Document(
            file?.uri() ?: source,
            name,
            file?.compressed == true,
            dropsContent,
        )

        /**
         * Saves the score to its file; asks where, first, for a new score, and first asks before saving over a file
         * whose content soscore can't all show.
         */
        fun save() {
            val target = file
            when {
                _state.value.saving -> Unit
                target == null -> saveAs()
                dropsContent -> _state.update { it.copy(confirmOverwrite = true) }
                else -> write(target, becomesTheFile = true)
            }
        }

        /** Saves over the file anyway, dropping what soscore can't show, as asked. */
        fun saveOver() {
            _state.update { it.copy(confirmOverwrite = false) }
            dropsContent = false
            file?.let { write(it, becomesTheFile = true) }
        }

        /** Asks where to save the score as a new file: plain MusicXML, or compressed if [compressed]. */
        fun saveAs(compressed: Boolean = false) = _state.update {
            val name = suggestedName(it, if (compressed) ".mxl" else ".musicxml")
            it.copy(confirmOverwrite = false, saveAs = SaveAsRequest(name, compressed))
        }

        /** Saves to [chosen], from the picker: it becomes the score's file, unless it's a compressed export. */
        fun saveTo(chosen: ScoreFile) {
            val export = _state.value.saveAs?.compressed == true
            _state.update { it.copy(saveAs = null) }
            write(chosen, becomesTheFile = !export)
        }

        /** The picker was closed without choosing a file. */
        fun cancelSaveAs() {
            documents.notSaved()
            _state.update { it.copy(saveAs = null, confirmOverwrite = false, status = "Not saved") }
        }

        private fun write(target: ScoreFile, becomesTheFile: Boolean) {
            val session = session
            _state.update { it.copy(saving = true, status = "Saving") }
            viewModelScope.launch {
                val score = withContext(editor) { session.score }
                val result = withContext(Dispatchers.IO) { saver.save(score, target) }
                if (session !== this@EditorViewModel.session) return@launch
                when (result) {
                    is SaveResult.Saved -> saved(result, target, score, becomesTheFile)
                    is SaveResult.Failed -> failed(result, wasTheFile = becomesTheFile && target === file)
                }
            }
        }

        private suspend fun saved(result: SaveResult.Saved, target: ScoreFile, score: Score, becomesTheFile: Boolean) {
            val unsaved = withContext(editor) {
                if (becomesTheFile) session.markSaved(score)
                session.unsaved
            }
            if (becomesTheFile) {
                if (target !== file) dropsContent = false
                file = target
                source = target.uri()
            }
            _state.update {
                it.copy(
                    saving = false,
                    unsaved = unsaved,
                    fileName = if (becomesTheFile) result.name else it.fileName,
                    status = if (becomesTheFile) "Saved ${result.name}" else "Exported ${result.name}",
                )
            }
            if (becomesTheFile) {
                drafts.changed()
                drafts.remember(document())
                drafts.recordRecent(document(), _state.value.score, _state.value.layout)
                documents.saved()
            }
        }

        private fun failed(result: SaveResult.Failed, wasTheFile: Boolean) {
            documents.notSaved()
            _state.update { it.copy(saving = false, status = "Couldn't save ${result.name}. ${result.message}") }
            // A provider that can't replace a file's contents can still take a new one.
            if (wasTheFile) saveAs()
        }
    }

    inner class Documents {
        /** What to carry on with once a save asked for by "Save changes?" has worked. */
        private var afterSave: Leaving? = null

        /**
         * Carries on with [leaving]: a new score, opening a file, or closing; first asking whether to save, if there
         * are unsaved changes.
         */
        fun leave(leaving: Leaving) {
            if (_state.value.unsaved) _state.update { it.copy(askSave = leaving) } else carryOn(leaving)
        }

        /** Saves, then carries on, once the save has worked (after asking where, for a new score). */
        fun saveThenLeave() {
            afterSave = _state.value.askSave
            _state.update { it.copy(askSave = null) }
            saving.save()
        }

        /** Lets the changes go, and carries on. */
        fun leaveWithoutSaving() {
            val leaving = _state.value.askSave ?: return
            _state.update { it.copy(askSave = null) }
            drafts.clear()
            carryOn(leaving)
        }

        /** Stays with the score, as it is. */
        fun stay() = _state.update { it.copy(askSave = null) }

        /** The save asked for has worked: carries on with what was asked, if anything. */
        internal fun saved() {
            afterSave?.let(::carryOn)
            afterSave = null
        }

        /** The save asked for didn't happen: stays. */
        internal fun notSaved() {
            afterSave = null
        }

        /**
         * Opens [file] from the Library's list: [onOpened] once it's shown, or [onFailed], with why, if it can't be
         * opened, as when it's been moved or deleted, so the Library can say so and offer to take it off the list.
         */
        fun openRecent(file: PickedFile, onOpened: () -> Unit, onFailed: (OpenResult.Failed) -> Unit) {
            if (_state.value.opening) return
            _state.update { it.copy(opening = true, status = "Opening the file") }
            viewModelScope.launch {
                when (val result = withContext(Dispatchers.IO) { opener.open(file) }) {
                    is OpenResult.Opened -> {
                        show(result)
                        onOpened()
                    }

                    is OpenResult.Failed -> {
                        _state.update { it.copy(opening = false, status = "Couldn't open ${result.name}") }
                        onFailed(result)
                    }
                }
            }
        }

        /** A file another app asked soscore to open, while the user is asked whether to save the score shown. */
        private var received: PickedFile? = null

        /**
         * Opens [file], which another app asked soscore to open, first asking whether to save unsaved changes. It
         * waits for a draft left from last time to be recovered, so the question covers it.
         */
        fun receive(file: PickedFile) {
            viewModelScope.launch {
                drafts.attached.await()
                received = file
                leave(Leaving.RECEIVED)
            }
        }

        /** The screen has done what [EditorUiState.proceed] asked. */
        fun proceeded() = _state.update { it.copy(proceed = null) }

        private fun carryOn(leaving: Leaving) = when (leaving) {
            Leaving.NEW -> starting.start()

            Leaving.RECEIVED -> received?.let {
                received = null
                open(it)
            }

            else -> _state.update { it.copy(proceed = leaving) }
        }
    }

    /** New scores: the New Score form, and starting the score it asks for. */
    val starting = Starting()

    inner class Starting {
        /** The new score asked for, while the user is asked whether to save the one shown. */
        private var wanted = NewScore()

        /** Opens the New Score form, which asks what the score is to be. */
        fun open() = _state.update { it.copy(choosingNew = true) }

        /** Closes the New Score form, and keeps the score shown. */
        fun cancel() = _state.update { it.copy(choosingNew = false) }

        /** Starts the score [new] describes, first asking whether to save the one shown, if it has unsaved changes. */
        fun create(new: NewScore) {
            wanted = new
            _state.update { it.copy(choosingNew = false) }
            documents.leave(Leaving.NEW)
        }

        /** Starts the score asked for: the save question, if there was one, is answered. */
        internal fun start() {
            val new = wanted
            val score = NewScores.create(new)
            val status = "${newStatus(new)} Press Control E for Add mode to enter notes."
            show(OpenResult.Opened(UNTITLED, score, layouter.layout(score), emptyList()), status)
        }
    }

    /** Drafts of unsaved changes, kept in the app's storage, and reopening what was open when the app closed. */
    val drafts = Drafts()

    inner class Drafts {
        private var store: DocumentStore? = null
        private val saver = ScoreSaver()
        private var waiting: Job? = null

        /**
         * Keeps the draft and the last file's record one change at a time, in the order asked: writes overlapping
         * could otherwise finish out of order. A cancelled write still finishes its file work, so the next waits.
         */
        private val writer = Dispatchers.IO.limitedParallelism(1)

        /** How many times the draft has been forgotten: a draft begun before then is of changes since dealt with. */
        private val cleared = AtomicInteger()

        /** Done once drafts are attached and a draft left from last time is recovered, or found not to be there. */
        internal val attached = CompletableDeferred<Unit>()

        /** Where files opened and saved are listed, for the Library. */
        private var recents: RecentRecorder? = null

        /**
         * Starts keeping drafts in [store], and listing files opened and saved in [recents], once. Recovers a draft
         * left from last time; or, if [reopenLast], as when the app comes back to the editor after Android closed it,
         * reopens the file that was open, through [reopen], which finds a file again from where it was.
         */
        fun attach(
            store: DocumentStore,
            reopen: (String) -> PickedFile,
            recents: RecentRecorder? = null,
            reopenLast: Boolean = true,
        ) {
            if (this.store != null) return
            this.store = store
            this.recents = recents
            viewModelScope.launch {
                if (!recoverDraft(store, reopen) && reopenLast) reopenLast(store, reopen)
                attached.complete(Unit)
            }
        }

        /**
         * Lists the score's file, if it has one, as just opened or saved, with a picture of [score]'s first line, from
         * [layout], or, in the continuous view, from its pages.
         */
        internal fun recordRecent(document: DocumentStore.Document, score: Score, layout: ScoreLayout) {
            val recents = recents ?: return
            val uri = document.uri ?: return
            val inPages = !continuous
            viewModelScope.launch {
                runCatching {
                    val pages = if (inPages) {
                        layout
                    } else {
                        withContext(Dispatchers.Default) {
                            ScoreLayouter().layout(score)
                        }
                    }
                    recents.record(uri, document.name, score.metadata.title, pages)
                }
            }
        }

        /** After an edit: keeps a draft a few seconds later, if the score has unsaved changes, or forgets it. */
        internal fun changed() {
            waiting?.cancel()
            if (!_state.value.unsaved) {
                clear()
                return
            }
            waiting = viewModelScope.launch {
                delay(DRAFT_DELAY_MS)
                keep()
            }
        }

        /** Keeps a draft now, if there are unsaved changes: when the app goes into the background, say. */
        fun keepNow() {
            waiting?.cancel()
            viewModelScope.launch { keep() }
        }

        private suspend fun keep() {
            val store = store ?: return
            if (!_state.value.unsaved) return
            val since = cleared.get()
            val session = session
            val score = withContext(editor) { session.score }
            val document = saving.document()
            withContext(writer) {
                // Saved or let go meanwhile: this draft would bring back changes already dealt with.
                if (cleared.get() != since) return@withContext
                runCatching { store.saveDraft(saver.bytes(score, compressed = false), document) }
            }
        }

        /** Forgets the draft: the changes were saved or let go. */
        internal fun clear() {
            waiting?.cancel()
            cleared.incrementAndGet()
            val store = store ?: return
            viewModelScope.launch(writer) { runCatching { store.clearDraft() } }
        }

        /** Remembers the file now open, to reopen next time. */
        internal fun remember(document: DocumentStore.Document?) {
            val store = store ?: return
            viewModelScope.launch(writer) { runCatching { store.rememberDocument(document) } }
        }

        /** Shows the draft left from last time, unsaved, if there's one that can be read; returns whether it did. */
        private suspend fun recoverDraft(store: DocumentStore, reopen: (String) -> PickedFile): Boolean {
            val draft = withContext(Dispatchers.IO) { store.draft() } ?: return false
            val doc = draft.document
            val opened = withContext(Dispatchers.IO) { opener.open(doc.name) { draft.bytes.inputStream() } }
            if (opened !is OpenResult.Opened) return false
            val file = doc.uri?.let { runCatching { reopen(it).writable() }.getOrNull() }
            val status = "Recovered unsaved changes to ${doc.name}, from when SOScore last closed."
            show(opened.copy(file = file, source = doc.uri), status, keepDraft = true)
            saving.dropsContent(doc.dropsContent)
            val session = session
            withContext(editor) { session.markUnsaved() }
            _state.update { it.copy(unsaved = true) }
            return true
        }

        /** Reopens the file that was open last time, if one was, or says why it can't. */
        private suspend fun reopenLast(store: DocumentStore, reopen: (String) -> PickedFile) {
            val last = withContext(Dispatchers.IO) { store.lastDocument() }
            val uri = last?.uri ?: return
            when (val opened = withContext(Dispatchers.IO) { opener.open(reopen(uri)) }) {
                is OpenResult.Opened -> show(opened, "Reopened ${opened.name}.")

                is OpenResult.Failed -> {
                    remember(null)
                    _state.update {
                        it.copy(status = "Couldn't reopen ${last.name}. It may have been moved or deleted.")
                    }
                }
            }
        }
    }

    private fun show(opened: OpenResult.Opened, status: String = openedStatus(opened), keepDraft: Boolean = false) {
        playback.stopQuietly()
        session = EditSession(opened.score)
        saving.opened(opened)
        if (!keepDraft) drafts.clear()
        // Remembered and listed if it can be found again, whether or not it can be saved back to.
        val document = saving.document(opened.name).takeIf { it.uri != null }
        drafts.remember(document)
        document?.let { drafts.recordRecent(it, opened.score, opened.layout) }
        describer = session.describer
        update {
            it.copy(
                score = opened.score,
                layout = opened.layout,
                selection = emptySet(),
                status = status,
                askSave = null,
                unsaved = false,
                saveAs = null,
                confirmOverwrite = false,
                document = it.document + 1,
                fileName = opened.name,
                opening = false,
                warnings = opened.warnings,
                warningsNotice = opened.warnings.isNotEmpty(),
                warningDetails = false,
                measureProblems = opened.problems,
                measureNoticeHidden = false,
                measureList = false,
                undoName = null,
                redoName = null,
                cursor = InputCursor.START,
                // What was under way on the score this replaces, which names its notes and symbols: the lyrics
                // or chord symbols field's place, a slur or hairpin being entered, a symbol's menu, a sign panel or its
                // dialog.
                lyricEntry = null,
                chordEntry = null,
                slurFrom = null,
                hairpinFrom = null,
                menu = null,
                signPanel = null,
                signDialog = null,
                signDialogValues = emptyList(),
            )
        }
    }

    /**
     * The notice about an opened file's [EditorUiState.warnings], its details, any error opening a file, and the
     * list of keyboard shortcuts.
     */
    val notices = Notices()

    inner class Notices {
        fun showShortcuts() = _state.update { it.copy(shortcuts = true) }

        fun hideShortcuts() = _state.update { it.copy(shortcuts = false) }

        fun showDetails() = _state.update { it.copy(warningDetails = true) }

        fun hideDetails() = _state.update { it.copy(warningDetails = false) }

        fun dismiss() = _state.update { it.copy(warningsNotice = false, warningDetails = false) }

        fun dismissError() = _state.update { it.copy(openError = null) }

        fun showMeasures() = _state.update { it.copy(measureList = true) }

        /** Shows the inspector if it's [shown] now, or hides it, and says which. */
        fun toggleInspector(shown: Boolean) = _state.update {
            it.copy(inspector = !shown, status = if (shown) "Inspector hidden" else "Inspector shown")
        }

        fun hideMeasures() = _state.update { it.copy(measureList = false) }

        fun hideMeasureNotice() = _state.update { it.copy(measureNoticeHidden = true) }

        /** Selects the measure of [problem], from the list, and closes it. */
        fun selectProblem(problem: MeasureProblem) {
            _state.update { it.copy(measureList = false) }
            ranges.selected(MeasureCheck.selection(_state.value.score, problem))
        }
    }

    /**
     * Switches to [mode]. Add mode's cursor starts at the selected note or rest, if there is one, or where it was
     * last, and the status line says where it is and how long the notes it enters are.
     */
    fun setMode(mode: EditMode) {
        val from = _state.value.selection.firstOrNull()
        val status = if (mode == EditMode.ADD) "Add mode" else "Edit mode"
        update {
            it.copy(
                mode = mode,
                selection = emptySet(),
                status = status,
                slurFrom = null,
                hairpinFrom = null,
                armed = null,
            )
        }
        if (mode != EditMode.ADD) return
        val length = lengthName(_state.value.inputDuration)
        moveCursor { s ->
            s.moveCursor(from?.let { Cursors.at(s.score, it) } ?: Cursors.valid(s.score, s.cursor))
            "Add mode, $length notes. ${Cursors.describe(s.score, s.cursor)}"
        }
    }

    fun toggleMode() = setMode(if (_state.value.mode == EditMode.ADD) EditMode.EDIT else EditMode.ADD)

    /** Edit mode selects what was tapped; Add mode moves the cursor to it. */
    fun onTap(tap: ScoreTap) {
        if (_state.value.mode == EditMode.EDIT) {
            update { it.selecting(tap.hit?.ref, ::describe) }
            return
        }
        val ref = tap.hit?.ref
        if (ref == null) {
            _state.update { it.copy(status = TAP_IN_ADD_MODE) }
            return
        }
        moveCursor { s ->
            Cursors.at(s.score, ref)?.let { c ->
                s.moveCursor(c)
                Cursors.describe(s.score, c)
            } ?: TAP_IN_ADD_MODE
        }
    }

    /** Moving Add mode's input cursor. */
    val inputCursor = CursorMoves()

    inner class CursorMoves {
        /** The cursor's next position, or previous: by the note length in rests, or to the next note. */
        fun next() = along { s, d -> Cursors.next(s.score, s.cursor, d) to "End of the staff" }

        fun previous() = along { s, d -> Cursors.previous(s.score, s.cursor, d) to "Start of the staff" }

        /** The start or end of the cursor's staff. */
        fun home() = along { s, _ -> s.cursor.copy(measure = 0, tick = 0) to "" }

        fun end() = along { s, _ ->
            val last = s.score.parts[s.cursor.part].measures.lastIndex
            s.cursor.copy(measure = last, tick = Int.MAX_VALUE) to ""
        }

        /** The cursor [steps] staff positions up (down, if negative). */
        fun step(steps: Int) = moveCursor { s ->
            val moved = Cursors.moved(s.cursor, steps)
            moved?.let(s::moveCursor)
            val limit = if (moved == null) "As ${if (steps > 0) "high" else "low"} as the cursor goes. " else ""
            limit + Cursors.describe(s.score, s.cursor)
        }

        /** The cursor on the staff [delta] staves down the score (up, if negative). */
        fun staff(delta: Int) = moveCursor { s ->
            val moved = Cursors.otherStaff(s.score, s.cursor, delta)
            moved?.let(s::moveCursor)
            val where = if (moved == null) {
                "No staff ${if (delta > 0) "below" else "above"}"
            } else {
                Cursors.staffName(s.score, s.cursor)
            }
            "$where. ${Cursors.describe(s.score, s.cursor)}"
        }

        /** Moves the cursor where [move] says, given the length entered, or says [end] if there's nowhere to go. */
        private fun along(move: (EditSession, Duration) -> Pair<InputCursor?, String>) {
            val duration = _state.value.inputDuration
            moveCursor { s ->
                val (to, end) = move(s, duration)
                if (to == null) {
                    "$end. ${Cursors.describe(s.score, s.cursor)}"
                } else {
                    s.moveCursor(Cursors.valid(s.score, to))
                    Cursors.describe(s.score, s.cursor)
                }
            }
        }
    }

    /** Placing notes and rests in Add mode by touch and stylus, and what the palette sets for it. */
    val touch = Touch()

    inner class Touch {
        /**
         * Places what the palette has chosen at ([x], [y]) on page [page], in staff spaces: a rest, if rests are
         * chosen; a note added to the chord there, if it's on a note; else a note at the nearest position.
         */
        fun placeAt(page: Int, x: Float, y: Float) {
            val s = _state.value
            val snapped = Snapping.at(s.score, s.layout, page, x, y, s.inputDuration)
            if (snapped == null) {
                val what = s.armed?.name ?: if (s.inputRest) "a rest" else "a note"
                _state.update { it.copy(status = "Tap on a staff to place $what there.") }
                return
            }
            s.armed?.let {
                arming.place(it, snapped)
                return
            }
            val edit = when {
                s.inputRest -> Entry.rest(snapped.cursor, s.inputDuration)
                snapped.note != null -> Entry.addAt(snapped.note!!, snapped.cursor.step)
                else -> Entry.note(snapped.cursor, s.inputDuration)
            }
            runEdit { it.perform(edit) }
        }

        /** What would be placed at ([x], [y]) on page [page], drawn as a ghost while a finger or pen is there. */
        fun ghostAt(page: Int, x: Float, y: Float): Ghost? {
            val s = _state.value
            val snapped = Snapping.at(s.score, s.layout, page, x, y, s.inputDuration) ?: return null
            val c = snapped.cursor
            val measures = s.score.parts.first().measures
            return Ghost(
                measures[c.measure.coerceAtMost(measures.lastIndex)].id,
                c.part,
                c.staff,
                c.tick,
                c.step,
                rest = s.inputRest && s.armed == null,
                chord = snapped.note != null && !s.inputRest && s.armed == null,
                sign = s.armed != null,
            )
        }

        /** Switches what tapping places between notes and rests; with a sign chosen, back to rests. */
        fun toggleRests() = _state.update {
            val rests = it.armed != null || !it.inputRest
            it.copy(inputRest = rests, armed = null, status = if (rests) "Placing rests" else "Placing notes")
        }

        /** For the view: placing by touch and stylus, in Add mode. */
        val placing = Placing(::ghostAt, ::placeAt)
    }

    /** Slurring the notes entered in Add mode, with `S`. */
    val slurring = Slurring()

    inner class Slurring {
        /**
         * Starts a slur at the note just entered, which the notes entered next join, or ends the slur being entered.
         * Made in turn with the edits, so it starts on the note typed just before it.
         */
        fun toggle() = moveCursor { s ->
            val note = Edits.selectedEvent(s.score, s.selection) as? NoteEvent
            when {
                _state.value.slurFrom != null -> {
                    _state.update { it.copy(slurFrom = null) }
                    "Slur ended"
                }

                note == null -> "Enter a note first. S then slurs the notes entered after it to it."

                else -> {
                    _state.update { it.copy(slurFrom = note.id) }
                    val name = s.describer.describe(s.selection.first()).substringBefore(",")
                    "Slur started on $name. The notes entered next are slurred; S again ends it."
                }
            }
        }
    }

    /** Entering hairpins in Add mode, with `<` and `>`. */
    val hairpinning = Hairpinning()

    inner class Hairpinning {
        /** What `<` (a [crescendo]) or `>` does, from the Dynamics panel: as the key does in the mode. */
        fun key(crescendo: Boolean) {
            if (_state.value.mode == EditMode.ADD) {
                toggle(crescendo)
            } else {
                editing.chosen { score, selection -> HairpinEdits.key(crescendo, score, selection) }
            }
        }

        /**
         * Starts a hairpin, a [crescendo] or a diminuendo, at the cursor, or ends the one being entered at the cursor
         * (whichever key ends it). Made in turn with the edits, so it starts and ends where the notes typed before it
         * left the cursor.
         */
        fun toggle(crescendo: Boolean) = runEdit { s ->
            toggleIn(s, crescendo, "Enter the notes under it, then press less than or greater than again to end it.")
        }

        /** Starts or ends a hairpin at [s]'s cursor, saying [then] what to do next when it starts one. */
        internal fun toggleIn(s: EditSession, crescendo: Boolean, then: String): String {
            val open = _state.value.hairpinFrom
            return if (open != null) {
                _state.update { it.copy(hairpinFrom = null) }
                s.perform(HairpinEdits.between(open.crescendo, open.from, s.cursor))
            } else {
                _state.update { it.copy(hairpinFrom = HairpinStart(crescendo, s.cursor)) }
                val what = HairpinNames.of(crescendo).replaceFirstChar { it.uppercase() }
                "$what started. $then"
            }
        }
    }

    /** Entering music in Add mode, at the input cursor. */
    val entering = Entering()

    inner class Entering {
        /**
         * Enters a note at the cursor: [step] in the octave nearest the note before, or at the cursor's pitch. A slur
         * being entered ends on it. Both are read in turn with the edits before it, so fast typing comes out right.
         */
        fun note(step: Step? = null) = enter { c, d -> Entry.note(c, d, step, _state.value.slurFrom) }

        fun rest() = enter { c, d -> Entry.rest(c, d) }

        /** Adds [step] above the chord just entered, or the cursor's pitch if null. */
        fun chord(step: Step? = null) = enter { c, _ -> Entry.addToChord(c, step) }

        /**
         * Enters a tuplet of [actual] rests at the cursor, in the time of the length picked, and picks its notes'
         * length, so the notes entered next fill it: a quarter's triplet, then triplet eighths.
         */
        fun tuplet(actual: Int) {
            val duration = _state.value.inputDuration
            runEdit { s -> arming.tupletIn(s, actual, duration) }
        }

        /** Enters notes [value] long from now on, without a dot; null for a sixty-fourth, which there's none of. */
        fun length(value: NoteValue?) = if (value == null) {
            _state.update { it.copy(status = NO_SIXTY_FOURTHS) }
        } else {
            setLength(Duration(value))
        }

        /** Adds a dot to the length entered, or takes it off. */
        fun dot() = setLength(_state.value.inputDuration.let { it.copy(dots = if (it.dots == 0) 1 else 0) })

        /** Twice or half the length entered, keeping a dot, for assistive technology, which has no number keys. */
        fun longer() = byValue(-1, "Whole notes are as long as notes go.")

        fun shorter() = byValue(1, "Thirty-second notes are as short as notes go.")

        /** The cursor's actions, offered to assistive technology on it. */
        val actions: List<ScoreAction> = listOf(
            ScoreAction("Next position", inputCursor::next),
            ScoreAction("Previous position", inputCursor::previous),
            ScoreAction("Move cursor up") { inputCursor.step(1) },
            ScoreAction("Move cursor down") { inputCursor.step(-1) },
            ScoreAction("Staff below") { inputCursor.staff(1) },
            ScoreAction("Staff above") { inputCursor.staff(-1) },
            ScoreAction("Place note here") { note() },
            ScoreAction("Place rest here", ::rest),
            ScoreAction("Add this pitch to the chord before") { chord() },
            ScoreAction("Enter a triplet here") { tuplet(TRIPLET) },
            ScoreAction("Start or end a slur") { slurring.toggle() },
            ScoreAction("Start or end a crescendo hairpin") { hairpinning.toggle(crescendo = true) },
            ScoreAction("Start or end a diminuendo hairpin") { hairpinning.toggle(crescendo = false) },
            ScoreAction("Longer notes", ::longer),
            ScoreAction("Shorter notes", ::shorter),
        )

        private fun byValue(by: Int, limit: String) {
            val d = _state.value.inputDuration
            val value = NoteValue.entries.getOrNull(d.value.ordinal + by)
            val next = value?.let { runCatching { Duration(it, d.dots) }.getOrNull() }
            if (next == null) _state.update { it.copy(status = limit) } else setLength(next)
        }

        private fun setLength(d: Duration) = _state.update {
            val kind = if (it.inputRest) "rests" else "notes"
            it.copy(
                inputDuration = d,
                armed = null,
                status = "${lengthName(d).replaceFirstChar(Char::uppercase)} $kind",
            )
        }

        /** Makes the edit [entry] gives for the cursor where the session has it, so fast typing enters in order. */
        private fun enter(entry: (InputCursor, Duration) -> Edit) {
            val duration = _state.value.inputDuration
            runEdit { it.perform(entry(it.cursor, duration)) }
        }
    }

    /** The sign chosen in Add mode's palette, and placing it. */
    val arming = Arming()

    inner class Arming {
        /** Chooses [armed] for taps and Enter to place, or, if it's chosen already, goes back to notes. */
        fun toggle(armed: Armed) {
            if (armed.same(_state.value.armed)) {
                disarm()
            } else {
                _state.update { it.copy(armed = armed, signPanel = null, status = armedStatus(armed)) }
            }
        }

        /** Goes back to placing notes or rests. */
        fun disarm() = _state.update {
            it.copy(armed = null, status = if (it.inputRest) "Placing rests" else "Placing notes")
        }

        /** Enter, or activating the cursor: places what's chosen at the cursor, a note if nothing is. */
        fun placeHere() {
            val armed = _state.value.armed
            if (armed == null) entering.note() else place(armed, null)
        }

        /** Places [armed] where [tapped] is, moving the cursor there, or at the cursor if null. */
        internal fun place(armed: Armed, tapped: Snapped?) {
            val duration = _state.value.inputDuration
            runEdit { s ->
                tapped?.let { s.moveCursor(it.cursor) }
                when (armed) {
                    is Armed.Sign -> s.perform(armed.make(s.cursor))

                    is Armed.Mark -> onEvent(s, armed.name) { score, selection ->
                        ArticulationEdits.toggle(armed.mark, score, selection)
                    }

                    is Armed.Roll -> onEvent(s, armed.name) { score, selection ->
                        ArpeggioEdits.toggle(armed.arpeggio, score, selection)
                    }

                    is Armed.Line -> onEvent(s, armed.name) { score, selection ->
                        GlideEdits.toggle(armed.glide, score, selection)
                    }

                    is Armed.Hairpin -> hairpinning.toggleIn(s, armed.crescendo, HAIRPIN_END)

                    is Armed.Tuplet -> tupletIn(s, armed.actual, duration).also {
                        _state.update { it.copy(armed = null) }
                    }
                }
            }
        }

        /**
         * Enters a tuplet of [actual] at [s]'s cursor in the time of [duration], and picks its notes'
         * length: for the keys, the cursor's action, and a triplet chosen in the palette.
         */
        internal fun tupletIn(s: EditSession, actual: Int, duration: Duration): String {
            val unit = TupletEdits.tupletFor(duration.plain, actual)?.let { Duration(it.unit) }
            val before = s.score
            val said = s.perform(TupletEdits.enter(s.cursor, duration, actual))
            if (unit != null && s.score !== before) _state.update { it.copy(inputDuration = unit) }
            return said
        }

        /**
         * Puts the sign called [name] on the note or rest at the cursor, which it selects, or takes it off: the edit
         * [toggle] gives for it.
         */
        private fun onEvent(s: EditSession, name: String, toggle: EditChoice): String {
            val event = Cursors.eventAt(s.score, s.cursor)
                ?: return "Tap a note to put a $name on it, or move the cursor to one."
            s.select(setOf(ElementRef.EventRef(event.id)))
            return s.perform(toggle(s.score, s.selection))
        }
    }

    /** Moving the selection through the score in reading order, from the keyboard. */
    val selector = Selector()

    inner class Selector {
        /** Moves the selection [delta] symbols along the reading order. */
        fun move(delta: Int) = update { s ->
            val order = s.layout.navigationOrder
            if (order.isEmpty()) return@update s
            val current = s.selection.firstOrNull()?.let(order::indexOf) ?: -1
            val target = when {
                current < 0 -> if (delta > 0) 0 else order.lastIndex
                else -> current + delta
            }
            when {
                target < 0 -> s.copy(status = "Start of score. ${describe(order.first())}")
                target > order.lastIndex -> s.copy(status = "End of score. ${describe(order.last())}")
                else -> s.selecting(order[target], ::describe)
            }
        }

        fun first() = update { s ->
            s.layout.navigationOrder.firstOrNull()?.let { s.selecting(it, ::describe) } ?: s
        }

        fun last() = update { s ->
            s.layout.navigationOrder.lastOrNull()?.let { s.selecting(it, ::describe) } ?: s
        }

        fun clear() = update { it.copy(selection = emptySet(), status = "Nothing selected") }

        /** Says the selection's verse as words, to the end of its line of music ([VerseReading]). */
        fun readVerse() = update { it.copy(status = VerseReading.of(it.score, it.layout, it.selection, describer)) }
    }

    /** Shown when a key only works in Edit mode, saying [what] ("Moving between symbols") needs it. */
    fun explainNeedsEditMode(what: String) = _state.update {
        it.copy(status = "$what works in Edit mode. Press Control E to switch.")
    }

    companion object {
        /** How long after an edit a draft is kept, in milliseconds: soon, but not after every keystroke. */
        private const val DRAFT_DELAY_MS = 3000L

        /** The name a score is saved as: its file's name, or its title, with [extension] (".musicxml"). */
        internal fun suggestedName(state: EditorUiState, extension: String): String {
            val base = state.fileName?.takeIf { it != UNTITLED }?.substringBeforeLast('.')
                ?: state.score.metadata.title.ifBlank { UNTITLED }
            return base + extension
        }

        /**
         * What's said when [new] starts: "New piano score, 16 empty measures." or "New score, Sonata, for violin and
         * piano, 32 empty measures."
         */
        internal fun newStatus(new: NewScore): String {
            val names = new.instruments.map { it.name.lowercase() }.distinct()
            val instruments = if (names.size ==
                1
            ) {
                names.single()
            } else {
                names.dropLast(1).joinToString() + " and " + names.last()
            }
            val measures = if (new.measures == 1) "1 empty measure" else "${new.measures} empty measures"
            val title = new.title.trim()
            return if (title.isEmpty()) {
                "New $instruments score, $measures."
            } else {
                "New score, $title, for $instruments, $measures."
            }
        }

        const val CONTINUOUS_VIEW = "Continuous view: the music on one line, scrolled sideways."
        const val PAGE_VIEW = "Page view."

        /** The name of a new score, until it's saved with one. */
        const val UNTITLED = "Untitled score"

        /** What to do next, once a hairpin chosen in the palette has started. */
        const val HAIRPIN_END = "Tap where it ends, or press Enter there."

        /** What tapping does in Add mode, until placing notes by touch arrives. */
        const val TAP_IN_ADD_MODE = "Tap a note or rest to move the cursor there. Placing notes by touch comes later."

        const val NO_SIXTY_FOURTHS = "Sixty-fourth notes aren't available yet. The shortest is a thirty-second, key 2."
    }
}

/** This state with [ref] selected (or nothing, if null), and the status line saying so. */
private fun EditorUiState.selecting(ref: ElementRef?, describe: (ElementRef) -> String): EditorUiState =
    if (ref == null) {
        copy(selection = emptySet(), status = "Nothing selected")
    } else {
        copy(selection = setOf(ref), status = "Selected ${describe(ref)}")
    }

/** "quarter", "dotted eighth": how long the notes Add mode enters are. */
internal fun lengthName(d: Duration): String = Descriptions.durationValue(d)

/** "Opened Sonata: 2 parts, 48 measures.", and whether some of it can't be shown. */
private fun openedStatus(opened: OpenResult.Opened): String {
    fun count(n: Int, noun: String) = "$n ${if (n == 1) noun else noun + "s"}"
    val parts = opened.score.parts.size
    val measures = opened.score.parts.maxOfOrNull { it.measures.size } ?: 0
    val title = opened.score.metadata.title.ifBlank { opened.name }
    val notice = if (opened.warnings.isEmpty()) "" else " $NOT_ALL_SHOWN"
    return "Opened $title: ${count(parts, "part")}, ${count(measures, "measure")}.$notice"
}

private const val NOT_ALL_SHOWN = "Some of it can't be shown yet: see the notice above the score."

/** A wish to save the score as a new file, named [name] to start with: compressed MusicXML if [compressed]. */
data class SaveAsRequest(val name: String, val compressed: Boolean)

/** What the user wants to do that leaves the score: start a new one, open a file, or close soscore. */
enum class Leaving {
    NEW,
    OPEN,
    CLOSE,

    /** Opening a file another app asked soscore to open. */
    RECEIVED,
}

/** Lists a file just opened or saved in the Library: at [uri], named [name], titled [title], looking like [layout]. */
fun interface RecentRecorder {
    suspend fun record(uri: String, name: String, title: String, layout: ScoreLayout)
}
