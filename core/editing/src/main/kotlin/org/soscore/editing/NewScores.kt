package org.soscore.editing

import org.soscore.model.Barline
import org.soscore.model.Clef
import org.soscore.model.Duration
import org.soscore.model.IdSource
import org.soscore.model.KeySignature
import org.soscore.model.Measure
import org.soscore.model.Part
import org.soscore.model.RestEvent
import org.soscore.model.Score
import org.soscore.model.ScoreMetadata
import org.soscore.model.StaffMeasure
import org.soscore.model.TimeSignature

/** Empty scores to start from. Choosing instruments, key and time when starting one is Phase 4's New Score wizard. */
object NewScores {
    /** Measures a new score starts with: enough for a short piece, and entering music adds more. */
    const val MEASURES = 16

    /**
     * A piano score: a grand staff with treble and bass clefs, in C major and 4/4, of [measures] empty measures,
     * the last ending with a final barline.
     */
    fun piano(measures: Int = MEASURES, ids: IdSource = IdSource.RANDOM): Score {
        require(measures >= 1) { "a score needs a measure" }
        val part = Part(
            ids.next(),
            "Piano",
            List(measures) { i ->
                val first = i == 0
                Measure(
                    ids.next(),
                    listOf(Clef.TREBLE, Clef.BASS).map { clef ->
                        StaffMeasure(
                            listOf(RestEvent(ids.next(), Duration.WHOLE, fullMeasure = true)),
                            clef.takeIf { first },
                        )
                    },
                    key = KeySignature.C_MAJOR.takeIf { first },
                    time = TimeSignature.FOUR_FOUR.takeIf { first },
                    endBarline = if (i == measures - 1) Barline.FINAL else Barline.REGULAR,
                )
            },
            abbreviation = "Pno.",
            staves = 2,
        )
        return Score(ScoreMetadata(), listOf(part))
    }
}
