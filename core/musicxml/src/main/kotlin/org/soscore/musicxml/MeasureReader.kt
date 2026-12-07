package org.soscore.musicxml

import org.soscore.model.Barline
import org.soscore.model.Clef
import org.soscore.model.Direction
import org.soscore.model.Duration
import org.soscore.model.Event
import org.soscore.model.Grace
import org.soscore.model.KeySignature
import org.soscore.model.Measure
import org.soscore.model.NoteValue
import org.soscore.model.Part
import org.soscore.model.RestEvent
import org.soscore.model.StaffMeasure
import org.soscore.model.TimeSignature

/** An event and where it starts in the measure, in ticks. [length] is its time in the file. */
internal class Placed(val start: Int, var event: Event, val length: Int)

/**
 * Reads one `<measure>`. Notes are placed on a time cursor that `<backup>` and `<forward>` move, so each staff's
 * events can be put in order afterwards. Anything that isn't kept (other voices, tuplets, grace notes) is left
 * out and the gap it leaves is filled with rests, so every measure still adds up.
 */
internal class MeasureReader(val part: PartReader, private val node: XmlNode) {
    /** Current position in the measure, in ticks. */
    var cursor = 0

    /** Furthest position reached: the measure's length as written. */
    private var end = 0

    /** Each staff's events in the first voice found on that staff. */
    val placed = List(Part.MAX_STAVES) { mutableListOf<Placed>() }
    val firstVoice = arrayOfNulls<String>(Part.MAX_STAVES)

    /** Grace notes read on each staff, waiting for the note they go before. */
    val pendingGraces = List(Part.MAX_STAVES) { mutableListOf<Grace>() }

    /** Where the last note started, and whether it was left out, for the chord notes that follow it. */
    var lastStart = 0
    var lastSkipped = false

    val directions = mutableListOf<Direction>()

    /** Changes set at the start of this measure. Null where nothing changes. */
    val clefs = arrayOfNulls<Clef>(Part.MAX_STAVES)
    var key: KeySignature? = null
    var time: TimeSignature? = null
    var startRepeat = false
    var endBarline = Barline.REGULAR

    /** Whether an ending stops at this measure's end: the ending it's in doesn't go on into the next. */
    var endingStops = false

    /**
     * True at the very start of the measure, where attribute changes belong to this measure. This includes after
     * a `<backup>` to the start, as grand-staff files do before the second staff's notes.
     */
    val atStart: Boolean get() = cursor == 0

    /** Moves the cursor. Throws if the measure grows longer than any real one: see [PartReader.checkLength]. */
    fun advance(ticks: Int) {
        cursor = maxOf(0, cursor + ticks)
        end = maxOf(end, cursor)
        part.checkLength(end)
    }

    fun read(): Measure {
        applyPending()
        for (child in node.children) {
            when (child.name) {
                "attributes" -> AttributesReading.read(this, child)
                "note" -> NoteReading.read(this, child)
                "backup" -> advance(-part.ticks(child.childText("duration")))
                "forward" -> advance(part.ticks(child.childText("duration")))
                "direction" -> DirectionReading.read(this, child)
                "barline" -> BarlineReading.read(this, child)
                "harmony" -> part.warn("Chord symbols were left out")
                "figured-bass" -> part.warn("Figured bass was left out")
                in IGNORED -> Unit
                else -> part.warn("Other markings were left out")
            }
        }
        // Grace notes after the last note (after-graces) have nothing to go before.
        if (pendingGraces.any { it.isNotEmpty() }) part.warn(NoteReading.GRACES_LEFT_OUT)
        return build()
    }

    private fun applyPending() {
        val pending = part.pending
        if (pending.isEmpty) return
        pending.clefs.forEachIndexed { i, clef -> clef?.let { changeClef(i, it) } }
        pending.key?.let(::changeKey)
        pending.time?.let(::changeTime)
        pending.clear()
    }

    /**
     * The clefs, key and time in effect before this measure. A change is recorded only if it differs from these,
     * so a change that is undone within the measure (such as a held mid-measure change, then the file's own
     * change back) records nothing.
     */
    private val clefsBefore = part.clefs.copyOf()
    private val keyBefore = part.key
    private val timeBefore = part.time

    /** Records a clef for this measure if it differs from the one before it, or this is the first measure. */
    fun changeClef(staff: Int, clef: Clef) {
        clefs[staff] = clef.takeIf { part.isFirstMeasure || it != clefsBefore[staff] }
        part.clefs[staff] = clef
    }

    fun changeKey(key: KeySignature) {
        this.key = key.takeIf { part.isFirstMeasure || it != keyBefore }
        part.key = key
    }

    fun changeTime(time: TimeSignature) {
        this.time = time.takeIf { part.isFirstMeasure || it != timeBefore }
        part.time = time
    }

    private fun build(): Measure {
        val staves = part.staves
        if (part.isFirstMeasure) {
            // The first measure always says which clef each staff starts with: treble, and bass below it.
            for (i in 0 until staves) if (part.clefs[i] == null) changeClef(i, if (i == 0) Clef.TREBLE else Clef.BASS)
            if (key == null) changeKey(part.key ?: KeySignature.C_MAJOR)
        }
        val pickup = part.isFirstMeasure && node.attr("implicit") == "yes"
        return Measure(
            id = part.newId(),
            staves = (0 until staves).map { StaffMeasure(eventsFor(it, pickup), clefs[it]) },
            key = key,
            time = time,
            pickup = pickup,
            startRepeat = startRepeat,
            endBarline = endBarline,
            directions = directions.filter { it.staff < staves }.sortedWith(compareBy({ it.offset }, { it.staff })),
            ending = part.ending,
        ).also { if (endingStops) part.ending = null }
    }

    /** Staff [staff]'s events in order, with rests filling any gaps. */
    private fun eventsFor(staff: Int, pickup: Boolean): List<Event> {
        val notes = placed[staff].sortedBy { it.start }
        if (notes.isEmpty() && !pickup) return listOf(RestEvent(part.newId(), Duration.WHOLE, fullMeasure = true))
        val events = mutableListOf<Event>()
        var position = 0
        for (p in notes) {
            if (p.start < position) {
                part.warn("Overlapping notes were left out")
                continue
            }
            events += rests(p.start - position)
            events += p.event
            position = p.start + p.length
        }
        events += rests(end - position)
        return events
    }

    /** Rests filling [ticks], longest first. */
    private fun rests(ticks: Int): List<Event> {
        val result = mutableListOf<Event>()
        var left = ticks
        for (value in NoteValue.entries) {
            while (left >= value.ticks) {
                result += RestEvent(part.newId(), Duration(value))
                left -= value.ticks
            }
        }
        return result
    }

    private companion object {
        /** Layout, playback and linking information that soscore works out for itself or doesn't need. */
        val IGNORED = setOf("print", "sound", "bookmark", "link", "grouping", "listening")
    }
}
