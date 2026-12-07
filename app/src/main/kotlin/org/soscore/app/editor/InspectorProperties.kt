package org.soscore.app.editor

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.soscore.editing.Edit
import org.soscore.editing.EditResult
import org.soscore.editing.HairpinEdits
import org.soscore.editing.Inspection
import org.soscore.editing.Inspector
import org.soscore.editing.LengthEdits
import org.soscore.editing.MarkEdits
import org.soscore.editing.MeasureEdits
import org.soscore.editing.NoteEdits
import org.soscore.layout.Descriptions
import org.soscore.layout.ElementRef
import org.soscore.layout.HairpinNames
import org.soscore.layout.KeyNames
import org.soscore.model.Barline
import org.soscore.model.DirectionContent
import org.soscore.model.Duration
import org.soscore.model.IdSource
import org.soscore.model.NoteValue
import org.soscore.model.Pitch
import org.soscore.model.Score
import org.soscore.model.StemDirection
import org.soscore.model.Step

@Composable
internal fun NoteProperties(note: Inspection.OfNote, actions: InspectorActions) {
    InspectorHeading("Pitch")
    val pitch = note.pitch
    ChoiceField("Letter", pitch.step.name, LETTERS, { i ->
        val step = Step.entries[i]
        actions.edit(Inspector.pitch(Pitch(step, pitch.octave, note.key.alterFor(step))))
    })
    val alters = Pitch.DOUBLE_FLAT..Pitch.DOUBLE_SHARP
    ChoiceField("Accidental", ACCIDENTALS[pitch.alter - Pitch.DOUBLE_FLAT].label, ACCIDENTALS, { i ->
        actions.edit(Inspector.pitch(pitch.copy(alter = alters.first + i)))
    })
    ChoiceField("Octave", "${pitch.octave}", OCTAVES, { i ->
        actions.edit(Inspector.pitch(pitch.copy(octave = Pitch.MIN_OCTAVE + i)))
    })
    if (note.chord > 1) {
        InspectorText("One note of a chord of ${note.chord}.")
        InspectorButton("Remove from chord", { actions.edit(LengthEdits.removeFromChord) })
    }
    LengthProperties(note.duration, actions)
    SwitchField("Tied to the next note", note.tied, { actions.chosen(NoteEdits::tieOrUntie) })
    StemField(note.stem, actions)
}

@Composable
internal fun ChordProperties(chord: Inspection.OfChord, actions: InspectorActions) {
    InspectorHeading("Chord")
    InspectorText(chord.pitches.joinToString(", ") { Descriptions.spoken(Descriptions.pitch(it)) })
    InspectorText("Select one of its notes to change its pitch.")
    LengthProperties(chord.duration, actions)
    SwitchField("Tied to the next chord", chord.tied, { actions.chosen(NoteEdits::tieOrUntie) })
    StemField(chord.stem, actions)
}

@Composable
internal fun RestProperties(rest: Inspection.OfRest, actions: InspectorActions) {
    if (rest.fullMeasure) {
        InspectorHeading("Rhythm")
        InspectorText("Fills the measure.")
        ChoiceField("Make it", "Measure rest", LENGTHS, { i -> actions.edit(LengthEdits.value(NoteValue.entries[i])) })
    } else {
        LengthProperties(rest.duration, actions)
    }
    InspectorButton("Turn into a note", { actions.edit(LengthEdits.toNote()) })
}

@Composable
internal fun RangeProperties(range: Inspection.OfRange, actions: InspectorActions) {
    InspectorText("${count(range.notes, "note")} and ${count(range.rests, "rest")}.")
    InspectorHeading("Length of every one")
    val value = range.durations.singleOrNull()?.let { lengthName(it).replaceFirstChar(Char::uppercase) } ?: "Mixed"
    ChoiceField("Length", value, LENGTHS, { i -> actions.edit(LengthEdits.value(NoteValue.entries[i])) })
    if (range.notes > 0) {
        val selected = range.stems.singleOrNull().let { if (range.stems.size == 1) STEMS.indexOf(it) else null }
        RadioField("Stems", STEM_NAMES, selected, { i -> actions.edit(Inspector.stem(STEMS[i])) })
    }
    InspectorButton("Clear to rests", { actions.edit(MeasureEdits.clear) })
}

@Composable
private fun LengthProperties(duration: Duration, actions: InspectorActions) {
    InspectorHeading("Rhythm")
    ChoiceField(
        "Length",
        lengthName(duration.copy(dots = 0)).replaceFirstChar(Char::uppercase),
        LENGTHS,
        { i -> actions.edit(LengthEdits.value(NoteValue.entries[i])) },
    )
    SwitchField("Dotted", duration.dots > 0, { actions.chosen(LengthEdits::dotOrUndot) })
}

