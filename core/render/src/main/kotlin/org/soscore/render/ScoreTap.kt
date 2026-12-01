package org.soscore.render

import org.soscore.layout.HitTarget

/** Result of a tap on the score: which page, where on it (in staff spaces), and what was hit. */
data class ScoreTap(val pageIndex: Int, val x: Float, val y: Float, val hit: HitTarget?)
