package org.soscore.musicxml

import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.test.assertEquals
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.DynamicTest
import org.junit.jupiter.api.TestFactory
import org.soscore.model.DirectionContent
import org.soscore.model.Score

/**
 * Round-trips every file in the test corpus: the MIT-licensed MusicXML test suite in the test resources, plus
 * anything in `corpus-local/` (see its README). For each file, reading it, writing it and reading it again must
 * give the same score, and the written file must read without warnings, as plain MusicXML and as .mxl.
 *
 * What each file loses on import (content outside the v1 scope) is listed in
 * `build/reports/musicxml-corpus.txt`, to review by hand.
 */
class CorpusTest {

    @TestFactory
    fun `corpus files round-trip without losing what soscore keeps`(): List<DynamicTest> = corpusFiles().map { file ->
        DynamicTest.dynamicTest(file.name) { roundTrip(file) }
    }

    private fun roundTrip(file: File) {
        val first = file.inputStream().use { MusicXmlReader().read(it) }
        report[file.name] = first.warnings.map { it.message }

        val plain = readMusicXml(first.score.toMusicXml())
        assertEquals(emptyList(), plain.warnings, "what soscore writes, it reads without loss")
        assertEquals(first.score.comparable(), plain.score.comparable())

        val compressed = ByteArrayOutputStream().also { MusicXmlWriter().writeCompressed(first.score, it) }
        assertEquals(
            first.score.comparable(),
            MusicXmlReader().read(compressed.toByteArray().inputStream()).score.comparable(),
        )
    }

    /**
     * The score with plain identities, and with the one known gap allowed for: a tempo mark with text but no
     * metronome mark is saved as text (see [MusicXmlWriter]).
     */
    private fun Score.comparable(): Score = withPlainIds().copy(
        parts = withPlainIds().parts.map { part ->
            part.copy(
                measures = part.measures.map { m ->
                    m.copy(
                        directions = m.directions.map { d ->
                            val c = d.content
                            if (c is DirectionContent.Tempo &&
                                c.beat == null
                            ) {
                                d.copy(content = DirectionContent.Text(c.text))
                            } else {
                                d
                            }
                        },
                    )
                },
            )
        },
    )

    companion object {
        private val report = sortedMapOf<String, List<String>>()

        private fun corpusFiles(): List<File> {
            val bundled = File(checkNotNull(CorpusTest::class.java.getResource("/corpus")) { "corpus missing" }.toURI())
            val local = System.getProperty("soscore.corpus.local")?.let(::File)
            return listOfNotNull(bundled, local).flatMap { dir ->
                dir.walk().filter { it.isFile && it.extension.lowercase() in EXTENSIONS }.sortedBy { it.name }.toList()
            }
        }

        private val EXTENSIONS = setOf("musicxml", "xml", "mxl")

        @JvmStatic
        @AfterAll
        fun writeReport() {
            val path = System.getProperty("soscore.corpus.report") ?: return
            val text = buildString {
                appendLine("What each corpus file loses on import (${report.size} files)")
                appendLine()
                for ((name, warnings) in report) {
                    appendLine(name + if (warnings.isEmpty()) ": nothing" else ":")
                    warnings.forEach { appendLine("  - $it") }
                }
            }
            File(path).apply { parentFile.mkdirs() }.writeText(text)
        }
    }
}
