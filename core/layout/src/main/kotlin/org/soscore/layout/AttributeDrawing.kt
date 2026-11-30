package org.soscore.layout

import org.soscore.layout.smufl.Bravura
import org.soscore.layout.smufl.Glyph
import org.soscore.model.TimeSymbol

/** Staff steps the two numbers of a time signature are centred on. */
private const val TIME_SIG_UPPER_STEP = 6
private const val TIME_SIG_LOWER_STEP = 2

/**
 * Draws the requested attributes in order. At the start of a system each one is preceded by a gap;
 * at a mid-system change each one is followed by a gap. Returns the x after the last one.
 */
internal fun StaffDrawer.attributes(
    x0: Float,
    ctx: Context,
    clef: Boolean,
    key: Boolean,
    time: Boolean,
    leadingGap: Boolean,
): Float {
    val before = if (leadingGap) Engraving.ATTRIBUTE_GAP else 0f
    val after = if (leadingGap) 0f else Engraving.ATTRIBUTE_GAP
    var x = x0
    if (clef) x = clef(x + before, ctx) + after
    if (key && AttributeMetrics.hasKey(ctx)) x = keySignature(x + before, ctx) + after
    if (time) x = timeSignature(x + before, ctx) + after
    return x
}

private fun StaffDrawer.clef(x: Float, ctx: Context): Float {
    val owner = ElementRef.AttributeRef(ctx.clefSource.id, AttributeKind.CLEF)
    glyph(NotationRules.clefGlyph(ctx.clef), x, y(NotationRules.clefStep(ctx.clef)), owner)
    return x + AttributeMetrics.clefWidth(ctx)
}

/**
 * Naturals cancelling the previous key's accidentals (where the key changes), then the new key's accidentals.
 * The whole group is one hit target, so a change to C major, drawn as naturals only, can still be selected.
 */
private fun StaffDrawer.keySignature(x0: Float, ctx: Context): Float {
    val owner = ElementRef.AttributeRef(ctx.keySource.id, AttributeKind.KEY)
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
    return x
}

private fun StaffDrawer.timeSignature(x: Float, ctx: Context): Float {
    val owner = ElementRef.AttributeRef(ctx.timeSource.id, AttributeKind.TIME)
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
    return x + width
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
