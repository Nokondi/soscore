package org.soscore.app.editor

import android.graphics.Paint
import android.graphics.Rect as AndroidRect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.collapse
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.expand
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.res.ResourcesCompat
import org.soscore.editing.ArpeggioEdits
import org.soscore.editing.ArticulationEdits
import org.soscore.editing.Edits
import org.soscore.editing.GlideEdits
import org.soscore.editing.LengthEdits
import org.soscore.editing.NoteEdits
import org.soscore.editing.SelectionSummary
import org.soscore.editing.SlurEdits
import org.soscore.editing.TupletEdits
import org.soscore.layout.Descriptions
import org.soscore.layout.ElementRef
import org.soscore.layout.TupletNames
import org.soscore.model.Arpeggio
import org.soscore.model.Articulation
import org.soscore.model.Glide
import org.soscore.model.NoteValue
import org.soscore.model.Pitch

/**
 * What the palette shows: in Add mode, what's entered (its length, dot, and notes or rests); in Edit mode, what's
 * selected, whose length, dot and kind the palette changes, or nothing, when its buttons are greyed out.
 */
internal class PaletteState(
    val adding: Boolean,
    val value: NoteValue?,
    val dotted: Boolean,
    val rests: Boolean,
    /** Whether the length, dot and rest buttons do anything: in Add mode always, in Edit mode with a selection. */
    val enabled: Boolean,
    /** Whether a note is selected, for the accidentals and tie: in Add mode, the note just entered. */
    val noteSelected: Boolean,
    val tied: Boolean,
    /** Whether the sign buttons have somewhere to put a sign: the cursor, or a selected note, rest or sign. */
    val canPlace: Boolean = false,
    /** The sign panel that's open, if one is. */
    val panel: SignKind? = null,
    /** Whether the score is playing, for Play and Stop beside Add and Edit on a phone. */
    val playing: Boolean = false,
    /** The tuplet the selection is in, by name ("triplet"), in Edit mode; null if it's in none. */
    val tuplet: String? = null,
    /** Whether the selected note starts a slur (Edit mode), or a slur is being entered (Add mode). */
    val slurred: Boolean = false,
    /** The articulations the selection has (Edit mode), or the one chosen to place (Add mode). */
    val articulations: Set<Articulation> = emptySet(),
    /** The arpeggio every selected chord has (Edit mode), or the one chosen to place (Add mode). */
    val arpeggio: Arpeggio? = null,
    /** The glide every selected note has (Edit mode), or the one chosen to place (Add mode). */
    val glide: Glide? = null,
    /** The sign a tap or Enter places in Add mode, chosen in a panel, instead of a note or rest. */
    val armed: Armed? = null,
    /** Whether the accidentals do anything: with a note selected, or, in Edit mode, a grace note. */
    val accidentals: Boolean = noteSelected,
) {
    companion object {
        fun of(state: EditorUiState, selected: SelectionSummary?): PaletteState = if (state.mode == EditMode.ADD) {
            PaletteState(
                adding = true,
                // With a sign chosen, no length is: choosing one goes back to notes or rests.
                value = state.inputDuration.value.takeIf { state.armed == null },
                dotted = state.inputDuration.dots > 0,
                rests = state.inputRest && state.armed == null,
                enabled = true,
                noteSelected = selected != null && !selected.rest,
                tied = selected?.tied == true,
                canPlace = true,
                panel = state.signPanel,
                playing = state.playing,
                slurred = state.slurFrom != null,
                articulations = setOfNotNull((state.armed as? Armed.Mark)?.mark),
                arpeggio = (state.armed as? Armed.Roll)?.arpeggio,
                glide = (state.armed as? Armed.Line)?.glide,
                armed = state.armed,
            )
        } else {
            PaletteState(
                adding = false,
                value = selected?.duration?.value,
                dotted = (selected?.duration?.dots ?: 0) > 0,
                rests = selected?.rest == true,
                enabled = selected != null,
                noteSelected = selected != null && !selected.rest,
                tied = selected?.tied == true,
                canPlace = SignPlacing.canPlace(state),
                panel = state.signPanel,
                playing = state.playing,
                tuplet = selected?.duration?.tuplet?.let(TupletNames::of),
                slurred = selected != null && !selected.rest && SlurEdits.startsSlur(state.score, state.selection),
                articulations = ArticulationEdits.on(state.score, state.selection),
                arpeggio = ArpeggioEdits.on(state.score, state.selection),
                glide = GlideEdits.on(state.score, state.selection),
                accidentals = (selected != null && !selected.rest) ||
                    state.selection.any { it is ElementRef.GraceRef },
            )
        }
    }
}

