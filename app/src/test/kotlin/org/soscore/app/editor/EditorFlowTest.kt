package org.soscore.app.editor

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.KeyInjectionScope
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.withKeyDown
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.soscore.layout.AttributeKind
import org.soscore.layout.ElementRef
import org.soscore.layout.HitTarget
import org.soscore.layout.Rect
import org.soscore.model.Articulation
import org.soscore.model.Barline
import org.soscore.model.DirectionContent
import org.soscore.model.Duration
import org.soscore.model.DynamicMark
import org.soscore.model.NoteEvent
import org.soscore.model.NoteValue
import org.soscore.model.Pitch
import org.soscore.model.Step
import org.soscore.model.Tuplet
import org.soscore.render.ScoreTap

/**
 * The editor's flows, driven as a person would, through its buttons, palette, inspector and keys, on a tablet-sized
 * screen: starting a score, entering notes, changing them, undoing, the menu, ranges and measures. Each waits for
 * the status line, which screen readers announce, to say what was done.
 */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w1280dp-h800dp-land")
class EditorFlowTest {
    @get:Rule
    val compose = createComposeRule()

    private val viewModel = EditorViewModel()

    @Before
    fun start() {
        compose.setContent { EditorScreen(viewModel = viewModel) }
        compose.onNodeWithText("File").performClick()
        compose.onNodeWithText("New score").performClick()
        compose.onNodeWithText("Create score").performClick()
        status("New piano score")
    }

    private fun status(text: String) = compose.waitUntil(TIMEOUT) {
        compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty()
    }

    /** Types on the score, which takes the keys while it has focus, as it does when the editor opens. */
    private fun keys(block: KeyInjectionScope.() -> Unit) {
        val score = compose.onNodeWithContentDescription("Sheet music")
        score.requestFocus()
        score.performKeyInput(block)
    }

    private val firstEvents get() = viewModel.state.value.score.parts[0].measures[0].staves[0].events

    /** Enters C, D, E and F in quarters, in Add mode, from the keyboard. */
    private fun enterFourNotes() {
        compose.onNodeWithText("Add").performClick()
        status("Add mode")
        for (key in listOf(Key.C, Key.D, Key.E, Key.F)) keys { pressKey(key) }
        status("Entered. F 5, quarter note")
        compose.onNodeWithText("Edit").performClick()
        status("Edit mode")
    }

    /** Moves the selection right until a note or rest is selected. */
    private fun selectFirstNote() {
        repeat(MAX_STEPS) {
            val selected = viewModel.state.value.selection.firstOrNull()
            if (selected is ElementRef.NoteRef || selected is ElementRef.EventRef) return
            keys { pressKey(Key.DirectionRight) }
            compose.waitForIdle()
        }
        error("No note was reached")
    }

    @Test
    fun `notes are entered from the keyboard in Add mode`() {
        enterFourNotes()
        val pitches = firstEvents.map { (it as NoteEvent).notes.single().pitch.step }
        assertEquals(listOf(Step.C, Step.D, Step.E, Step.F), pitches)
    }

