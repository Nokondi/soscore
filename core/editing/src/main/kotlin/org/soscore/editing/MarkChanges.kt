package org.soscore.editing

import org.soscore.layout.AttributeKind
import org.soscore.layout.Descriptions
import org.soscore.layout.ElementRef
import org.soscore.model.Barline
import org.soscore.model.Clef
import org.soscore.model.Direction
import org.soscore.model.DirectionContent
import org.soscore.model.ElementId
import org.soscore.model.IdSource
import org.soscore.model.KeySignature
import org.soscore.model.Measure
import org.soscore.model.Score
import org.soscore.model.TimeSignature

/** This score with measure [m] of every part changed by [change]. */
internal fun Score.withMeasure(m: Int, change: (Measure) -> Measure): Score =
    copy(parts = parts.map { p -> p.copy(measures = p.measures.mapIndexed { i, x -> if (i == m) change(x) else x }) })

/** This score with measure [m] of part [part] changed by [change]. */
internal fun Score.withMeasure(part: Int, m: Int, change: (Measure) -> Measure): Score = copy(
    parts = parts.mapIndexed { p, x ->
        if (p != part) x else x.copy(measures = x.measures.mapIndexed { i, y -> if (i == m) change(y) else y })
    },
)

internal fun done(score: Score, selection: ElementRef?, done: String) =
    EditResult.Done(score, setOfNotNull(selection), done)

internal fun setClef(score: Score, part: Int, staff: Int, m: Int, clef: Clef): EditResult {
    if (score.clefAt(part, staff, m) ==
        clef
    ) {
        return EditResult.Refused("It's already a ${Descriptions.clef(clef)} here.")
    }
    val measures = score.parts[part].measures
    // The same clef as before is no change: the earlier one goes on. The same as the next change makes that one none.
    val marker = clef.takeUnless { m > 0 && score.clefAt(part, staff, m - 1) == it }
    var edited = score.withMeasure(part, m) { it.withClef(marker, staff) }
    val next = (m + 1 until measures.size).firstOrNull { measures[it].staves[staff].clef != null }
    if (next != null && measures[next].staves[staff].clef == clef) {
        edited = edited.withMeasure(part, next) { it.withClef(null, staff) }
    }
    val ref = marker?.let { ElementRef.AttributeRef(measures[m].id, AttributeKind.CLEF, staff) }
    return done(edited, ref, if (marker == null) "Removed the clef change" else "Changed the clef")
}

internal fun setKey(score: Score, m: Int, key: KeySignature): EditResult {
    if (score.keyAt(0, m) == key) return EditResult.Refused("It's already in that key here.")
    val measures = score.parts.first().measures
    val marker = key.takeUnless { m > 0 && score.keyAt(0, m - 1) == it }
    var edited = score.withMeasure(m) { it.copy(key = marker) }
    val next = (m + 1 until measures.size).firstOrNull { measures[it].key != null }
    if (next != null && measures[next].key == key) edited = edited.withMeasure(next) { it.copy(key = null) }
    val ref = marker?.let { ElementRef.AttributeRef(measures[m].id, AttributeKind.KEY) }
    return done(edited, ref, if (marker == null) "Removed the key change" else "Changed the key signature")
}

internal fun setTime(score: Score, m: Int, time: TimeSignature?, ids: IdSource): EditResult {
    if (time != null && score.timeAt(0, m) == time) {
        return EditResult.Refused("It's already in ${Descriptions.time(time).removePrefix("time signature, ")} here.")
    }
    val retimed = try {
        score.withTime(m, time, ids)
    } catch (e: UnwritableLength) {
        return EditResult.Refused(e.message.orEmpty())
    }
    val measure = retimed.score.parts.first().measures[m]
    val ref = measure.time?.let { ElementRef.AttributeRef(measure.id, AttributeKind.TIME) }
    val what = if (time == null) "Removed the time change" else "Changed the time signature"
    val change = retimed.after - retimed.before
    val counted = when {
        change > 0 -> ". ${measures(change)} added"
        change < 0 -> ". ${measures(-change)} fewer"
        else -> ""
    }
    return done(retimed.score, ref, what + counted)
}

private fun measures(n: Int) = if (n == 1) "1 measure" else "$n measures"

internal fun setBarline(score: Score, m: Int, barline: Barline): EditResult {
    val measure = score.parts.first().measures[m]
    if (measure.endBarline == barline) return EditResult.Refused("That barline is already there.")
    val edited = score.withMeasure(m) { it.copy(endBarline = barline) }
    val ref = ElementRef.BarlineRef(measure.id, start = false).takeIf { barline != Barline.REGULAR }
    return done(edited, ref, if (barline == Barline.REGULAR) "Changed to a plain barline" else "Changed the barline")
}

internal fun setStartRepeat(score: Score, m: Int, on: Boolean): EditResult {
    val measure = score.parts.first().measures[m]
    if (measure.startRepeat == on) return EditResult.Refused("A repeat already starts there.")
    val edited = score.withMeasure(m) { it.copy(startRepeat = on) }
    val ref = ElementRef.BarlineRef(measure.id, start = true).takeIf { on }
    return done(edited, ref, if (on) "Started a repeat" else "Removed the start repeat")
}

internal fun addDirection(score: Score, spot: Spot, content: DirectionContent, ids: IdSource): EditResult {
    val cap = score.capacity(spot.part, spot.measure, spot.staff)
    if (spot.tick >= cap) return EditResult.Refused(AT_THE_END)
    val measure = score.parts[spot.part].measures[spot.measure]
    val same = measure.directions.firstOrNull {
        it.staff == spot.staff && it.offset == spot.tick && it.content::class == content::class
    }
    val direction = Direction(same?.id ?: ids.next(), spot.tick, content, spot.staff, same?.placement)
    val directions = (measure.directions.filter { it !== same } + direction).sortedBy { it.offset }
    val edited = score.withMeasure(spot.part, spot.measure) { it.copy(directions = directions) }
    val what = if (same == null) "Added" else "Replaced"
    return done(edited, ElementRef.DirectionRef(direction.id), what)
}

internal fun replaceDirection(score: Score, id: ElementId, content: DirectionContent): EditResult {
    val at = score.findDirection(id) ?: return EditResult.Refused(MarkEdits.SELECT_A_PLACE)
    if (at.direction.content == content) return EditResult.Refused("That mark is already there.")
    val changed = at.direction.copy(content = content, placement = null)
    val edited = score.withMeasure(at.part, at.measure) { m ->
        m.copy(directions = m.directions.map { if (it.id == id) changed else it })
    }
    return done(edited, ElementRef.DirectionRef(id), "Replaced")
}

private const val AT_THE_END =
    "The cursor is at the end of the staff. Move it back onto a note or rest to put a mark there."