/** What the palette's buttons do. */
internal class PaletteActions(
    val length: (NoteValue) -> Unit,
    val dot: () -> Unit,
    val rests: () -> Unit,
    val accidental: (Int) -> Unit,
    val tie: () -> Unit,
    val openPanel: (SignKind) -> Unit = {},
    val closePanel: () -> Unit = {},
    val choose: (SignKind, SignChoice) -> Unit = { _, _ -> },
    /** Switches to Add or Edit mode: from the palette in narrow windows, where the top bar has no room for it. */
    val setMode: (EditMode) -> Unit = {},
    /** Plays the score, or stops it: from the palette in narrow windows, beside Add and Edit. */
    val play: () -> Unit = {},
    /** Makes a triplet, or removes the tuplet the selection is in. */
    val tuplet: () -> Unit = {},
    /** Adds or removes a slur from the selected note; in Add mode, starts or ends the slur being entered. */
    val slur: () -> Unit = {},
)

/**
 * The palette: note lengths, a dot, notes or rests, the accidentals, a tie, a slur and a button that pops out a panel
 * of articulations, and buttons that pop out panels of clefs, keys, time signatures, barlines, dynamics, text and
 * tempo marks, as buttons at least 48dp square,
 * drawn with Bravura but named in words. The lengths are a group of radio buttons ("Quarter note, selected"); the
 * dot, rests and tie are switches. Down the left of the score, or [across] the bottom in narrow windows.
 */
@Composable
internal fun Palette(state: PaletteState, actions: PaletteActions, across: Boolean, modifier: Modifier = Modifier) {
    Surface(modifier, tonalElevation = 2.dp) {
        val groups: @Composable () -> Unit = {
            Group(across, Modifier.selectableGroup()) { Lengths(state, actions) }
            Divider(across)
            Group(across) {
                Toggle("Dotted", state.dotted, state.enabled, actions.dot) { Glyph(DOT) }
                val rests = if (state.adding) "Rests" else "Rest"
                Toggle(rests, state.rests, state.enabled, actions.rests) { Glyph(REST_GLYPHS[QUARTER]) }
                if (state.adding) {
                    Toggle("Triplet", state.armed is Armed.Tuplet, state.enabled, actions.tuplet) { Glyph(TUPLET_3) }
                } else {
                    val tuplet = state.tuplet?.let { "Remove $it" } ?: "Make triplet"
                    Action(tuplet, state.enabled, actions.tuplet, needs = A_NOTE_OR_REST) { Glyph(TUPLET_3) }
                }
            }
            Divider(across)
            Group(across) {
                Action("Sharp", state.accidentals, { actions.accidental(Pitch.SHARP) }) { Glyph(SHARP) }
                Action("Flat", state.accidentals, { actions.accidental(Pitch.FLAT) }) { Glyph(FLAT) }
                Action("Natural", state.accidentals, { actions.accidental(Pitch.NATURAL) }) { Glyph(NATURAL) }
                Toggle("Tie", state.tied, state.noteSelected, actions.tie, needs = A_NOTE) { TieIcon() }
                val canSlur = state.noteSelected || (state.adding && state.slurred)
                Toggle("Slur", state.slurred, canSlur, actions.slur, needs = A_NOTE) { SlurIcon() }
                SignButton(SignKind.ARTICULATIONS, state, actions)
                SignButton(SignKind.ARPEGGIOS, state, actions)
                SignButton(SignKind.GRACES, state, actions)
            }
            Divider(across)
            Group(across) { for (kind in SignKind.entries - NOTE_MARKS) SignButton(kind, state, actions) }
        }
        if (across) {
            Across(state.adding, actions.setMode, groups, play = { PlayButton(state.playing, actions.play) })
        } else {
            // Two buttons to a row, so the whole palette fits beside the score on a tablet without scrolling.
            Column(Modifier.width(COLUMN_WIDTH).verticalScroll(rememberScrollState()).padding(4.dp)) { groups() }
        }
    }
}

/** Some of the palette's buttons: in a row [across] the bottom, or two to a row down the side. */
@Composable
private fun Group(across: Boolean, modifier: Modifier = Modifier, content: @Composable () -> Unit) =
    FlowRow(modifier, maxItemsInEachRow = if (across) Int.MAX_VALUE else 2) { content() }

@Composable
private fun Lengths(state: PaletteState, actions: PaletteActions) {
    val glyphs = if (state.rests) REST_GLYPHS else NOTE_GLYPHS
    val kind = if (state.rests) "rest" else "note"
    NoteValue.entries.forEachIndexed { i, value ->
        PaletteButton(
            "${LENGTH_NAMES[i]} $kind",
            selected = state.value == value,
            enabled = state.enabled,
            modifier = Modifier.selectable(state.value == value, enabled = state.enabled, role = Role.RadioButton) {
                actions.length(value)
            },
        ) { Glyph(glyphs[i]) }
    }
}

