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

    /** Whether a key signature is drawn: at the start of a line ([atStart]) whenever there is one, else on a change. */
    fun drawsKey(ctx: Context, atStart: Boolean): Boolean = (atStart || ctx.keyChanged) && hasKey(ctx)
}

/**
 * Where the clefs, key signatures and time signatures of one moment in a line start, shared by every staff so
 * that they line up. Each kind gets a column as wide as the widest staff needs, and is null where no staff draws
 * one. [end] is the x after them all.
 */
internal class AttributeColumns(val clefX: Float?, val keyX: Float?, val timeX: Float?, val end: Float) {
    companion object {
        /**
         * The clef, key and time at the start of a line, starting at [x0], for staves in [contexts]. Every staff
         * has a clef; keys and times only where there are any. Each column is preceded by a gap.
         */
        fun atStart(x0: Float, contexts: List<Context>): AttributeColumns {
            var x = x0
            fun column(widths: List<Float>): Float? {
                if (widths.isEmpty()) return null
                val start = x + Engraving.ATTRIBUTE_GAP
                x = start + widths.max()
                return start
            }
            val clef = column(contexts.map(AttributeMetrics::clefWidth))
            val key =
                column(
                    contexts.filter {
                        AttributeMetrics.drawsKey(it, atStart = true)
                    }.map(AttributeMetrics::keyWidth),
                )
            val time = column(contexts.filter { it.timeChanged }.map { AttributeMetrics.timeWidth(it.time) })
            return AttributeColumns(clef, key, time, x)
        }

        /**
         * Key and time changes at the start of a measure partway through a line, starting at [x0]. Each column is
         * followed by a gap. Clef changes are drawn at the end of the measure before instead (see
         * [clefChangeWidth]).
         */
        fun changes(x0: Float, contexts: List<Context>): AttributeColumns {
            var x = x0
            fun column(widths: List<Float>): Float? {
                if (widths.isEmpty()) return null
                val start = x
                x = start + widths.max() + Engraving.ATTRIBUTE_GAP
                return start
            }
            val key =
                column(
                    contexts.filter {
                        AttributeMetrics.drawsKey(it, atStart = false)
                    }.map(AttributeMetrics::keyWidth),
                )
            val time = column(contexts.filter { it.timeChanged }.map { AttributeMetrics.timeWidth(it.time) })
            return AttributeColumns(null, key, time, x)
        }
    }
}

/**
 * Room at the end of a line ending with measure [i] to warn of the key and time changes the next measure starts
 * with, after the line's last barline, as engravers do; 0 if it changes neither, or if [i] is the last measure.
 */
internal fun LayoutPlan.warningWidth(i: Int): Float {
    if (i + 1 >= measureCount) return 0f
    val ahead = AttributeColumns.changes(0f, contexts(i + 1))
    return if (ahead.keyX == null && ahead.timeX == null) 0f else Engraving.ATTRIBUTE_GAP + ahead.end
}
