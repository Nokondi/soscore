package org.soscore.app.editor

import androidx.compose.runtime.Composable
import org.soscore.editing.GraceEdits
import org.soscore.editing.Inspection
import org.soscore.editing.Inspector
import org.soscore.model.KeySignature
import org.soscore.model.Pitch
import org.soscore.model.Step

/** A grace note's pitch, changed as a note's is, and taking it off. */
@Composable
internal fun GraceProperties(grace: Inspection.OfGrace, actions: InspectorActions) {
    PitchFields(grace.pitch, grace.key, actions)
    if (grace.chord > 1) InspectorText("One note of a grace chord of ${grace.chord}.")
    InspectorButton("Remove grace note", { actions.edit(GraceEdits.remove) }, actions.focusScore)
}

/**
 * The selected note's or grace note's pitch: its letter (with the sharp or flat [key] gives it), accidental and
 * octave, each changed by [Inspector.pitch].
 */
@Composable
internal fun PitchFields(pitch: Pitch, key: KeySignature, actions: InspectorActions) {
    InspectorHeading("Pitch")
    ChoiceField("Letter", pitch.step.name, LETTERS, { i ->
        val step = Step.entries[i]
        actions.edit(Inspector.pitch(Pitch(step, pitch.octave, key.alterFor(step))))
    })
    val alters = Pitch.DOUBLE_FLAT..Pitch.DOUBLE_SHARP
    ChoiceField("Accidental", ACCIDENTALS[pitch.alter - Pitch.DOUBLE_FLAT].label, ACCIDENTALS, { i ->
        actions.edit(Inspector.pitch(pitch.copy(alter = alters.first + i)))
    })
    ChoiceField("Octave", "${pitch.octave}", OCTAVES, { i ->
        actions.edit(Inspector.pitch(pitch.copy(octave = Pitch.MIN_OCTAVE + i)))
    })
}

private val LETTERS = Step.entries.map { Option(it.name) }
private val ACCIDENTALS = listOf("Double flat", "Flat", "Natural", "Sharp", "Double sharp").map { Option(it) }
private val OCTAVES = (Pitch.MIN_OCTAVE..Pitch.MAX_OCTAVE).map { Option("$it") }
