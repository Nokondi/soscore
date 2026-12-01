package org.soscore.model

import kotlin.random.Random

/**
 * A long, busy score for checking layout and drawing speed: a violin and a piano, with beamed runs,
 * accidentals, chords, ties, rests, dynamics, and key changes. The same [seed] always gives the same score.
 *
 * At the default length it fills about 50 pages.
 */
object LongScore {
    const val MEASURES = 800

    private const val KEY_CHANGE_EVERY = 64
    private const val DYNAMIC_EVERY = 8
    private const val REPEAT_EVERY = 32
    private const val KEYS = 7

    fun create(measures: Int = MEASURES, seed: Int = 1): Score {
        val random = Random(seed)
        var n = 0
        fun id() = ElementId("L${n++}")

        val violin = mutableListOf<Measure>()
        val piano = mutableListOf<Measure>()
        for (i in 0 until measures) {
            val first = i == 0
            val key = if (i % KEY_CHANGE_EVERY == 0) KeySignature(random.nextInt(-KEYS / 2, KEYS / 2 + 1)) else null
            val dynamic = if (i % DYNAMIC_EVERY == 0) {
                listOf(Direction(id(), 0, DirectionContent.Dynamic(DynamicMark.entries.random(random))))
            } else {
                emptyList()
            }
            val tempo = if (first) {
                listOf(Direction(id(), 0, DirectionContent.Tempo("Allegro", Duration.QUARTER, 132)))
            } else {
                emptyList()
            }
            val repeatEnd = i % REPEAT_EVERY == REPEAT_EVERY - 1
            violin += Measure(
                id(),
                listOf(StaffMeasure(melody(random, ::id), Clef.TREBLE.takeIf { first })),
                key = key,
                time = TimeSignature(4, 4).takeIf { first },
                startRepeat = i % REPEAT_EVERY == 0 && !first,
                endBarline = if (repeatEnd) Barline.REPEAT_END else Barline.REGULAR,
                directions = tempo + dynamic,
            )
            piano += Measure(
                id(),
                listOf(
                    StaffMeasure(chords(random, ::id), Clef.TREBLE.takeIf { first }),
                    StaffMeasure(bass(random, ::id), Clef.BASS.takeIf { first }),
                ),
                key = key,
                time = TimeSignature(4, 4).takeIf { first },
                startRepeat = i % REPEAT_EVERY == 0 && !first,
                endBarline = if (repeatEnd) Barline.REPEAT_END else Barline.REGULAR,
                directions = dynamic.map { it.copy(id = id(), staff = 1) },
            )
        }
        return Score(
            ScoreMetadata(title = "Long Sonata", composer = "Test Composer", copyright = "Test score"),
            listOf(
                Part(ElementId("violin"), "Violin", violin, abbreviation = "Vln."),
                Part(ElementId("piano"), "Piano", piano, abbreviation = "Pno.", staves = 2),
            ),
        )
    }

    private val trebleSteps = Step.entries

    private fun pitch(random: Random, low: Int, high: Int): Pitch {
        val index = random.nextInt(low, high)
        val alter = if (random.nextInt(6) == 0) random.nextInt(-1, 2) else 0
        return Pitch(trebleSteps[index % trebleSteps.size], index / trebleSteps.size, alter)
    }

    /** Four beats of runs, dotted rhythms and longer notes, sometimes tied into the next measure. */
    private fun melody(random: Random, id: () -> ElementId): List<Event> {
        val events = mutableListOf<Event>()
        repeat(4) { beat ->
            when (random.nextInt(5)) {
                0 -> repeat(2) { events += note(id(), pitch(random, 30, 44), Duration.EIGHTH) }

                1 -> repeat(4) { events += note(id(), pitch(random, 30, 44), Duration.SIXTEENTH) }

                2 -> {
                    events += note(id(), pitch(random, 30, 44), Duration(NoteValue.EIGHTH, 1))
                    events += note(id(), pitch(random, 30, 44), Duration.SIXTEENTH)
                }

                3 -> events += RestEvent(id(), Duration.QUARTER)

                else -> {
                    val tied = beat == 3 && random.nextBoolean()
                    events += NoteEvent(id(), listOf(Note(pitch(random, 30, 44), tiedToNext = tied)), Duration.QUARTER)
                }
            }
        }
        return events
    }

    /** Chords of two or three notes, a beat or two long. */
    private fun chords(random: Random, id: () -> ElementId): List<Event> {
        val events = mutableListOf<Event>()
        var beats = 0
        while (beats < 4) {
            val length = if (beats <= 2 && random.nextBoolean()) 2 else 1
            val root = random.nextInt(28, 35)
            val notes = (0 until random.nextInt(2, 4)).map {
                Note(Pitch(trebleSteps[(root + 2 * it) % 7], (root + 2 * it) / 7))
            }
            events += NoteEvent(id(), notes, if (length == 2) Duration.HALF else Duration.QUARTER)
            beats += length
        }
        return events
    }

    /** A bass line in half notes and quarters. */
    private fun bass(random: Random, id: () -> ElementId): List<Event> = if (random.nextBoolean()) {
        List(2) { note(id(), pitch(random, 15, 24), Duration.HALF) }
    } else {
        List(4) { note(id(), pitch(random, 15, 24), Duration.QUARTER) }
    }

    private fun note(id: ElementId, pitch: Pitch, duration: Duration) = NoteEvent(id, listOf(Note(pitch)), duration)
}
