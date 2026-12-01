package org.soscore.layout

import kotlin.math.abs
import org.soscore.layout.smufl.Bravura
import org.soscore.layout.smufl.Glyph
import org.soscore.model.KeySignature
import org.soscore.model.TimeSignature
import org.soscore.model.TimeSymbol

/** Widths of clefs, key signatures and time signatures, in staff spaces. */
internal object AttributeMetrics {

    fun clefWidth(ctx: Context): Float = Bravura.metrics(NotationRules.clefGlyph(ctx.clef)).advance

    fun keyAccidental(key: KeySignature): Glyph = if (key.fifths > 0) Glyph.AccidentalSharp else Glyph.AccidentalFlat

    /**
     * Staff positions of the naturals drawn before the key signature, cancelling accidentals the previous key
     * had. Only where the key actually changes; reminder keys at the start of later lines have none.
     */
    fun keyCancellations(ctx: Context): List<Int> = if (ctx.keyChanged) {
        NotationRules.keyCancellationSteps(ctx.clef, ctx.previousKey, ctx.key)
    } else {
        emptyList()
    }

    /** Whether there is a key signature to draw: accidentals, cancelling naturals, or both. */
    fun hasKey(ctx: Context): Boolean = ctx.key.fifths != 0 || keyCancellations(ctx).isNotEmpty()

    /** Width of the cancelling naturals plus the key signature's accidentals. */
    fun keyWidth(ctx: Context): Float = keyCancellations(ctx).size * keyGlyphWidth(Glyph.AccidentalNatural) +
        abs(ctx.key.fifths) * keyGlyphWidth(keyAccidental(ctx.key))

    fun keyGlyphWidth(glyph: Glyph): Float = Bravura.metrics(glyph).advance + Engraving.KEY_ACCIDENTAL_GAP

    fun timeDigits(n: Int): List<Glyph> = n.toString().map { NotationRules.timeSigDigit(it.digitToInt()) }

    fun digitsWidth(digits: List<Glyph>): Float = digits.sumOf { Bravura.metrics(it).advance.toDouble() }.toFloat()

    fun timeWidth(time: TimeSignature): Float = when (time.symbol) {
        TimeSymbol.COMMON -> Bravura.metrics(Glyph.TimeSigCommon).advance
        TimeSymbol.CUT -> Bravura.metrics(Glyph.TimeSigCutCommon).advance
        TimeSymbol.NUMBERS -> maxOf(digitsWidth(timeDigits(time.beats)), digitsWidth(timeDigits(time.beatType)))
    }

    /** Width of the clef, key and (when it is new) time signature at the start of each system. */
    fun prefixWidth(ctx: Context): Float {
        var w = Engraving.ATTRIBUTE_GAP + clefWidth(ctx)
        if (hasKey(ctx)) w += Engraving.ATTRIBUTE_GAP + keyWidth(ctx)
        if (ctx.timeChanged) w += Engraving.ATTRIBUTE_GAP + timeWidth(ctx.time)
        return w
    }

    /**
     * Width of key and time changes drawn at the start of a measure that doesn't start a system. A clef change
     * is drawn at the end of the measure before instead (see [clefChangeWidth]).
     */
    fun changesWidth(ctx: Context): Float {
        var w = 0f
        if (ctx.keyChanged && hasKey(ctx)) w += keyWidth(ctx) + Engraving.ATTRIBUTE_GAP
        if (ctx.timeChanged) w += timeWidth(ctx.time) + Engraving.ATTRIBUTE_GAP
        return w
    }
}
