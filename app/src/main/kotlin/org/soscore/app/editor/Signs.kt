package org.soscore.app.editor

import androidx.compose.ui.input.key.Key
import org.soscore.editing.ArpeggioEdits
import org.soscore.editing.ArticulationEdits
import org.soscore.editing.Edit
import org.soscore.editing.EndingEdits
import org.soscore.editing.GlideEdits
import org.soscore.editing.GraceEdits
import org.soscore.editing.HairpinEdits
import org.soscore.editing.InputCursor
import org.soscore.editing.MarkEdits
import org.soscore.editing.PedalEdits
import org.soscore.layout.ArpeggioNames
import org.soscore.layout.ArticulationNames
import org.soscore.layout.Descriptions
import org.soscore.layout.EndingNames
import org.soscore.layout.GlideNames
import org.soscore.layout.GraceNames
import org.soscore.layout.HairpinNames
import org.soscore.layout.KeyNames
import org.soscore.layout.endingLabel
import org.soscore.model.Arpeggio
import org.soscore.model.Articulation
import org.soscore.model.Barline
import org.soscore.model.Clef
import org.soscore.model.DirectionContent
import org.soscore.model.Duration
import org.soscore.model.DynamicMark
import org.soscore.model.Ending
import org.soscore.model.Glide
import org.soscore.model.KeySignature
import org.soscore.model.TimeSignature

/**
 * The kinds of sign the palette's pop-out panels add: each a palette button, named [label], drawn with [glyph]
 * (Bravura, or plain text if [text]), and opened with Control, Shift and [key]. Articulations are put on and taken off
 * the selected notes, and sit by the tie and slur.
 */
enum class SignKind(val label: String, val glyph: String, val key: Key, val text: Boolean = false) {
    ARTICULATIONS("Articulations", "\uE4A0", Key.A),
    ARPEGGIOS("Arpeggios and glissandos", "", Key.G),
    GRACES("Grace notes", "\uE560", Key.N),
    CLEF("Clef", "", Key.C),
    KEY("Key signature", "", Key.K),
    TIME("Time signature", "", Key.T),
    BARLINE("Barlines and endings", "", Key.B),
    DYNAMICS("Dynamics", "", Key.D),
    TEXT("Text", "abc", Key.X, text = true),
    TEMPO("Tempo", "", Key.M),
    PEDAL("Pedal", "Ped.", Key.P, text = true),
}

/**
 * One item of a sign panel: [label] as shown, [spoken] as screen readers say it, and the edit it makes at the input
 * cursor in Add mode, or at the selection in Edit mode (given null). An item with no edit asks for the details in a
 * dialog: another time signature, text or tempo. An articulation's item ([mark]) adds it to the selected notes, or
 * takes it off if they have it. A hairpin's item does what `<` or `>` does: in Add mode, starts or ends a hairpin at
 * the cursor; in Edit mode, adds one from the selected note, or lengthens or changes a selected one.
 */
class SignChoice(
    val label: String,
    val spoken: String = label,
    val mark: Articulation? = null,
    /** For an arpeggio's item: the arpeggio, which goes on the selected chords, or comes off them. */
    val arpeggio: Arpeggio? = null,
    /** For a glissando's or slide's item: the glide, which goes on the selected notes, or comes off them. */
    val glide: Glide? = null,
    /** For a hairpin's item: true for a crescendo, false for a diminuendo; null for any other. */
    val hairpin: Boolean? = null,
    val make: ((InputCursor?) -> Edit)?,
)