@Composable
private fun StemField(stem: StemDirection?, actions: InspectorActions) {
    RadioField("Stem", STEM_NAMES, STEMS.indexOf(stem), { i -> actions.edit(Inspector.stem(STEMS[i])) })
}

/** A sign's one property, chosen from the same list as its palette panel. */
@Composable
internal fun SignField(label: String, value: String, kind: SignKind, actions: InspectorActions) {
    val choices = Signs.choices(kind)
    ChoiceField(
        label,
        value.replaceFirstChar { it.uppercase() },
        choices.map { Option(it.label, it.spoken) },
        { i -> actions.sign(kind, choices[i]) },
    )
}

@Composable
internal fun DirectionProperties(content: DirectionContent, actions: InspectorActions) = when (content) {
    is DirectionContent.Dynamic -> SignField("Dynamic", Descriptions.dynamic(content.mark), SignKind.DYNAMICS, actions)

    is DirectionContent.Text -> TextProperties(content, actions)

    is DirectionContent.Tempo -> TempoProperties(content, actions)

    is DirectionContent.Hairpin -> HairpinProperties(content, actions)

    // Said in full above; lengthened and shortened from its menu, actions and keys.
    is DirectionContent.Pedal -> Unit
}

@Composable
private fun TextProperties(content: DirectionContent.Text, actions: InspectorActions) {
    var text by remember(content) { mutableStateOf(content.text) }
    Column {
        OutlinedTextField(text, { text = it }, label = { Text("Text") }, singleLine = true)
        InspectorButton("Change text", {
            if (text.isNotBlank()) actions.edit(MarkEdits.direction(DirectionContent.Text(text.trim())))
        })
    }
}

@Composable
private fun TempoProperties(content: DirectionContent.Tempo, actions: InspectorActions) {
    var text by remember(content) { mutableStateOf(content.text) }
    var speed by remember(content) { mutableStateOf(content.perMinute?.toString().orEmpty()) }
    // The mark's own beat, which an imported mark may have as a half or a dotted quarter, kept unless it's changed.
    var beat by remember(content) { mutableStateOf(content.beat ?: Duration.QUARTER) }
    val beats = remember(content) { (TEMPO_BEATS + listOfNotNull(content.beat)).distinct() }
    Column {
        OutlinedTextField(text, { text = it }, label = { Text("Tempo text") }, singleLine = true)
        ChoiceField(
            "Beat",
            lengthName(beat).replaceFirstChar(Char::uppercase),
            beats.map { Option(lengthName(it).replaceFirstChar(Char::uppercase)) },
            { i -> beat = beats[i] },
        )
        OutlinedTextField(
            speed,
            { speed = it },
            label = { Text("Beats per minute") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        )
        InspectorButton("Change tempo", {
            when (val made = made(SignKind.TEMPO, listOf(text.trim(), speed.trim()), beat)) {
                is Made.Sign -> actions.edit(made.make(null))
                is Made.Wrong -> actions.edit(Refusal(made.reason))
            }
        })
    }
}

/** An edit that only says why it can't be made, so a wrong value is reported on the status line. */
private class Refusal(private val reason: String) : Edit {
    override val name = "Change tempo"

    override fun apply(score: Score, selection: Set<ElementRef>, ids: IdSource) = EditResult.Refused(reason)
}

private fun count(n: Int, noun: String) = if (n == 1) "1 $noun" else "$n ${noun}s"

private val LETTERS = Step.entries.map { Option(it.name) }
private val ACCIDENTALS = listOf("Double flat", "Flat", "Natural", "Sharp", "Double sharp").map { Option(it) }
private val OCTAVES = (Pitch.MIN_OCTAVE..Pitch.MAX_OCTAVE).map { Option("$it") }
private val LENGTHS = NoteValue.entries.map { Option(lengthName(Duration(it)).replaceFirstChar(Char::uppercase)) }
private val STEMS = listOf(null, StemDirection.UP, StemDirection.DOWN)
private val STEM_NAMES = listOf("Automatic", "Up", "Down")

/** The beats a metronome mark is usually given in, from the half note to the dotted eighth. */
private val TEMPO_BEATS = listOf(
    Duration.HALF,
    Duration(NoteValue.HALF, 1),
    Duration.QUARTER,
    Duration(NoteValue.QUARTER, 1),
    Duration(NoteValue.EIGHTH),
    Duration(NoteValue.EIGHTH, 1),
)