@Composable
private fun Toggle(
    name: String,
    on: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
    needs: String = A_NOTE_OR_REST,
    icon: @Composable () -> Unit,
) = PaletteButton(
    name,
    selected = on,
    enabled = enabled,
    modifier = Modifier.toggleable(on, enabled = enabled, role = Role.Switch) { onClick() },
    needs = needs,
    icon = icon,
)

@Composable
private fun Action(
    name: String,
    enabled: Boolean,
    onClick: () -> Unit,
    needs: String = A_NOTE,
    icon: @Composable () -> Unit,
) = PaletteButton(
    name,
    selected = false,
    enabled = enabled,
    modifier = Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick),
    needs = needs,
    icon = icon,
)

/**
 * One palette button, [SIZE] square, named [name] for assistive technology. Selected, it's filled and outlined, so
 * it's told apart by shape as well as color; greyed out when not [enabled]; and outlined boldly while it has
 * keyboard focus. A sign button says which of its signs is [chosen] for a tap to place ("piano chosen").
 */
@Composable
internal fun PaletteButton(
    name: String,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    needs: String = A_NOTE_OR_REST,
    chosen: String? = null,
    icon: @Composable () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(8.dp)
    Box(
        Modifier
            .padding(2.dp)
            .size(SIZE)
            .onFocusChanged { focused = it.isFocused }
            .then(if (selected) Modifier.background(colors.secondaryContainer, shape) else Modifier)
            .then(
                when {
                    focused -> Modifier.border(FOCUS_WIDTH, colors.primary, shape)
                    selected -> Modifier.border(1.dp, colors.onSecondaryContainer, shape)
                    else -> Modifier
                },
            )
            .then(modifier)
            .semantics {
                contentDescription = name
                // Disabled buttons say why, not just that they are.
                if (!enabled) {
                    stateDescription = "unavailable: select $needs first"
                } else if (chosen != null) {
                    stateDescription = Descriptions.spoken("$chosen chosen")
                }
            }
            .alpha(if (enabled) 1f else DISABLED_ALPHA),
        contentAlignment = Alignment.Center,
    ) { icon() }
}

@Composable
private fun Divider(across: Boolean) = if (across) {
    // As tall as a button: filling the height it's offered, it would take the whole window.
    VerticalDivider(Modifier.height(SIZE).padding(horizontal = 4.dp))
} else {
    HorizontalDivider(Modifier.padding(vertical = 4.dp))
}

/** A Bravura glyph, centred by its drawn bounds: SMuFL glyphs sit on a baseline far from their middle. */
@Composable
internal fun Glyph(glyph: String) {
    val context = LocalContext.current
    val color = LocalContentColor.current
    val paint = remember(context) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = ResourcesCompat.getFont(context, BRAVURA) }
    }
    Canvas(Modifier.size(ICON)) {
        paint.textSize = ICON.toPx() * GLYPH_SCALE
        paint.color = color.toArgb()
        val bounds = AndroidRect()
        paint.getTextBounds(glyph, 0, glyph.length, bounds)
        drawContext.canvas.nativeCanvas.drawText(
            glyph,
            size.width / 2 - bounds.exactCenterX(),
            size.height / 2 - bounds.exactCenterY(),
            paint,
        )
    }
}

/** A tie: a curve over two noteheads' worth of space. */
@Composable
private fun TieIcon() {
    val color = LocalContentColor.current
    Canvas(Modifier.size(ICON)) {
        val left = size.width * TIE_SIDE
        val right = size.width * (1 - TIE_SIDE)
        val path = Path().apply {
            moveTo(left, size.height * TIE_ENDS)
            quadraticTo(size.width / 2, size.height * TIE_TOP, right, size.height * TIE_ENDS)
        }
        drawPath(path, color, style = Stroke(width = TIE_WIDTH.toPx()))
        drawCircle(color, TIE_WIDTH.toPx(), Offset(left, size.height * TIE_HEADS))
        drawCircle(color, TIE_WIDTH.toPx(), Offset(right, size.height * TIE_HEADS))
    }
}

