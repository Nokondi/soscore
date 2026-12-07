package org.soscore.musicxml

import org.soscore.model.Barline
import org.soscore.model.Clef
import org.soscore.model.DirectionContent
import org.soscore.model.Duration
import org.soscore.model.ElementId
import org.soscore.model.EndingBracket
import org.soscore.model.Endings
import org.soscore.model.Event
import org.soscore.model.Glides
import org.soscore.model.KeyMode
import org.soscore.model.KeySignature
import org.soscore.model.Measure
import org.soscore.model.MeasureTimes
import org.soscore.model.Part
import org.soscore.model.Pitch
import org.soscore.model.RestEvent
import org.soscore.model.Score
import org.soscore.model.ScoreMetadata
import org.soscore.model.Slurs
import org.soscore.model.TimeSignature
import org.soscore.model.TimeSymbol

/** Writes one [Part]'s `<part>` element. */
internal class PartWriter(private val xml: Xml, val part: Part, private val id: String) {
    /** Ticks per MusicXML duration unit: the largest that divides every length and offset in the part. */
    val unit: Int

    /** The key and time in effect at the measure being written. */
    var key = KeySignature.C_MAJOR
        private set
    var time = TimeSignature.FOUR_FOUR
        private set

    /** For each staff, the clef in effect at the measure being written. */
    val clefs = MutableList(part.staves) { Clef.TREBLE }

    /**
     * The `<slur>` marks each note or chord carries, by event: (type, number) pairs, stops first. Each slur takes the
     * lowest number not in use by the slurs open there, counting those stopping on its note, so nested slurs and
     * slurs starting where another ends are told apart.
     */
    val slurMarks: Map<ElementId, List<Pair<String, Int>>> = buildMap<ElementId, MutableList<Pair<String, Int>>> {
        for (staff in 0 until part.staves) {
            val slurs = Slurs.of(part, staff)
            val starting = slurs.associateBy { it.from }
            val open = HashMap<ElementId, MutableList<Int>>()
            for (event in part.measures.flatMap { it.staves[staff].events }) {
                val stopping = open.remove(event.id).orEmpty()
                stopping.forEach { getOrPut(event.id) { mutableListOf() } += "stop" to it }
                val slur = starting[event.id] ?: continue
                val inUse = open.values.flatten().toSet() + stopping
                val number = generateSequence(1) { it + 1 }.first { it !in inUse }
                getOrPut(event.id) { mutableListOf() } += "start" to number
                open.getOrPut(slur.to) { mutableListOf() } += number
            }
        }
    }

    /**
     * The `<glissando>` and `<slide>` marks each note carries, by event and note index: each glide's notes, paired
     * from the lowest up, numbered from 1 within it, so a chord's glides are told apart.
     */
    val glideMarks: Map<Pair<ElementId, Int>, List<GlideMark>> =
        buildMap<Pair<ElementId, Int>, MutableList<GlideMark>> {
            for (staff in 0 until part.staves) {
                for (glide in Glides.of(part, staff)) {
                    glide.pairs.forEachIndexed { k, (a, b) ->
                        getOrPut(glide.to.id to b) { mutableListOf() } += GlideMark(glide.kind, start = false, k + 1)
                        getOrPut(glide.from.id to a) { mutableListOf() } += GlideMark(glide.kind, start = true, k + 1)
                    }
                }
            }
        }

    /** Where each measure starts in the part's time, for where its hairpins stop. */
    private val starts = MeasureTimes.starts(Score(ScoreMetadata(), listOf(part)))

    /**
     * The number of each hairpin's `<wedge>`, by direction: the lowest not in use by a hairpin still open on its staff
     * where it starts, so overlapping ones are told apart. Readers pair them by staff and number, as a part's staves
     * are written one after the other.
     */
    val hairpinNumbers: Map<ElementId, Int>

