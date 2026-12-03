package org.soscore.app.newscore

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.setValue
import org.soscore.editing.Instrument
import org.soscore.editing.Instruments
import org.soscore.editing.NewScore
import org.soscore.editing.NewScores
import org.soscore.layout.Descriptions
import org.soscore.model.DirectionContent
import org.soscore.model.KeyMode
import org.soscore.model.KeySignature
import org.soscore.model.TimeSignature
import org.soscore.model.TimeSymbol

/** One instrument in the form's list, with an [id] that stays with it as it's moved, so keyboard focus can too. */
class FormInstrument(val id: Int, val instrument: Instrument)

/** One item of a [Choice]'s list: [label] as shown, [spoken] as screen readers say it, and what choosing it does. */
internal class Option(val label: String, val spoken: String = label, val choose: () -> Unit)

/** The fields of the New Score form that can be wrong. */
enum class FormField { SPEED, MEASURES }

/** What's wrong with what's typed in [field], said under the field and given to screen readers as an error. */
class FormError(val field: FormField, val reason: String)

/**
 * What's filled in on the New Score form, as it's filled in: a piano score in C major and 4/4 of 16 measures, with
 * no title or tempo, until it's changed. [result] gives the score it describes, or says what's wrong. [Saver] keeps
 * it all when Android recreates the screen, as when the device is turned.
 */
class NewScoreForm {
    var title by mutableStateOf("")
    var composer by mutableStateOf("")
    val instruments = mutableStateListOf(FormInstrument(0, Instruments.PIANO))
    var key by mutableStateOf(KeySignature.C_MAJOR)
    var time by mutableStateOf(TimeSignature.FOUR_FOUR)
    var tempoText by mutableStateOf("")
    var speed by mutableStateOf("")
    var measures by mutableStateOf(NewScores.MEASURES.toString())
    var error by mutableStateOf<FormError?>(null)
        private set

    private var nextId = 1

    /** The parts' names, from the top, as the score will have them: "Violin 1", "Violin 2", "Piano". */
    val names: List<String> get() = NewScores.names(instruments.map { it.instrument })

    /** The instruments, for screen readers: "Instruments, from the top: violin 1, violin 2 and piano." */
    val summary: String
        get() {
            val names = names
            val list = if (names.size ==
                1
            ) {
                names.single()
            } else {
                names.dropLast(1).joinToString() + " and " + names.last()
            }
            val heading = if (names.size == 1) "Instrument" else "Instruments, from the top"
            return Descriptions.spoken("$heading: $list.")
        }

    /** What the speed field counts, from the time signature: "quarter notes", "dotted quarter notes". */
    val beatName: String get() = "${Descriptions.durationValue(NewScores.beat(time))} notes"

    fun add(instrument: Instrument) {
        instruments.add(FormInstrument(nextId++, instrument))
    }

    /** Takes the instrument at [index] off the list, unless it's the only one. */
    fun remove(index: Int) {
        if (instruments.size > 1) instruments.removeAt(index)
    }

    /** Moves the instrument at [index] up ([by] -1) or down (1) the list, if there's room. */
    fun move(index: Int, by: Int) {
        val to = index + by
        if (to in instruments.indices) instruments.add(to, instruments.removeAt(index))
    }

    /** The field just changed: what was wrong with it may not be now. */
    fun edited(field: FormField) {
        if (error?.field == field) error = null
    }

    /** The score the form describes, or null, with [error] saying what's wrong. */
    fun result(): NewScore? {
        val measureCount = measures.trim().toIntOrNull()
        val speedText = speed.trim()
        val perMinute = speedText.toIntOrNull()
        error = when {
            speedText.isNotEmpty() && (perMinute == null || perMinute !in 1..MAX_SPEED) ->
                FormError(FormField.SPEED, "The speed must be a number from 1 to $MAX_SPEED, or left empty.")

            measureCount == null || measureCount !in 1..NewScores.MAX_MEASURES ->
                FormError(FormField.MEASURES, "The number of measures must be from 1 to ${NewScores.MAX_MEASURES}.")

            else -> null
        }
        if (error != null || measureCount == null) return null
        val text = tempoText.trim()
        val tempo = if (text.isEmpty() && perMinute == null) {
            null
        } else {
            DirectionContent.Tempo(text, perMinute?.let { NewScores.beat(time) }, perMinute)
        }
        return NewScore(title, composer, instruments.map { it.instrument }, key, time, tempo, measureCount)
    }

    companion object {
        /** The fastest speed that can be typed, as in the tempo dialog. */
        const val MAX_SPEED = 400

        /**
         * Keeps everything filled in, and what's wrong, as plain values Android can keep while it recreates the
         * screen: the instruments by name, with their ids, so focus can follow them as before.
         */
        val Saver: Saver<NewScoreForm, Any> = listSaver(
            save = { form ->
                listOf(
                    form.title,
                    form.composer,
                    ArrayList(form.instruments.map { it.id }),
                    ArrayList(form.instruments.map { it.instrument.name }),
                    form.nextId,
                    form.key.fifths,
                    form.key.mode.name,
                    form.time.beats,
                    form.time.beatType,
                    form.time.symbol.name,
                    form.tempoText,
                    form.speed,
                    form.measures,
                    form.error?.field?.name,
                    form.error?.reason,
                )
            },
            restore = { saved -> restored(saved) },
        )

        @Suppress("UNCHECKED_CAST", "MagicNumber") // The saver's own list, read back in the order it was written.
        private fun restored(saved: List<Any?>) = NewScoreForm().apply {
            title = saved[0] as String
            composer = saved[1] as String
            val ids = saved[2] as List<Int>
            val names = saved[3] as List<String>
            instruments.clear()
            ids.zip(names).forEach { (id, name) ->
                Instruments.ALL.firstOrNull { it.name == name }?.let { instruments.add(FormInstrument(id, it)) }
            }
            if (instruments.isEmpty()) instruments.add(FormInstrument(0, Instruments.PIANO))
            nextId = saved[4] as Int
            key = KeySignature(saved[5] as Int, KeyMode.valueOf(saved[6] as String))
            time = TimeSignature(saved[7] as Int, saved[8] as Int, TimeSymbol.valueOf(saved[9] as String))
            tempoText = saved[10] as String
            speed = saved[11] as String
            measures = saved[12] as String
            error = (saved[13] as String?)?.let { FormError(FormField.valueOf(it), saved[14] as String) }
        }
    }
}
