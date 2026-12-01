package org.soscore.model

import java.util.UUID

/**
 * Stable identity for an element in the score. Survives edits, so the UI can keep
 * a selection on the same element after the score changes.
 */
@JvmInline
value class ElementId(val value: String) {
    companion object {
        fun random(): ElementId = ElementId(UUID.randomUUID().toString())
    }
}

/** One written note inside an [Event]. A chord has several. */
data class Note(
    val pitch: Pitch,
    /** True when this note is tied to the same pitch in the next event. */
    val tiedToNext: Boolean = false,
)

/** Something that takes up time in a measure: a note, a chord, or a rest. */
sealed interface Event {
    val id: ElementId
    val duration: Duration
}

/** A single note or a chord. All notes share one duration and stem. */
data class NoteEvent(override val id: ElementId, val notes: List<Note>, override val duration: Duration) : Event {
    init {
        require(notes.isNotEmpty()) { "a NoteEvent needs at least one note" }
    }
}

data class RestEvent(override val id: ElementId, override val duration: Duration) : Event

/**
 * One measure of one part. [clef], [key] and [time] are set only where they change
 * (always on the first measure).
 */
data class Measure(
    val id: ElementId,
    val events: List<Event>,
    val clef: Clef? = null,
    val key: KeySignature? = null,
    val time: TimeSignature? = null,
) {
    val ticks: Int get() = events.sumOf { it.duration.ticks }
}

data class Part(val id: ElementId, val name: String, val measures: List<Measure>)

data class ScoreMetadata(
    val title: String = "",
    val subtitle: String = "",
    val composer: String = "",
    val lyricist: String = "",
)

data class Score(val metadata: ScoreMetadata, val parts: List<Part>)