    /** Where each hairpin stops, by (measure index, staff): its offset in the measure and its number. */
    val hairpinStops: Map<Pair<Int, Int>, List<Pair<Int, Int>>>

    /** Where each pedal comes up, by (measure index, staff): its offset in the measure, and the pedal. */
    val pedalStops: Map<Pair<Int, Int>, List<Pair<Int, DirectionContent.Pedal>>>

    init {
        val hairpins = part.measures.flatMapIndexed { m, measure ->
            measure.directions.mapNotNull { d ->
                (d.content as? DirectionContent.Hairpin)?.let { Triple(d, starts[m] + d.offset, it.length) }
            }
        }.sortedBy { it.second }
        val numbers = mutableMapOf<ElementId, Int>()
        val stops = mutableMapOf<Pair<Int, Int>, MutableList<Pair<Int, Int>>>()
        val openOn = mutableMapOf<Int, MutableList<Pair<Int, Int>>>()
        for ((d, start, length) in hairpins) {
            val open = openOn.getOrPut(d.staff) { mutableListOf() }
            open.removeAll { it.first <= start }
            val number = generateSequence(1) { it + 1 }.first { n -> open.none { it.second == n } }
            numbers[d.id] = number
            open += start + length to number
            val end = MeasureTimes.locate(starts, start + length, asEnd = true)
            stops.getOrPut(end.measure to d.staff) { mutableListOf() } += end.offset to number
        }
        hairpinNumbers = numbers
        hairpinStops = stops
        val pedals = mutableMapOf<Pair<Int, Int>, MutableList<Pair<Int, DirectionContent.Pedal>>>()
        part.measures.forEachIndexed { m, measure ->
            for (d in measure.directions) {
                val pedal = d.content as? DirectionContent.Pedal ?: continue
                val end = MeasureTimes.locate(starts, starts[m] + d.offset + pedal.length, asEnd = true)
                pedals.getOrPut(end.measure to d.staff) { mutableListOf() } += end.offset to pedal
            }
        }
        pedalStops = pedals
    }

    /** For each staff, the pitches tied into the next event, carried across barlines. */
    val tiedIn = List(part.staves) { mutableSetOf<Pitch>() }

    /** Length of the measure being written, in ticks. */
    private var measureLength = TimeSignature.FOUR_FOUR.measureTicks

    /** Ticks [event] lasts: a full-measure rest lasts the whole measure. */
    fun length(event: Event): Int = if (event is RestEvent && event.fullMeasure) measureLength else event.duration.ticks

    /**
     * Starts measure [m]: updates the key and time in effect, and the measure's length. A pickup is as long as
     * its longest staff (not counting measure rests), however long the time signature says a measure is.
     */
    private fun enter(m: Measure) {
        m.key?.let { key = it }
        m.time?.let { time = it }
        m.staves.forEachIndexed { s, staff -> staff.clef?.let { clefs[s] = it } }
        val written = m.staves.maxOf { s ->
            s.events.sumOf {
                if (it is RestEvent &&
                    it.fullMeasure
                ) {
                    0
                } else {
                    it.duration.ticks
                }
            }
        }
        measureLength = if (m.pickup && written > 0) written else time.measureTicks
    }

    init {
        // Works out the unit by going through the part once; then starts again for writing.
        unit = commonUnit()
        key = KeySignature.C_MAJOR
        time = TimeSignature.FOUR_FOUR
    }

    /** [ticks] in MusicXML duration units. */
    fun units(ticks: Int): Int = ticks / unit

    fun write() = xml.tag("part", "id" to id) {
        part.measures.forEachIndexed { i, m ->
            enter(m)
            writeMeasure(i, m)
        }
    }

