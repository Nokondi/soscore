package org.soscore.layout

import org.soscore.layout.smufl.Bravura
import org.soscore.layout.smufl.Glyph
import org.soscore.model.TimeSymbol

/** Staff steps the two numbers of a time signature are centred on. */
private const val TIME_SIG_UPPER_STEP = 6
private const val TIME_SIG_LOWER_STEP = 2

/**
 * Draws this staff's clef, key and time in the [columns] shared with the other staves: at the start of a line
 * ([atStart]) the clef, key and any new time; partway through, only key and time changes.
 */
internal fun StaffDrawer.attributes(columns: AttributeColumns, ctx: Context, atStart: Boolean) {
    columns.clefX?.let { clef(it, ctx) }
    columns.keyX?.takeIf { AttributeMetrics.drawsKey(ctx, atStart) }?.let { keySignature(it, ctx) }
    columns.timeX?.takeIf { ctx.timeChanged }?.let { timeSignature(it, ctx) }
}

private fun StaffDrawer.clef(x: Float, ctx: Context) {
    val owner = ElementRef.AttributeRef(ctx.clefSource, AttributeKind.CLEF, staff)
    glyph(NotationRules.clefGlyph(ctx.clef), x, y(NotationRules.clefStep(ctx.clef)), owner)
}

/**
 * Room taken at the end of a measure by the smaller clef for a change in the next measure ([next]), or 0 if the
 * next measure doesn't change clef. The clef goes before the barline, so the measure it changes starts with its
 * key, time or notes.
 */
internal fun clefChangeWidth(next: Context?): Float = if (next?.clefChanged == true) {
    Engraving.CLEF_CHANGE_GAP + Bravura.metrics(NotationRules.clefGlyph(next.clef, change = true)).advance
} else {
    0f
}

/**
 * The smaller clef at the end of a measure, before the barline, for the clef change in the next measure ([next]).
 * Mid-line, this is the change itself. At the end of a line it warns of the change, and the next line starts with
 * the full-size clef. Both refer to the measure that changes clef.
 */
internal fun StaffDrawer.clefChange(x0: Float, next: Context) {
    val owner = ElementRef.AttributeRef(next.clefSource, AttributeKind.CLEF, staff)
    val glyph = NotationRules.clefGlyph(next.clef, change = true)
    glyph(glyph, x0 + Engraving.CLEF_CHANGE_GAP, y(NotationRules.clefStep(next.clef)), owner)
}

/**
 * At the end of a line, after its last barline, the key and time changes the next line starts with ([next]), laid
 * out in [columns], to warn of them. They're drawn only: not tapped, and not in the reading order, as the change
 * itself, at the start of the next line, is where it's selected and heard.
 */
internal fun StaffDrawer.changesAhead(columns: AttributeColumns, next: Context) {
    val warning = StaffDrawer(staffTop, staff).apply { attributes(columns, next, atStart = false) }
    items += warning.items
}

/**
 * Naturals cancelling the previous key's accidentals (where the key changes), then the new key's accidentals.
 * The whole group is one hit target, so a change to C major, drawn as naturals only, can still be selected.
 */
private fun StaffDrawer.keySignature(x0: Float, ctx: Context) {
    val owner = ElementRef.AttributeRef(ctx.keySource, AttributeKind.KEY, staff)
    var x = x0
    fun draw(glyph: Glyph, steps: List<Int>) {
        for (step in steps) {
            glyph(glyph, x, y(step), owner, hit = false)
            x += AttributeMetrics.keyGlyphWidth(glyph)
        }
    }
    draw(Glyph.AccidentalNatural, AttributeMetrics.keyCancellations(ctx))
    draw(AttributeMetrics.keyAccidental(ctx.key), NotationRules.keySignatureSteps(ctx.clef, ctx.key))
    hits += HitTarget(owner, Rect(x0, y(Staff.FIRST_LEDGER_ABOVE), x, y(Staff.FIRST_LEDGER_BELOW)))
}

private fun StaffDrawer.timeSignature(x: Float, ctx: Context) {
    val owner = ElementRef.AttributeRef(ctx.timeSource, AttributeKind.TIME, staff)
    val width = AttributeMetrics.timeWidth(ctx.time)
    when (ctx.time.symbol) {
        TimeSymbol.COMMON -> glyph(Glyph.TimeSigCommon, x, y(Staff.MIDDLE_LINE), owner)

        TimeSymbol.CUT -> glyph(Glyph.TimeSigCutCommon, x, y(Staff.MIDDLE_LINE), owner)

        TimeSymbol.NUMBERS -> {
            timeNumber(ctx.time.beats, x, width, TIME_SIG_UPPER_STEP, owner)
            timeNumber(ctx.time.beatType, x, width, TIME_SIG_LOWER_STEP, owner)
            val box = Rect(x, y(Staff.TOP_LINE), x + width, y(Staff.BOTTOM_LINE))
            hits += HitTarget(owner, box.inflate(Engraving.HIT_SLOP))
        }
    }
}

/** One number of a time signature, centred in [width]. */
private fun StaffDrawer.timeNumber(number: Int, x: Float, width: Float, step: Int, owner: ElementRef) {
    val digits = AttributeMetrics.timeDigits(number)
    var dx = x + (width - AttributeMetrics.digitsWidth(digits)) / 2
    for (d in digits) {
        glyph(d, dx, y(step), owner, hit = false)
        dx += Bravura.metrics(d).advance
    }
}
