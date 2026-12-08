package org.soscore.musicxml

import org.soscore.model.Barline
import org.soscore.model.Direction
import org.soscore.model.DirectionContent
import org.soscore.model.Duration
import org.soscore.model.DynamicMark
import org.soscore.model.Ending
import org.soscore.model.Placement

/** Reads `<direction>`: dynamics, hairpins, text and tempo marks. */
internal object DirectionReading {

    /** What one `<direction>` holds, gathered from its `<direction-type>` children. */
    private class Gathered {
        val dynamics = mutableListOf<DirectionContent>()
        val wedges = mutableListOf<XmlNode>()
        val pedals = mutableListOf<XmlNode>()
        val words = mutableListOf<String>()
        var metronome: Pair<Duration, Int>? = null
    }

    fun read(m: MeasureReader, d: XmlNode) {
        val part = m.part
        val staff = ((d.childText("staff")?.toIntOrNull() ?: 1) - 1).takeIf { it in 0 until part.staves } ?: 0
        val offset = maxOf(0, m.cursor + part.ticks(d.childText("offset")))
        val placement = when (d.attr("placement")) {
            "above" -> Placement.ABOVE
            "below" -> Placement.BELOW
            else -> null
        }
        val g = Gathered()
        for (item in d.children("direction-type").flatMap { it.children }) gather(m, item, g)

        val text = g.words.joinToString(" ")
        val metronome = g.metronome
        // Words go with a metronome mark, or with a tempo for playback, as a tempo mark; otherwise they're text.
        val textOrTempo = when {
            metronome != null -> DirectionContent.Tempo(text, metronome.first, metronome.second)
            text.isEmpty() -> null
            d.child("sound")?.attr("tempo") != null -> DirectionContent.Tempo(text)
            else -> DirectionContent.Text(text)
        }
        for (content in g.dynamics + listOfNotNull(textOrTempo)) {
            m.directions += Direction(part.newId(), offset, content, staff, placement)
        }
        hairpins(m, g.wedges, offset, staff, placement)
        pedals(m, g.pedals, offset, staff, placement)
    }

    /** A pedal's start is a direction, its length found when it comes up; a change ends one and starts another. */
    private fun pedals(m: MeasureReader, pedals: List<XmlNode>, offset: Int, staff: Int, placement: Placement?) {
        for (pedal in pedals) {
            val (id, content) = m.part.hairpins.readPedal(pedal, staff, m.part.measures.size, offset) ?: continue
            m.directions += Direction(id, offset, content, staff, placement)
        }
    }

    /**
     * A hairpin's start is a direction, its length found when its stop is read; its stop is nothing of its own.
     */
    private fun hairpins(m: MeasureReader, wedges: List<XmlNode>, offset: Int, staff: Int, placement: Placement?) {
        for (wedge in wedges) {
            val (id, hairpin) = m.part.hairpins.read(wedge, staff, m.part.measures.size, offset) ?: continue
            m.directions += Direction(id, offset, hairpin, staff, placement)
        }
    }

    private fun gather(m: MeasureReader, item: XmlNode, g: Gathered) {
        when (item.name) {
            "dynamics" -> g.dynamics += dynamics(m, item)

            "wedge" -> g.wedges += item

            "pedal" -> g.pedals += item

            // Whitespace kept where the file asks, as in <words xml:space="preserve">  dolce</words>.
            "words" -> item.words.takeIf { it.isNotBlank() }?.let(g.words::add)

            "metronome" -> g.metronome = metronome(m, item) ?: g.metronome

            else -> m.part.warn(OTHER_DIRECTIONS[item.name] ?: "Other directions were left out")
        }
    }

    private fun dynamics(m: MeasureReader, d: XmlNode): List<DirectionContent> = d.children.mapNotNull { mark ->
        val known = DynamicMark.entries.firstOrNull { it.name.lowercase() == mark.name }
        if (known ==
            null
        ) {
            m.part.warn("Dynamics other than ppp to fff, sf, sfz, rfz and fp, such as sfp, were left out")
        }
        known?.let { DirectionContent.Dynamic(it) }
    }

