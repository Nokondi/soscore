package org.soscore.app.editor

import androidx.compose.runtime.Composable
import org.soscore.editing.HairpinEdits
import org.soscore.layout.HairpinNames
import org.soscore.model.DirectionContent

/** A hairpin's kind, crescendo or diminuendo; it's lengthened and shortened from the keys and its actions. */
@Composable
internal fun HairpinProperties(content: DirectionContent.Hairpin, actions: InspectorActions) {
    val kinds = listOf(true, false)
    ChoiceField(
        "Hairpin",
        HairpinNames.of(content.crescendo).replaceFirstChar { it.uppercase() },
        kinds.map { Option(HairpinNames.of(it).replaceFirstChar { c -> c.uppercase() }) },
        { i -> actions.edit(HairpinEdits.kind(kinds[i])) },
    )
}
