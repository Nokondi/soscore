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

    fun keyWidth(key: KeySignature): Float = if (key.fifths == 0) {
        0f
    } else {
        abs(key.fifths) * (Bravura.metrics(keyAccidental(key)).advance + Engraving.KEY_ACCIDENTAL_GAP)
    }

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
        if (ctx.key.fifths != 0) w += Engraving.ATTRIBUTE_GAP + keyWidth(ctx.key)
        if (ctx.timeChanged) w += Engraving.ATTRIBUTE_GAP + timeWidth(ctx.time)
        return w
    }

    /** Width of attribute changes drawn at the start of a measure that doesn't start a system. */
    fun changesWidth(ctx: Context): Float {
        var w = 0f
        if (ctx.clefChanged) w += clefWidth(ctx) + Engraving.ATTRIBUTE_GAP
        if (ctx.keyChanged && ctx.key.fifths != 0) w += keyWidth(ctx.key) + Engraving.ATTRIBUTE_GAP
        if (ctx.timeChanged) w += timeWidth(ctx.time) + Engraving.ATTRIBUTE_GAP
        return w
    }
}