    @Test
    fun `a triplet is entered from the keyboard in Add mode, and its notes entered into it`() {
        compose.onNodeWithText("Add").performClick()
        status("Add mode")
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.Three) } }
        status("Entered a triplet of eighths")
        assertEquals(Duration.EIGHTH, viewModel.state.value.inputDuration, "its notes' length is picked")
        for (key in listOf(Key.C, Key.D, Key.E)) keys { pressKey(key) }
        status("Entered. E 5, triplet eighth note")
        val triplet = Duration(NoteValue.EIGHTH, tuplet = Tuplet.triplet(NoteValue.EIGHTH))
        assertEquals(List(3) { triplet }, firstEvents.take(3).map { it.duration })
    }

    @Test
    fun `in Add mode S starts a slur the notes entered next join, and S again ends it`() {
        compose.onNodeWithText("Add").performClick()
        status("Add mode")
        // Typed straight on, as fast as the keys go: each is made in turn.
        for (key in listOf(Key.C, Key.S, Key.D, Key.E)) keys { pressKey(key) }
        status("Entered, slurred. E 5, quarter note, slur ends")
        keys { pressKey(Key.S) }
        status("Slur ended")
        keys { pressKey(Key.F) }
        status("Entered. F 5")
        val notes = firstEvents.map { it as NoteEvent }
        assertEquals(notes[2].id, notes[0].slurTo)
        assertEquals(listOf(null, null, null), notes.drop(1).map { it.slurTo })
    }

    @Test
    fun `in Edit mode S slurs a note to the next and extends it, Shift S shortens it, and the palette removes it`() {
        enterFourNotes()
        selectFirstNote()
        keys { pressKey(Key.S) }
        status("Slurred to D 5")
        keys { pressKey(Key.S) }
        status("Slur extended to E 5")
        keys { withKeyDown(Key.ShiftLeft) { pressKey(Key.S) } }
        status("Slur shortened to D 5")
        val first = firstEvents.first() as NoteEvent
        assertEquals(firstEvents[1].id, first.slurTo)
        compose.onNodeWithContentDescription("Slur").performClick()
        status("Removed the slur")
        assertEquals(null, (firstEvents.first() as NoteEvent).slurTo)
    }

    @Test
    fun `in Add mode Shift P puts a staccato on the note just entered, and Shift H a fermata`() {
        compose.onNodeWithText("Add").performClick()
        status("Add mode")
        keys { pressKey(Key.C) }
        status("Entered. C 5")
        keys { withKeyDown(Key.ShiftLeft) { pressKey(Key.P) } }
        status("Added staccato")
        keys { withKeyDown(Key.ShiftLeft) { pressKey(Key.H) } }
        status("Added fermata")
        keys { pressKey(Key.D) }
        status("Entered. D 5")
        assertEquals(setOf(Articulation.STACCATO, Articulation.FERMATA), firstEvents[0].articulations)
        assertEquals(emptySet(), firstEvents[1].articulations)
    }

    @Test
    fun `in Edit mode the keys and the articulations panel put marks on a note and take them off`() {
        enterFourNotes()
        selectFirstNote()
        keys { withKeyDown(Key.ShiftLeft) { pressKey(Key.V) } }
        status("Added accent")
        keys { withKeyDown(Key.ShiftLeft) { pressKey(Key.O) } }
        status("Added marcato")
        assertEquals(setOf(Articulation.MARCATO), firstEvents[0].articulations, "marcato replaces the accent")
        // The panel shows which the note has, as checkboxes, and takes one off.
        compose.onNodeWithContentDescription("Articulations…").performClick()
        compose.onNode(hasContentDescription("Marcato") and isToggleable()).assertIsOn()
        compose.onNode(hasContentDescription("Tenuto") and isToggleable()).assertIsOff().performClick()
        status("Added tenuto")
        compose.onNodeWithContentDescription("Articulations…").performClick()
        compose.onNode(hasContentDescription("Marcato") and isToggleable()).performClick()
        status("Removed marcato")
        assertEquals(setOf(Articulation.TENUTO), firstEvents[0].articulations)
        // Spoken with the note, and in its menu of actions, to take it off.
        assertEquals(
            "C 5, quarter note, tenuto, beat 1, measure 1",
            viewModel.describe(viewModel.state.value.selection.first()),
        )
        val actions = viewModel.editing.actionsFor(viewModel.state.value.selection.first()).map { it.label }
        assertEquals(true, "Remove tenuto" in actions && "Articulations…" in actions, actions.toString())
    }

    private val firstDirections get() = viewModel.state.value.score.parts[0].measures[0].directions

    @Test
    fun `in Edit mode less than adds a crescendo to the next note, lengthens it, and Alt Shift left shortens it`() {
        enterFourNotes()
        selectFirstNote()
        keys { withKeyDown(Key.ShiftLeft) { pressKey(Key.Comma) } }
        status("Added. crescendo hairpin, beat 1, measure 1, to beat 2, measure 1")
        keys { withKeyDown(Key.ShiftLeft) { pressKey(Key.Comma) } }
        status("Lengthened. crescendo hairpin, beat 1, measure 1, to beat 3, measure 1")
        keys { withKeyDown(Key.AltLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.DirectionLeft) } } }
        status("Shortened. crescendo hairpin, beat 1, measure 1, to beat 2, measure 1")
        keys { withKeyDown(Key.ShiftLeft) { pressKey(Key.Period) } }
        status("Changed. diminuendo hairpin")
        val q = Duration.QUARTER.ticks
        assertEquals(listOf(DirectionContent.Hairpin(false, q)), firstDirections.map { it.content })
        val actions = viewModel.editing.actionsFor(viewModel.state.value.selection.first()).map { it.label }
        assertEquals(true, "Lengthen hairpin" in actions && "Remove" in actions, actions.toString())
    }

    @Test
    fun `in Add mode less than starts a hairpin at the cursor, and again ends it there`() {
        compose.onNodeWithText("Add").performClick()
        status("Add mode")
        keys { withKeyDown(Key.ShiftLeft) { pressKey(Key.Comma) } }
        status("Crescendo hairpin started")
        for (key in listOf(Key.C, Key.D, Key.E)) keys { pressKey(key) }
        keys { withKeyDown(Key.ShiftLeft) { pressKey(Key.Comma) } }
        status("Added crescendo hairpin, beat 1, measure 1, to beat 4, measure 1")
        assertEquals(
            listOf(DirectionContent.Hairpin(true, 3 * Duration.QUARTER.ticks)),
            firstDirections.map {
                it.content
            },
        )
    }

    @Test
    fun `a first ending is added from the barlines panel, read as a symbol, and deleted`() {
        enterFourNotes()
        selectFirstNote()
        compose.onNodeWithContentDescription("Barlines and endings…").performClick()
        compose.onNodeWithContentDescription("First ending").performClick()
        status("Added a first ending, with an end repeat. first ending, measure 1")
        val measure = viewModel.state.value.score.parts[0].measures[0]
        assertEquals(listOf(1), measure.ending?.numbers)
        keys { pressKey(Key.Delete) }
        status("Removed the first ending")
        assertEquals(null, viewModel.state.value.score.parts[0].measures[0].ending)
    }

    @Test
    fun `a dynamic's menu changes and removes it, and an ending's removes it`() {
        enterFourNotes()
        selectFirstNote()
        keys { withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.D) } } }
        compose.onNodeWithContentDescription("forte").performClick()
        status("Added. forte")
        val forte = viewModel.state.value.selection.single()
        assertEquals(listOf(CHANGE_DYNAMIC, "Remove", "Play from here"), viewModel.menus.items(forte).map { it.label })
        // A long press on it opens the menu, as on a note.
        compose.runOnIdle { viewModel.menus.openAt(ScoreTap(0, 0f, 0f, HitTarget(forte, Rect(0f, 0f, 1f, 1f)))) }
        compose.onNodeWithText(CHANGE_DYNAMIC).performClick()
        compose.waitUntil(TIMEOUT) {
            compose.onAllNodes(hasContentDescription("piano")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("piano").performClick()
        status("Replaced")
        assertEquals(listOf(DirectionContent.Dynamic(DynamicMark.P)), firstDirections.map { it.content })
        keys { withKeyDown(Key.ShiftLeft) { pressKey(Key.F10) } }
        compose.onAllNodesWithText("Remove").onLast().performClick()
        compose.runOnIdle { assertEquals(emptyList(), firstDirections) }

        selectFirstNote()
        compose.onNodeWithContentDescription("Barlines and endings…").performClick()
        compose.onNodeWithContentDescription("First ending").performClick()
        status("Added a first ending, with an end repeat. first ending, measure 1")
        val ending = viewModel.state.value.selection.single()
        assertEquals(listOf("Remove", "Play from here"), viewModel.menus.items(ending).map { it.label })
        keys { withKeyDown(Key.ShiftLeft) { pressKey(Key.F10) } }
        compose.onAllNodesWithText("Remove").onLast().performClick()
        status("Removed the first ending")
    }

    @Test
    fun `a range's menu opens the articulations panel, whose choice goes on every note in the range`() {
        enterFourNotes()
        selectFirstNote()
        val note = viewModel.state.value.selection.single()
        compose.runOnIdle { viewModel.menus.items(note).single { it.label == "Select this measure" }.run() }
        status("Selected measure 1")
        val range = viewModel.state.value.selection.first()
        assertIs<ElementRef.RangeRef>(range)
        compose.runOnIdle { viewModel.menus.items(range).single { it.label == ARTICULATIONS }.run() }
        compose.onNodeWithContentDescription("Staccato").performClick()
        status("Added staccato")
        compose.runOnIdle {
            assertEquals(List(4) { setOf(Articulation.STACCATO) }, firstEvents.map { it.articulations })
        }
    }

    @Test
    fun `a barline's menu changes it from the barline panel, and the first clef's can't remove it`() {
        enterFourNotes()
        selectFirstNote()
        compose.onNodeWithContentDescription("Barlines and endings…").performClick()
        compose.onNodeWithContentDescription("Final barline").performClick()
        // Waiting on the status line, as waiting on the score itself can time out on a slow machine.
        status("Changed the barline. final barline, end of measure 1")
        compose.runOnIdle { assertEquals(Barline.FINAL, viewModel.state.value.score.parts[0].measures[0].endBarline) }
        // The arrows reach it after the measure's notes.
        repeat(MAX_STEPS) {
            if (viewModel.state.value.selection.singleOrNull() !is ElementRef.BarlineRef) {
                keys { pressKey(Key.DirectionRight) }
                compose.waitForIdle()
            }
        }
        val barline = viewModel.state.value.selection.single()
        assertEquals(
            listOf("Change barline…", "Remove", "Play from here"),
            viewModel.menus.items(barline).map { it.label },
        )
        keys { withKeyDown(Key.ShiftLeft) { pressKey(Key.F10) } }
        compose.onNodeWithText("Change barline…").performClick()
        compose.waitUntil(TIMEOUT) {
            compose.onAllNodes(hasContentDescription("Double barline")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("Double barline").performClick()
        status("Changed the barline. double barline, end of measure 1")
        compose.runOnIdle { assertEquals(Barline.DOUBLE, viewModel.state.value.score.parts[0].measures[0].endBarline) }

        val first = viewModel.state.value.score.parts[0].measures[0].id
        val clef = viewModel.menus.items(ElementRef.AttributeRef(first, AttributeKind.CLEF))
        assertEquals(listOf("Change clef…", "Remove", "Play from here"), clef.map { it.label })
        assertEquals(false, clef.single { it.label == "Remove" }.enabled, "a score's first clef stays")
    }

    @Test
    fun `the input cursor offers assistive technology a triplet, as Control 3 does`() {
        compose.onNodeWithText("Add").performClick()
        status("Add mode")
        viewModel.entering.actions.single { it.label == "Enter a triplet here" }.perform()
        status("Entered a triplet of eighths")
        assertEquals(Tuplet.triplet(NoteValue.EIGHTH), firstEvents.first().duration.tuplet)
    }

    @Test
    fun `Control 3 makes the selected note a triplet, and the palette's button removes it`() {
        enterFourNotes()
        selectFirstNote()
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.Three) } }
        status("Made a triplet of eighths")
        assertEquals(Tuplet.triplet(NoteValue.EIGHTH), firstEvents.first().duration.tuplet)
        compose.onNodeWithContentDescription("Remove triplet").performClick()
        status("Removed the triplet. It's one quarter note now")
        assertEquals(Duration.QUARTER, firstEvents.first().duration)
        compose.onNodeWithContentDescription("Make triplet").assertExists()
    }

    @Test
    fun `the palette changes the selected note's length, and undo takes it back`() {
        enterFourNotes()
        selectFirstNote()
        compose.onNodeWithContentDescription("Eighth note").performClick()
        status("Changed to an eighth note")
        assertEquals(NoteValue.EIGHTH, firstEvents.first().duration.value)
        compose.onNode(hasContentDescription("Undo change length to eighth")).performClick()
        status("Undid change length to eighth")
        assertEquals(NoteValue.QUARTER, firstEvents.first().duration.value)
    }

    @Test
    fun `the inspector changes the selected note's octave`() {
        enterFourNotes()
        selectFirstNote()
        compose.onNodeWithContentDescription("Octave, 5").performClick()
        compose.onNodeWithContentDescription("4").performClick()
        status("Changed to C 4")
        assertEquals(Pitch(Step.C, 4), (firstEvents.first() as NoteEvent).notes.single().pitch)
    }

    @Test
    fun `the menu opens from the keyboard and makes a note longer`() {
        enterFourNotes()
        selectFirstNote()
        keys { withKeyDown(Key.ShiftLeft) { pressKey(Key.F10) } }
        compose.onNodeWithText("Make longer").performClick()
        status("Changed to a half note")
        assertEquals(NoteValue.HALF, firstEvents.first().duration.value)
    }

    @Test
    fun `a hairpin's menu lengthens, shortens and reverses it`() {
        enterFourNotes()
        selectFirstNote()
        keys { withKeyDown(Key.ShiftLeft) { pressKey(Key.Comma) } }
        status("Added. crescendo hairpin, beat 1, measure 1, to beat 2, measure 1")
        val menu = { label: String ->
            keys { withKeyDown(Key.ShiftLeft) { pressKey(Key.F10) } }
            compose.onNodeWithText(label).performClick()
        }
        menu("Lengthen hairpin")
        status("Lengthened. crescendo hairpin, beat 1, measure 1, to beat 3, measure 1")
        menu("Shorten hairpin")
        status("Shortened. crescendo hairpin, beat 1, measure 1, to beat 2, measure 1")
        menu("Change to diminuendo hairpin")
        status("Changed. diminuendo hairpin")
        assertEquals(
            listOf(DirectionContent.Hairpin(false, Duration.QUARTER.ticks)),
            firstDirections.map {
                it.content
            },
        )
        val ref = viewModel.state.value.selection.single()
        val items = viewModel.menus.items(ref).map { it.label }
        assertEquals(
            listOf("Lengthen hairpin", "Shorten hairpin", "Change to crescendo hairpin", "Remove", "Play from here"),
            items,
        )
        // A long press on it, as on a note, opens the same menu.
        compose.runOnIdle {
            viewModel.menus.close()
            viewModel.menus.openAt(ScoreTap(0, 0f, 0f, HitTarget(ref, Rect(0f, 0f, 1f, 1f))))
        }
        assertEquals(ref, viewModel.state.value.menu?.ref)
    }

    @Test
    fun `a range is selected with Shift and the arrows, and its notes made eighths`() {
        enterFourNotes()
        selectFirstNote()
        keys { withKeyDown(Key.ShiftLeft) { pressKey(Key.DirectionRight) } }
        status("Selected measure 1, Piano, upper staff")
        keys { pressKey(Key.Four) }
        status("Changed the notes and rests")
        assertEquals(List(4) { NoteValue.EIGHTH }, firstEvents.filterIsInstance<NoteEvent>().map { it.duration.value })
    }

    @Test
    fun `measures are added, inserted and deleted from the keyboard`() {
        val measures = { viewModel.state.value.score.parts[0].measures.size }
        val start = measures()
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.B) } }
        status("Added a measure at the end")
        assertEquals(start + 1, measures())
        selectFirstNote()
        keys { pressKey(Key.Insert) }
        status("Inserted a measure")
        assertEquals(start + 2, measures())
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.Delete) } }
        status("Deleted measure 1")
        assertEquals(start + 1, measures())
    }

    @Test
    fun `in Add mode the inspector changes the selected dynamic, not one at the cursor`() {
        compose.onNodeWithText("Add").performClick()
        status("Add mode")
        keys { pressKey(Key.C) }
        keys { pressKey(Key.D) }
        status("Entered. D 5")
        // A forte at the cursor, on beat 3: it's selected.
        keys { withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.D) } } }
        compose.onNodeWithContentDescription("forte").performClick()
        status("Forte chosen")
        keys { pressKey(Key.Enter) }
        status("Added. forte, beat 3")
        // The cursor moves back to beat 2; the forte stays selected, and the inspector shows it.
        keys { pressKey(Key.DirectionLeft) }
        // The inspector shows the forte once the selection has settled.
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Dynamic, Forte").performClick()
        // The menu opens in a window of its own, a moment later.
        compose.waitUntil(TIMEOUT) {
            compose.onAllNodes(hasContentDescription("piano")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithContentDescription("piano").performClick()
        status("Replaced")
        val directions = viewModel.state.value.score.parts[0].measures[0].directions
        assertEquals(1, directions.size)
        assertEquals(2 * NoteValue.QUARTER.ticks, directions.single().offset)
        assertEquals(
            org.soscore.model.DirectionContent.Dynamic(org.soscore.model.DynamicMark.P),
            directions.single().content,
        )
    }

    /** Taps the first staff where a note [ticks] into the first measure at staff position [step] would go. */
    private fun tap(ticks: Int, step: Int = 4) = compose.runOnIdle {
        val s = viewModel.state.value
        val point = s.layout.pointAt(s.score.parts[0].measures[0].id, 0, 0, ticks)!!
        viewModel.touch.placeAt(point.page, point.x + HALF_NOTEHEAD, point.staff.yOf(step))
    }

    @Test
    fun `in Add mode a dynamic chosen in the palette is placed by each tap on the staff, until a length is`() {
        compose.onNodeWithText("Add").performClick()
        status("Add mode")
        for (key in listOf(Key.C, Key.D, Key.E, Key.F)) keys { pressKey(key) }
        status("Entered. F 5")
        compose.onNodeWithContentDescription("Dynamics…").performClick()
        compose.onNodeWithContentDescription("forte").performClick()
        status("Forte chosen. Tap the score to place it there")
        assertEquals(emptyList(), firstDirections, "choosing it places nothing yet")
        compose.onNodeWithContentDescription("Dynamics…")
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "forte chosen"))
        // The top bar says what a tap places now, in place of the note length.
        compose.onNodeWithText("Forte").assertExists()
        tap(2 * Duration.QUARTER.ticks)
        status("Added. forte, beat 3")
        tap(0)
        status("Added. forte, beat 1")
        assertEquals(listOf(0, 2 * Duration.QUARTER.ticks), firstDirections.map { it.offset }.sorted())
        compose.onNodeWithContentDescription("Quarter note").performClick()
        status("Quarter notes")
        assertEquals(null, viewModel.state.value.armed)
        // A tap above the D adds an F to it, as a chord, as taps do without a sign chosen.
        tap(Duration.QUARTER.ticks, step = 8)
        status("Added F 5 to the chord")
        compose.runOnIdle {
            assertEquals(2, (firstEvents[1] as NoteEvent).notes.size)
            assertEquals(2, firstDirections.size)
        }
    }

    @Test
    fun `in Add mode a hairpin chosen in the palette starts at one tap and ends at the next`() {
        compose.onNodeWithText("Add").performClick()
        status("Add mode")
        for (key in listOf(Key.C, Key.D, Key.E, Key.F)) keys { pressKey(key) }
        status("Entered. F 5")
        compose.onNodeWithContentDescription("Dynamics…").performClick()
        compose.onNodeWithContentDescription("Diminuendo hairpin").performClick()
        status("Diminuendo hairpin chosen")
        tap(0)
        status("Diminuendo hairpin started. Tap where it ends")
        tap(3 * Duration.QUARTER.ticks)
        status("Added diminuendo hairpin")
        assertEquals(
            listOf(DirectionContent.Hairpin(false, 3 * Duration.QUARTER.ticks)),
            firstDirections.map { it.content },
        )
    }

    @Test
    fun `in Add mode Enter puts the staccato chosen on the note at the cursor, and Escape goes back to notes`() {
        compose.onNodeWithText("Add").performClick()
        status("Add mode")
        keys { pressKey(Key.C) }
        keys { pressKey(Key.D) }
        status("Entered. D 5")
        keys { pressKey(Key.DirectionLeft) }
        keys { withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.A) } } }
        compose.onNodeWithContentDescription("Staccato").performClick()
        status("Staccato chosen")
        keys { pressKey(Key.Enter) }
        status("Added staccato")
        compose.runOnIdle { assertEquals(setOf(Articulation.STACCATO), firstEvents[1].articulations) }
        keys { pressKey(Key.Escape) }
        status("Placing notes")
        assertEquals(null, viewModel.state.value.armed)
    }

    /** The palette's Triplet switch, not the top bar's word for what a tap places. */
    private fun tripletSwitch() = compose.onNode(hasContentDescription("Triplet") and isToggleable())

    @Test
    fun `in Add mode the triplet button chooses a triplet, which a tap places, then goes back to notes`() {
        compose.onNodeWithText("Add").performClick()
        status("Add mode")
        tripletSwitch().performClick()
        status("Triplet chosen")
        tripletSwitch().assertIsOn()
        compose.onNode(hasText("Triplet") and !isToggleable()).assertExists()
        tap(0)
        status("Entered a triplet of eighths")
        compose.runOnIdle { assertEquals(null, viewModel.state.value.armed) }
        tripletSwitch().assertIsOff()
    }

    @Test
    fun `a text mark's menu opens the text dialog filled with its text, which changes it`() {
        enterFourNotes()
        selectFirstNote()
        keys { withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.X) } } }
        compose.onNodeWithContentDescription("dolce").performClick()
        status("Added. text, dolce")
        keys { withKeyDown(Key.ShiftLeft) { pressKey(Key.F10) } }
        compose.onNodeWithText(CHANGE_TEXT).performClick()
        compose.onNodeWithText("Change").assertExists()
        // The dialog's field, the last that takes text (the inspector has one too), holds the text.
        val field = compose.onAllNodes(hasSetTextAction()).onLast()
        field.assertTextContains("dolce")
        field.performTextReplacement("dolcissimo")
        compose.onNodeWithText("Change").performClick()
        // Waiting on the status line, as waiting on the score itself can time out on a slow machine.
        status("Replaced. text, dolcissimo")
        compose.runOnIdle {
            assertEquals(listOf(DirectionContent.Text("dolcissimo")), firstDirections.map { it.content })
        }
    }

    @Test
    fun `a focused text field keeps its own clipboard and undo keys, and the score keeps the rest`() {
        compose.onNodeWithText("Add").performClick()
        status("Add mode")
        keys { pressKey(Key.C) }
        status("Entered. C 5")
        keys { pressKey(Key.DirectionLeft) }
        keys { withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.X) } } }
        compose.onNodeWithContentDescription("dolce").performClick()
        status("Dolce chosen")
        keys { pressKey(Key.Enter) }
        status("Added. text, dolce")
        val field = compose.onNode(hasSetTextAction())
        field.performClick()
        field.performKeyInput {
            withKeyDown(Key.CtrlLeft) {
                pressKey(Key.A)
                pressKey(Key.C)
                pressKey(Key.V)
                pressKey(Key.Z)
            }
        }
        compose.waitForIdle()
        // None of them reached the score: nothing copied, pasted or undone there.
        val state = viewModel.state.value
        assertEquals(false, state.canPaste)
        assertEquals("Add text", state.undoName)
        assertEquals(1, state.score.parts[0].measures[0].directions.size)
        // On the score, Control C still copies.
        compose.onNodeWithText("Edit").performClick()
        status("Edit mode")
        selectFirstNote()
        keys { withKeyDown(Key.CtrlLeft) { pressKey(Key.C) } }
        status("Copied the note")
    }

    @Test
    fun `the inspector keeps a tempo's beat when only its text changes`() {
        compose.onNodeWithText("Add").performClick()
        status("Add mode")
        keys { pressKey(Key.C) }
        keys { pressKey(Key.DirectionLeft) }
        keys { withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.M) } } }
        compose.onNodeWithContentDescription("Allegro, quarter note equals 130").performClick()
        status("Allegro, quarter note equals 130 chosen")
        keys { pressKey(Key.Enter) }
        status("Added. tempo, Allegro")
        // A dotted-quarter beat, as an imported mark might have.
        compose.onNodeWithContentDescription("Beat, Quarter").performClick()
        compose.onNodeWithContentDescription("Dotted quarter").performClick()
        compose.onNodeWithText("Change tempo").performClick()
        status("Replaced. tempo, Allegro, dotted quarter note equals 130")
        // Only the text changes: the beat and speed stay.
        compose.onNode(hasSetTextAction() and hasText("Allegro")).performTextReplacement("Vivace")
        compose.onNodeWithText("Change tempo").performClick()
        status("Replaced. tempo, Vivace, dotted quarter note equals 130")
        val tempo = viewModel.state.value.score.parts[0].measures[0].directions.single().content
        assertEquals(
            org.soscore.model.DirectionContent.Tempo(
                "Vivace",
                org.soscore.model.Duration(NoteValue.QUARTER, 1),
                130,
            ),
            tempo,
        )
    }

    private companion object {
        /** How far right of a note's column a tap lands on its head, as the snapping expects. */
        const val HALF_NOTEHEAD = 0.6f

        const val TIMEOUT = 10_000L
        const val MAX_STEPS = 20
    }
}
