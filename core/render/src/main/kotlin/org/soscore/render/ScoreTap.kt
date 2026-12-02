package org.soscore.render

import org.soscore.layout.HitTarget

/** Result of a tap on the score: which page, where on it (in staff spaces), and what was hit. */
data class ScoreTap(val pageIndex: Int, val x: Float, val y: Float, val hit: HitTarget?)

/**
 * Something that can be done to a symbol, offered to assistive technology as a custom action on it, named by
 * [label] ("Move up a step"). TalkBack lists these in its actions menu, and Switch Access offers them too.
 */
class ScoreAction(val label: String, val perform: () -> Unit)