    /** A metronome mark such as quarter note = 120. Null, with a warning, for any other kind. */
    private fun metronome(m: MeasureReader, node: XmlNode): Pair<Duration, Int>? {
        val value = NoteReading.NOTE_TYPES[node.childText("beat-unit")]
        val dots = node.children("beat-unit-dot").size
        val beat = value?.takeIf { node.children("beat-unit").size == 1 }
            ?.let { runCatching { Duration(it, dots) }.getOrNull() }
        val perMinute = node.childText("per-minute")?.toIntOrNull()?.takeIf { it > 0 }
        if (beat == null || perMinute == null) {
            m.part.warn("Metronome marks other than a note = a number were left out")
            return null
        }
        return beat to perMinute
    }

    private val OTHER_DIRECTIONS = mapOf(
        "octave-shift" to "Octave lines, such as 8va, were left out",
        "rehearsal" to "Rehearsal marks were left out",
        "segno" to "Segno and coda signs were left out",
        "coda" to "Segno and coda signs were left out",
    )
}

/** Reads `<barline>`: double and final barlines, and repeat signs. */
internal object BarlineReading {

    fun read(m: MeasureReader, b: XmlNode) {
        val part = m.part
        b.child("ending")?.let { ending(m, it, left = b.attr("location") == "left") }
        if (b.has("fermata") || b.has("segno") || b.has("coda")) part.warn("Other barline markings were left out")
        val style = b.childText("bar-style")
        val repeat = b.child("repeat")?.attr("direction")
        if ((b.child("repeat")?.attr("times") ?: "2") !=
            "2"
        ) {
            part.warn("Repeat counts, such as play 3 times, were left out")
        }
        when (b.attr("location") ?: "right") {
            "left" -> readLeft(m, style, repeat)

            // A barline holding only an ending (or a fermata) leaves the barline as another set it.
            "right" -> if (style != null || repeat != null) m.endBarline = right(m, style, repeat)

            // A barline partway through a measure.
            else -> part.warn(STYLE_WARNING)
        }
    }

    /**
     * An `<ending>`: its start, from this measure on, with its numbers ("1", "1, 2"), or its stop or discontinue, at
     * this measure's end (or, on its [left] barline, before it). An ending with numbers SOScore can't read is left
     * out with a warning.
     */
    private fun ending(m: MeasureReader, e: XmlNode, left: Boolean) {
        when (e.attr("type")) {
            "start" -> {
                val numbers = e.attr("number").orEmpty().split(Regex("[^0-9]+")).mapNotNull { it.toIntOrNull() }
                    .filter { it >= 1 }.distinct().sorted()
                m.part.ending = if (numbers.isEmpty()) {
                    m.part.warn("Endings without numbers were left out")
                    null
                } else {
                    Ending(numbers)
                }
            }

            "stop", "discontinue" -> if (left) m.part.ending = null else m.endingStops = true
        }
    }

    private fun readLeft(m: MeasureReader, style: String?, repeat: String?) {
        if (repeat == "forward") {
            m.startRepeat = true
        } else if (style != null && style !in PLAIN_LEFT_STYLES) {
            m.part.warn(STYLE_WARNING)
        }
    }

    private fun right(m: MeasureReader, style: String?, repeat: String?): Barline = when {
        repeat == "backward" -> Barline.REPEAT_END
        style == "light-light" -> Barline.DOUBLE
        style == "light-heavy" -> Barline.FINAL
        else -> Barline.REGULAR.also { if (style != null && style != "regular") m.part.warn(STYLE_WARNING) }
    }

    /** Left-hand styles that are the plain default, or only go with a start repeat. */
    private val PLAIN_LEFT_STYLES = setOf("regular", "heavy-light")
    private const val STYLE_WARNING =
        "Barlines SOScore doesn't support yet, such as dashed barlines, were shown as plain barlines"
}
