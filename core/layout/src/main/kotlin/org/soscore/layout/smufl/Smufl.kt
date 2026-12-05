package org.soscore.layout.smufl

/** A point in SMuFL glyph space: staff spaces, y pointing up. */
data class Point(val x: Float, val y: Float)

/** Engraving defaults from the font's metadata, in staff spaces. */
data class EngravingDefaults(
    val staffLineThickness: Float,
    val stemThickness: Float,
    val legerLineThickness: Float,
    val legerLineExtension: Float,
    val thinBarlineThickness: Float,
    val thickBarlineThickness: Float,
    val thinThickBarlineSeparation: Float,
    val beamThickness: Float,
    val beamSpacing: Float,
    val repeatBarlineDotSeparation: Float,
    val barlineSeparation: Float,
    val tupletBracketThickness: Float,
)

/** Bounding box, advance width and anchors of one glyph, from the font's metadata. */
data class GlyphMetrics(val advance: Float, val bBoxSW: Point, val bBoxNE: Point, val anchors: Map<String, Point>) {
    val width: Float get() = bBoxNE.x - bBoxSW.x
    val height: Float get() = bBoxNE.y - bBoxSW.y

    fun anchor(name: String): Point = anchors[name] ?: error("glyph has no anchor '$name'")
}

/** Access to the metrics of the Bravura font. */
object Bravura {
    val engravingDefaults: EngravingDefaults get() = BravuraData.engravingDefaults

    fun metrics(glyph: Glyph): GlyphMetrics = BravuraData.glyphs[glyph] ?: error("no metrics for $glyph")
}