/** The items of each sign panel. */
object Signs {
    fun choices(kind: SignKind): List<SignChoice> = when (kind) {
        SignKind.ARTICULATIONS -> Articulation.entries.map { mark ->
            val name = ArticulationNames.of(mark).replaceFirstChar { it.uppercase() }
            SignChoice(name, mark = mark) { _ -> ArticulationEdits.add(mark) }
        }

        SignKind.ARPEGGIOS -> Arpeggio.entries.map { arpeggio ->
            val name = ArpeggioNames.of(arpeggio).replaceFirstChar { it.uppercase() }
            SignChoice(name, arpeggio = arpeggio) { _ -> ArpeggioEdits.add(arpeggio) }
        } + Glide.entries.map { glide ->
            val name = GlideNames.of(glide).replaceFirstChar { it.uppercase() }
            SignChoice(name, glide = glide) { _ -> GlideEdits.add(glide) }
        }

        SignKind.GRACES -> listOf(true, false).map { slashed ->
            val name = GraceNames.name(slashed).replaceFirstChar { it.uppercase() }
            SignChoice(name) { at -> GraceEdits.add(slashed, at) }
        }

        SignKind.PEDAL -> listOf(
            SignChoice("Ped. and line", "pedal, with Ped. and a line") { at ->
                PedalEdits.add(line = true, sign = true, at)
            },
            SignChoice("Ped. and *", "pedal, with Ped. and a star") { at ->
                PedalEdits.add(line = false, sign = true, at)
            },
            SignChoice("Line", "pedal, with a line") { at -> PedalEdits.add(line = true, sign = false, at) },
        )

        SignKind.CLEF -> Clef.entries.map { clef ->
            val name = Descriptions.clef(clef).replaceFirstChar { it.uppercase() }
            SignChoice(name) { at -> MarkEdits.clef(clef, at) }
        }

        SignKind.KEY -> (-KeySignature.MAX_ACCIDENTALS..KeySignature.MAX_ACCIDENTALS).map { fifths ->
            val key = KeySignature(fifths)
            val name = keyLabel(key)
            SignChoice(name, Descriptions.spoken(name)) { at -> MarkEdits.key(key, at) }
        }

        SignKind.TIME -> TIMES.map { time ->
            SignChoice(timeLabel(time), timeSpoken(time)) { at -> MarkEdits.time(time, at) }
        } + SignChoice(OTHER_TIME, make = null)

        SignKind.BARLINE -> barlines()

        SignKind.DYNAMICS -> DynamicMark.entries.map { mark ->
            val name = Descriptions.dynamic(mark)
            SignChoice("${mark.name.lowercase()}  $name", name) { at ->
                MarkEdits.direction(DirectionContent.Dynamic(mark), at)
            }
        } + listOf(true, false).map { crescendo ->
            val name = HairpinNames.of(crescendo).replaceFirstChar { it.uppercase() }
            SignChoice(if (crescendo) "<  $name" else ">  $name", name, hairpin = crescendo) { _ ->
                HairpinEdits.add(crescendo)
            }
        }

        SignKind.TEXT -> TEXTS.map { text ->
            SignChoice(text) { at -> MarkEdits.direction(DirectionContent.Text(text), at) }
        } + SignChoice(OTHER_TEXT, make = null)

        SignKind.TEMPO -> TEMPOS.map { (text, speed) ->
            val content = DirectionContent.Tempo(text, Duration.QUARTER, speed)
            SignChoice("$text, ♩ = $speed", Descriptions.direction(content).removePrefix("tempo, ")) { at ->
                MarkEdits.direction(content, at)
            }
        } + SignChoice(OTHER_TEMPO, make = null)
    }

    private fun barlines(): List<SignChoice> = listOf(
        SignChoice("Double barline") { at -> MarkEdits.barline(Barline.DOUBLE, at) },
        SignChoice("Final barline") { at -> MarkEdits.barline(Barline.FINAL, at) },
        SignChoice("Start repeat") { at -> MarkEdits.startRepeat(at) },
        SignChoice("End repeat") { at -> MarkEdits.barline(Barline.REPEAT_END, at) },
        SignChoice("Plain barline") { at -> MarkEdits.barline(Barline.REGULAR, at) },
    ) + ENDINGS.map { numbers ->
        val name = EndingNames.of(Ending(numbers)).replaceFirstChar { it.uppercase() }
        SignChoice("$name (${endingLabel(Ending(numbers))})", name) { at -> EndingEdits.ending(numbers, at) }
    }

    /** The endings the barline panel offers: first, second, third, and first and second together. */
    private val ENDINGS = listOf(listOf(1), listOf(2), listOf(3), listOf(1, 2))

    /** Each articulation's sign, in Bravura: above a note. */
    val ARTICULATION_GLYPHS = mapOf(
        Articulation.STACCATO to "\uE4A2",
        Articulation.STACCATISSIMO to "\uE4A6",
        Articulation.TENUTO to "\uE4A4",
        Articulation.ACCENT to "\uE4A0",
        Articulation.MARCATO to "\uE4AC",
        Articulation.FERMATA to "\uE4C0",
    )

    /** Every key signature, seven flats to seven sharps. */
    val KEYS = (-KeySignature.MAX_ACCIDENTALS..KeySignature.MAX_ACCIDENTALS).map { KeySignature(it) }

    /** [key] by name and count: "D major or B minor: 2 sharps". */
    fun keyLabel(key: KeySignature): String =
        "${KeyNames.of(key)}: ${Descriptions.key(key).removePrefix("key signature, ")}"

    /** [time] as screen readers say it: "6 over 8", "common time". */
    fun timeSpoken(time: TimeSignature): String = Descriptions.time(time).removePrefix("time signature, ")

    /** [time] as shown: "6/8", "Common time (4/4)". */
    fun timeLabel(time: TimeSignature) = when (time) {
        TimeSignature.COMMON -> "Common time (4/4)"
        TimeSignature.CUT -> "Cut time (2/2)"
        else -> "${time.beats}/${time.beatType}"
    }

    const val OTHER_TIME = "Other time signature…"
    const val OTHER_TEXT = "Other text…"
    const val OTHER_TEMPO = "Other tempo…"

    /** The time signatures the panel lists. */
    val TIMES = listOf(
        TimeSignature(2, 4),
        TimeSignature(3, 4),
        TimeSignature(4, 4),
        TimeSignature.COMMON,
        TimeSignature(2, 2),
        TimeSignature.CUT,
        TimeSignature(3, 8),
        TimeSignature(6, 8),
        TimeSignature(9, 8),
        TimeSignature(12, 8),
    )

    private val TEXTS = listOf("dolce", "espressivo", "legato", "cresc.", "dim.", "rit.", "a tempo")

    @Suppress("MagicNumber") // Each tempo's usual speed, in quarter notes a minute.
    private val TEMPOS = listOf(
        "Largo" to 50,
        "Adagio" to 70,
        "Andante" to 90,
        "Moderato" to 110,
        "Allegro" to 130,
        "Presto" to 170,
    )
}