    private fun Xml.writeMeasure(index: Int, m: Measure) {
        val hasPickup = part.measures.first().pickup
        val number = if (hasPickup) index else index + 1
        tag("measure", "number" to "$number", "implicit" to if (m.pickup) "yes" else null) {
            val bracket = brackets.firstOrNull { index in it.first..it.last }
            val starts = bracket?.first == index
            if (m.startRepeat || starts) {
                tag("barline", "location" to "left") {
                    if (m.startRepeat) text("bar-style", "heavy-light")
                    if (bracket != null && starts) tag("ending", "number" to numbers(bracket), "type" to "start")
                    if (m.startRepeat) tag("repeat", "direction" to "forward")
                }
            }
            attributes(index == 0, m)
            var previousLength = 0
            m.staves.forEachIndexed { s, staff ->
                if (s > 0) tag("backup") { text("duration", units(previousLength)) }
                previousLength = StaffWriting.write(this, this@PartWriter, index, m, s, staff.events)
            }
            rightBarline(m.endBarline, bracket?.takeIf { it.last == index })
        }
    }

    private fun Xml.attributes(first: Boolean, m: Measure) {
        val clefs = m.staves.map { it.clef }
        val changes = m.key != null || m.time != null || clefs.any { it != null }
        if (!first && !changes) return
        tag("attributes") {
            if (first) text("divisions", Duration.TICKS_PER_QUARTER / unit)
            m.key?.let { k ->
                tag("key") {
                    text("fifths", k.fifths)
                    text("mode", if (k.mode == KeyMode.MINOR) "minor" else "major")
                }
            }
            m.time?.let { t ->
                tag("time", "symbol" to SYMBOLS[t.symbol]) {
                    text("beats", t.beats)
                    text("beat-type", t.beatType)
                }
            }
            if (first && part.staves > 1) text("staves", part.staves)
            clefs.forEachIndexed { s, clef ->
                clef?.let {
                    val (sign, line) = CLEFS.getValue(it)
                    tag("clef", "number" to if (part.staves > 1) "${s + 1}" else null) {
                        text("sign", sign)
                        text("line", line)
                    }
                }
            }
        }
    }

    /** The barline ending a measure, with the ending [stopping] there, if one is: stopped with a hook, or not. */
    private fun Xml.rightBarline(barline: Barline, stopping: EndingBracket?) {
        if (barline == Barline.REGULAR && stopping == null) return
        tag("barline", "location" to "right") {
            if (barline != Barline.REGULAR) {
                text("bar-style", if (barline == Barline.DOUBLE) "light-light" else "light-heavy")
            }
            stopping?.let {
                val type = if (Endings.closed(part.measures, it)) "stop" else "discontinue"
                tag("ending", "number" to numbers(it), "type" to type)
            }
            if (barline == Barline.REPEAT_END) tag("repeat", "direction" to "backward")
        }
    }

    /** The part's ending brackets. */
    private val brackets = Endings.of(part.measures)

    /** An ending's numbers as MusicXML writes them: "1", "1, 2". */
    private fun numbers(bracket: EndingBracket) = bracket.ending.numbers.joinToString(", ")

    /** The largest number of ticks that divides every length, staff length and direction offset in the part. */
    private fun commonUnit(): Int {
        var g = Duration.TICKS_PER_QUARTER
        for (m in part.measures) {
            enter(m)
            for (staff in m.staves) for (event in staff.events) g = gcd(g, length(event))
            for (d in m.directions) g = gcd(g, d.offset)
        }
        for (stops in hairpinStops.values) for ((offset, _) in stops) g = gcd(g, offset)
        return g
    }

    private tailrec fun gcd(a: Int, b: Int): Int = if (b == 0) a else gcd(b, a % b)

    private companion object {
        val CLEFS = mapOf(
            Clef.TREBLE to ("G" to 2),
            Clef.BASS to ("F" to 4),
            Clef.ALTO to ("C" to 3),
            Clef.TENOR to ("C" to 4),
        )
        val SYMBOLS = mapOf(TimeSymbol.COMMON to "common", TimeSymbol.CUT to "cut", TimeSymbol.NUMBERS to null)
    }
}
