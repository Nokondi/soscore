// GENERATED from Bravura.json (Bravura 1.482) by tools/gen_bravura_metrics.py. Do not edit by hand.
// Units are staff spaces; y is up (SMuFL convention).
package org.soscore.layout.smufl

internal object BravuraData {
    val engravingDefaults = EngravingDefaults(
        staffLineThickness = 0.13f,
        stemThickness = 0.12f,
        legerLineThickness = 0.16f,
        legerLineExtension = 0.4f,
        thinBarlineThickness = 0.16f,
        thickBarlineThickness = 0.5f,
        thinThickBarlineSeparation = 0.4f,
        beamThickness = 0.5f,
        beamSpacing = 0.25f,
        repeatBarlineDotSeparation = 0.16f,
        barlineSeparation = 0.4f
    )

    val glyphs: Map<Glyph, GlyphMetrics> = mapOf(
        Glyph.Brace to GlyphMetrics(
            advance = 0.28f,
            bBoxSW = Point(0.0f, -0.002531f),
            bBoxNE = Point(0.277415f, 4.00244f),
            anchors = mapOf(),
        ),
        Glyph.GClef to GlyphMetrics(
            advance = 2.684f,
            bBoxSW = Point(0.0f, -2.632f),
            bBoxNE = Point(2.684f, 4.392f),
            anchors = mapOf(),
        ),
        Glyph.CClef to GlyphMetrics(
            advance = 2.796f,
            bBoxSW = Point(0.0f, -2.024f),
            bBoxNE = Point(2.796f, 2.024f),
            anchors = mapOf(),
        ),
        Glyph.FClef to GlyphMetrics(
            advance = 2.736f,
            bBoxSW = Point(-0.02f, -2.54f),
            bBoxNE = Point(2.736f, 1.048f),
            anchors = mapOf(),
        ),
        Glyph.GClefChange to GlyphMetrics(
            advance = 1.76f,
            bBoxSW = Point(0.0f, -1.82f),
            bBoxNE = Point(1.76f, 2.828f),
            anchors = mapOf(),
        ),
        Glyph.CClefChange to GlyphMetrics(
            advance = 2.024f,
            bBoxSW = Point(0.0f, -1.328f),
            bBoxNE = Point(2.024f, 1.328f),
            anchors = mapOf(),
        ),
        Glyph.FClefChange to GlyphMetrics(
            advance = 1.848f,
            bBoxSW = Point(-0.06f, -1.656f),
            bBoxNE = Point(1.852f, 0.68f),
            anchors = mapOf(),
        ),
        Glyph.TimeSig0 to GlyphMetrics(
            advance = 1.88f,
            bBoxSW = Point(0.08f, -1.0f),
            bBoxNE = Point(1.8f, 1.004f),
            anchors = mapOf(),
        ),
        Glyph.TimeSig1 to GlyphMetrics(
            advance = 1.336f,
            bBoxSW = Point(0.08f, -1.0f),
            bBoxNE = Point(1.256f, 1.004f),
            anchors = mapOf(),
        ),
        Glyph.TimeSig2 to GlyphMetrics(
            advance = 1.784f,
            bBoxSW = Point(0.08f, -1.028f),
            bBoxNE = Point(1.704f, 1.016f),
            anchors = mapOf(),
        ),
        Glyph.TimeSig3 to GlyphMetrics(
            advance = 1.684f,
            bBoxSW = Point(0.08f, -1.004f),
            bBoxNE = Point(1.604f, 0.996f),
            anchors = mapOf(),
        ),
        Glyph.TimeSig4 to GlyphMetrics(
            advance = 1.88f,
            bBoxSW = Point(0.08f, -1.0f),
            bBoxNE = Point(1.8f, 1.004f),
            anchors = mapOf(),
        ),
        Glyph.TimeSig5 to GlyphMetrics(
            advance = 1.612f,
            bBoxSW = Point(0.08f, -1.004f),
            bBoxNE = Point(1.532f, 0.984f),
            anchors = mapOf(),
        ),
        Glyph.TimeSig6 to GlyphMetrics(
            advance = 1.736f,
            bBoxSW = Point(0.08f, -0.996f),
            bBoxNE = Point(1.656f, 1.004f),
            anchors = mapOf(),
        ),
        Glyph.TimeSig7 to GlyphMetrics(
            advance = 1.764f,
            bBoxSW = Point(0.08f, -1.0f),
            bBoxNE = Point(1.684f, 0.996f),
            anchors = mapOf(),
        ),
        Glyph.TimeSig8 to GlyphMetrics(
            advance = 1.744f,
            bBoxSW = Point(0.08f, -1.036f),
            bBoxNE = Point(1.664f, 1.036f),
            anchors = mapOf(),
        ),
        Glyph.TimeSig9 to GlyphMetrics(
            advance = 1.736f,
            bBoxSW = Point(0.08f, -0.996f),
            bBoxNE = Point(1.656f, 1.004f),
            anchors = mapOf(),
        ),
        Glyph.TimeSigCommon to GlyphMetrics(
            advance = 1.696f,
            bBoxSW = Point(0.02f, -0.996f),
            bBoxNE = Point(1.696f, 1.004f),
            anchors = mapOf(),
        ),
        Glyph.TimeSigCutCommon to GlyphMetrics(
            advance = 1.668f,
            bBoxSW = Point(0.0f, -1.436f),
            bBoxNE = Point(1.672f, 1.444f),
            anchors = mapOf(),
        ),
        Glyph.NoteheadWhole to GlyphMetrics(
            advance = 1.688f,
            bBoxSW = Point(0.0f, -0.5f),
            bBoxNE = Point(1.688f, 0.5f),
            anchors = mapOf("cutOutNW" to Point(0.172f, 0.332f), "cutOutSE" to Point(1.532f, -0.364f)),
        ),
        Glyph.NoteheadHalf to GlyphMetrics(
            advance = 1.18f,
            bBoxSW = Point(0.0f, -0.5f),
            bBoxNE = Point(1.18f, 0.5f),
            anchors = mapOf("cutOutNW" to Point(0.204f, 0.296f), "cutOutSE" to Point(0.98f, -0.3f), "splitStemDownNE" to Point(0.956f, -0.3f), "splitStemDownNW" to Point(0.128f, -0.428f), "splitStemUpSE" to Point(1.108f, 0.372f), "splitStemUpSW" to Point(0.328f, 0.38f), "stemDownNW" to Point(0.0f, -0.168f), "stemUpSE" to Point(1.18f, 0.168f)),
        ),
        Glyph.NoteheadBlack to GlyphMetrics(
            advance = 1.18f,
            bBoxSW = Point(0.0f, -0.5f),
            bBoxNE = Point(1.18f, 0.5f),
            anchors = mapOf("cutOutNW" to Point(0.208f, 0.3f), "cutOutSE" to Point(0.94f, -0.296f), "splitStemDownNE" to Point(0.968f, -0.248f), "splitStemDownNW" to Point(0.12f, -0.416f), "splitStemUpSE" to Point(1.092f, 0.392f), "splitStemUpSW" to Point(0.312f, 0.356f), "stemDownNW" to Point(0.0f, -0.168f), "stemUpSE" to Point(1.18f, 0.168f)),
        ),
        Glyph.AugmentationDot to GlyphMetrics(
            advance = 0.4f,
            bBoxSW = Point(0.0f, -0.2f),
            bBoxNE = Point(0.4f, 0.2f),
            anchors = mapOf(),
        ),
        Glyph.Flag8thUp to GlyphMetrics(
            advance = 1.056f,
            bBoxSW = Point(0.0f, -3.24f),
            bBoxNE = Point(1.056f, 0.036f),
            anchors = mapOf("graceNoteSlashNE" to Point(1.284f, -0.796f), "graceNoteSlashSW" to Point(-0.644f, -2.456f), "stemUpNW" to Point(0.0f, -0.04f)),
        ),
        Glyph.Flag8thDown to GlyphMetrics(
            advance = 1.224f,
            bBoxSW = Point(0.0f, -0.056f),
            bBoxNE = Point(1.224f, 3.232f),
            anchors = mapOf("graceNoteSlashNW" to Point(-0.596f, 2.168f), "graceNoteSlashSE" to Point(1.328f, 0.628f), "stemDownSW" to Point(0.0f, 0.132f)),
        ),
        Glyph.Flag16thUp to GlyphMetrics(
            advance = 1.116f,
            bBoxSW = Point(0.0f, -3.252f),
            bBoxNE = Point(1.116f, 0.008f),
            anchors = mapOf("stemUpNW" to Point(0.0f, -0.088f)),
        ),
        Glyph.Flag16thDown to GlyphMetrics(
            advance = 1.168f,
            bBoxSW = Point(0.0f, -0.036f),
            bBoxNE = Point(1.164f, 3.248026f),
            anchors = mapOf("stemDownSW" to Point(0.0f, 0.128f)),
        ),
        Glyph.Flag32ndUp to GlyphMetrics(
            advance = 1.048f,
            bBoxSW = Point(0.0f, -3.248f),
            bBoxNE = Point(1.044f, 0.596f),
            anchors = mapOf("stemUpNW" to Point(0.0f, 0.376f)),
        ),
        Glyph.Flag32ndDown to GlyphMetrics(
            advance = 1.096f,
            bBoxSW = Point(0.0f, -0.688f),
            bBoxNE = Point(1.092f, 3.248f),
            anchors = mapOf("stemDownSW" to Point(0.0f, -0.448f)),
        ),
        Glyph.AccidentalFlat to GlyphMetrics(
            advance = 0.904f,
            bBoxSW = Point(0.0f, -0.7f),
            bBoxNE = Point(0.904f, 1.756f),
            anchors = mapOf("cutOutNE" to Point(0.252f, 0.656f), "cutOutSE" to Point(0.504f, -0.476f)),
        ),
        Glyph.AccidentalNatural to GlyphMetrics(
            advance = 0.672f,
            bBoxSW = Point(0.0f, -1.34f),
            bBoxNE = Point(0.672f, 1.364f),
            anchors = mapOf("cutOutNE" to Point(0.192f, 0.776f), "cutOutSW" to Point(0.476f, -0.828f)),
        ),
        Glyph.AccidentalSharp to GlyphMetrics(
            advance = 0.996f,
            bBoxSW = Point(0.0f, -1.392f),
            bBoxNE = Point(0.996f, 1.4f),
            anchors = mapOf("cutOutNE" to Point(0.84f, 0.896f), "cutOutNW" to Point(0.144f, 0.568f), "cutOutSE" to Point(0.84f, -0.596f), "cutOutSW" to Point(0.144f, -0.896f)),
        ),
        Glyph.AccidentalDoubleSharp to GlyphMetrics(
            advance = 1.0f,
            bBoxSW = Point(0.0f, -0.5f),
            bBoxNE = Point(0.988f, 0.508f),
            anchors = mapOf(),
        ),
        Glyph.AccidentalDoubleFlat to GlyphMetrics(
            advance = 1.652f,
            bBoxSW = Point(0.0f, -0.7f),
            bBoxNE = Point(1.644f, 1.748f),
            anchors = mapOf("cutOutNE" to Point(0.988f, 0.644f), "cutOutSE" to Point(1.336f, -0.396f)),
        ),
        Glyph.RestWhole to GlyphMetrics(
            advance = 1.132f,
            bBoxSW = Point(0.0f, -0.54f),
            bBoxNE = Point(1.128f, 0.036f),
            anchors = mapOf(),
        ),
        Glyph.RestHalf to GlyphMetrics(
            advance = 1.132f,
            bBoxSW = Point(0.0f, -0.008f),
            bBoxNE = Point(1.128f, 0.568f),
            anchors = mapOf(),
        ),
        Glyph.RestQuarter to GlyphMetrics(
            advance = 1.08f,
            bBoxSW = Point(0.004f, -1.5f),
            bBoxNE = Point(1.08f, 1.492f),
            anchors = mapOf(),
        ),
        Glyph.Rest8th to GlyphMetrics(
            advance = 1.0f,
            bBoxSW = Point(0.0f, -1.004f),
            bBoxNE = Point(0.988f, 0.696f),
            anchors = mapOf(),
        ),
        Glyph.Rest16th to GlyphMetrics(
            advance = 1.28f,
            bBoxSW = Point(0.0f, -2.0f),
            bBoxNE = Point(1.28f, 0.716f),
            anchors = mapOf(),
        ),
        Glyph.Rest32nd to GlyphMetrics(
            advance = 1.452f,
            bBoxSW = Point(0.0f, -2.0f),
            bBoxNE = Point(1.452f, 1.704f),
            anchors = mapOf(),
        )
    )
}
