package org.soscore.musicxml

import org.soscore.model.DirectionContent
import org.soscore.model.Placement

/*
 * Writing pedal marks and directions' placement, for StaffWriting.
 */

/** A direction's `placement` attribute: above or below, or none to leave it to the reader. */
internal fun placementOf(placement: Placement?): String? = when (placement) {
    Placement.ABOVE -> "above"
    Placement.BELOW -> "below"
    null -> null
}

/** Where [pedal] on staff [s] comes up (or goes down, by [type]), [offset] past where it's written. */
internal fun Xml.pedal(p: PartWriter, s: Int, pedal: DirectionContent.Pedal, type: String, offset: Int) =
    tag("direction") {
        pedalType(pedal, type)
        if (offset != 0) text("offset", p.units(offset))
        if (p.part.staves > 1) text("staff", s + 1)
    }

/** [pedal]'s `<pedal>` of [type], with how it's drawn. */
internal fun Xml.pedalType(pedal: DirectionContent.Pedal, type: String) = tag("direction-type") {
    tag(
        "pedal",
        "type" to type,
        "line" to if (pedal.line) "yes" else "no",
        "sign" to if (pedal.sign) "yes" else "no",
    )
}
