package org.soscore.musicxml

import java.io.File
import org.soscore.model.LongScore
import org.soscore.model.Score

/**
 * Writes sample files for checking soscore's MusicXML export in other notation apps (Phase 1's exit check).
 * Run with `./gradlew :core:musicxml:exportSamples`; the files go to `core/musicxml/build/exports/`.
 *
 * Each sample is written as plain MusicXML and as .mxl. For samples taken from the test corpus, the original is
 * copied alongside, so the two can be opened side by side.
 */
fun main(args: Array<String>) {
    val out = File(args.single()).apply {
        deleteRecursively()
        mkdirs()
    }
    val checklist = StringBuilder(CHECKLIST_HEADER)

    export(out, "00-soscore-everything", EverythingScore().build())
    checklist.appendLine("- **00-soscore-everything**: $EVERYTHING_NOTES")
    export(out, "99-soscore-50-pages", LongScore.create(LONG_SCORE_MEASURES))
    checklist.appendLine("- **99-soscore-50-pages**: $LONG_NOTES")

    val corpus = File(checkNotNull(Score::class.java.getResource("/corpus/musicxml-test-suite")).toURI())
    for ((name, what) in CORPUS_SAMPLES) {
        val original = File(corpus, "$name.musicxml")
        val result = original.inputStream().use { MusicXmlReader().read(it) }
        original.copyTo(File(out, "$name.original.musicxml"))
        export(out, name, result.score)
        checklist.appendLine("- **$name**: $what")
        result.warnings.forEach { checklist.appendLine("  - Not exported (expected): ${it.message}") }
    }
    File(out, "CHECKLIST.md").writeText(checklist.toString())
    println("Wrote ${out.listFiles()!!.size} files to $out")
}

private fun export(dir: File, name: String, score: Score) {
    File(dir, "$name.musicxml").outputStream().use { MusicXmlWriter().write(score, it) }
    File(dir, "$name.mxl").outputStream().use { MusicXmlWriter().writeCompressed(score, it) }
}

/** Corpus files covering v1's notation, with what each shows. */
private val CORPUS_SAMPLES = listOf(
    "01b-Pitches-Intervals" to "pitches and accidentals across the range",
    "03c-Rhythm-DivisionChange" to "durations when the file changes its divisions partway",
    "03d-Rhythm-DottedDurations-Factors" to "dotted and double-dotted notes",
    "11a-TimeSignatures" to "time signatures, including common and cut time",
    "12b-Clefs-NoKeyOrClef" to "a file with no clef or key, which soscore fills in as treble and C major",
    "21b-Chords-TwoNotes" to "two-note chords",
    "21e-Chords-PickupMeasures" to "a pickup measure and chords",
    "33b-Spanners-Tie" to "ties",
    "41a-MultiParts-Partorder" to "several parts, in order",
    "43a-PianoStaff" to "a piano grand staff",
    "43b-MultiStaff-DifferentKeys" to "a grand staff with a key change",
    "45a-SimpleRepeat" to "repeat signs",
    "46f-IncompleteMeasures" to "measures shorter than the time signature",
    "51c-MultipleRights" to "two copyright notices",
)

/** Enough measures of [LongScore] to fill 50 pages in soscore, for checking scrolling speed. */
private const val LONG_SCORE_MEASURES = 590

private const val LONG_NOTES = "a violin and piano piece of 590 measures, 50 pages in soscore, for checking how " +
    "smoothly a long score scrolls. Its notes are random; check only that it opens."

private const val EVERYTHING_NOTES = "a piano grand staff and a flute. Check: the pickup measure (numbered 0); " +
    "C minor, then E major in measure 2; 1/4 time, then common time in the piano and cut time in the flute; " +
    "treble and bass clefs, then alto and tenor in the piano's measure 2; the C minor chord; dotted and " +
    "double-dotted notes; the ties (G in the piano's measure 2, D in the flute's measure 1); the G natural and " +
    "F double sharp; the measure rests; the start and end repeat, double and final barlines; Adagio with " +
    "quarter note = 60, pp on the lower staff, mf and cresc.; and the title, subtitle, composer, lyricist and " +
    "both copyright lines."

private val CHECKLIST_HEADER = """
    # Checking soscore's MusicXML export

    Open each `.musicxml` and `.mxl` file in MuseScore 4 and in Finale or Dorico. For each, check that:

    1. It opens without errors or "corrupt file" warnings.
    2. The notes, rests, clefs, keys, times and barlines match the description below, or the `.original` file
       next to it.
    3. The `.mxl` file opens the same as the `.musicxml` file.

    Known differences, not errors:

    - Beams follow soscore's automatic beaming, which may group notes differently from the original file.
    - Page layout, fonts and spacing are the other app's own: soscore doesn't export layout.
    - Anything listed as "Not exported (expected)" is outside soscore's v1 notation and is missing on purpose.

    ## Samples

""".trimIndent() + "\n"