/** A slur over two notes a step or two apart, longer and higher than the tie's. */
@Composable
private fun SlurIcon() {
    val color = LocalContentColor.current
    Canvas(Modifier.size(ICON)) {
        val left = size.width * TIE_SIDE
        val right = size.width * (1 - TIE_SIDE)
        val path = Path().apply {
            moveTo(left, size.height * SLUR_LEFT_END)
            quadraticTo(size.width / 2, -size.height * SLUR_TOP, right, size.height * SLUR_RIGHT_END)
        }
        drawPath(path, color, style = Stroke(width = TIE_WIDTH.toPx()))
        drawCircle(color, TIE_WIDTH.toPx(), Offset(left, size.height * SLUR_LEFT_HEAD))
        drawCircle(color, TIE_WIDTH.toPx(), Offset(right, size.height * SLUR_RIGHT_HEAD))
    }
}

/** The slur icon's shape, as fractions of its size: its ends, how far above the top its curve's pull is, its heads. */
private const val SLUR_LEFT_END = 0.7f
private const val SLUR_RIGHT_END = 0.45f
private const val SLUR_TOP = 0.15f
private const val SLUR_LEFT_HEAD = 0.9f
private const val SLUR_RIGHT_HEAD = 0.65f

/** The sign panels whose signs go on notes, beside Tie and Slur rather than with the other signs. */
private val NOTE_MARKS = setOf(SignKind.ARTICULATIONS, SignKind.ARPEGGIOS, SignKind.GRACES)

private val SIZE: Dp = 52.dp

// A few dp spare, so rounding to pixels never pushes the second button onto a row of its own.
private val COLUMN_WIDTH: Dp = (SIZE + 4.dp) * 2 + 12.dp
internal val ICON: Dp = 32.dp
private val FOCUS_WIDTH: Dp = 3.dp
private const val DISABLED_ALPHA = 0.38f
private const val GLYPH_SCALE = 0.9f

/** What a disabled button needs selected, as TalkBack is told. */
private const val A_NOTE = "a note"
private const val A_NOTE_OR_REST = "a note or rest"
private val BRAVURA = org.soscore.render.R.font.bravura
private const val QUARTER = 2

/** The tie icon's shape, as fractions of its size: its ends, its top, and the noteheads under its ends. */
private const val TIE_SIDE = 0.1f
private const val TIE_ENDS = 0.6f
private const val TIE_TOP = 0.2f
private const val TIE_HEADS = 0.75f
internal val TIE_WIDTH: Dp = 3.dp

private val LENGTH_NAMES = listOf("Whole", "Half", "Quarter", "Eighth", "Sixteenth", "Thirty-second")

/** SMuFL's individual notes, stem up, whole to thirty-second, and rests the same. */
private val NOTE_GLYPHS = listOf("", "", "", "", "", "")
private val REST_GLYPHS = listOf("", "", "", "", "", "")
private const val DOT = ""
private const val FLAT = ""
private const val NATURAL = ""
private const val TUPLET_3 = "\uE883"
private const val SHARP = ""

/**
 * The palette's buttons: in Add mode they set what's entered, and the triplet button chooses a triplet for a tap or
 * Enter to place; in Edit mode they change the selected notes and rests,
 * as the keys do.
 */
internal fun paletteActions(viewModel: EditorViewModel): PaletteActions {
    val adding = { viewModel.state.value.mode == EditMode.ADD }
    return PaletteActions(
        length = { v -> if (adding()) viewModel.entering.length(v) else viewModel.editing.edit(LengthEdits.value(v)) },
        dot = { if (adding()) viewModel.entering.dot() else viewModel.editing.chosen(LengthEdits::dotOrUndot) },
        rests = {
            if (adding()) {
                viewModel.touch.toggleRests()
            } else {
                viewModel.editing.chosen { score, selection ->
                    if (Edits.summary(score, selection)?.rest == true) LengthEdits.toNote() else LengthEdits.toRest
                }
            }
        },
        accidental = { alter -> viewModel.editing.edit(NoteEdits.accidental(alter)) },
        tie = { viewModel.editing.chosen(NoteEdits::tieOrUntie) },
        openPanel = viewModel.signs::open,
        closePanel = viewModel.signs::close,
        choose = viewModel.signs::choose,
        setMode = viewModel::setMode,
        play = viewModel.playback::toggle,
        slur = {
            if (adding()) {
                viewModel.slurring.toggle()
            } else {
                viewModel.editing.chosen { score, selection ->
                    if (SlurEdits.startsSlur(score, selection)) SlurEdits.remove else SlurEdits.add
                }
            }
        },
        tuplet = {
            if (adding()) {
                viewModel.arming.toggle(Armed.Tuplet("triplet", TRIPLET))
            } else {
                viewModel.editing.chosen(TupletEdits::tripletOrRemove)
            }
        },
    )
}

/** The tuplet the palette's button makes, and the cursor's action enters. */
internal const val TRIPLET = TupletEdits.TRIPLET
