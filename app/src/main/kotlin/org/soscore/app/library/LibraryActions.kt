package org.soscore.app.library

/** What the Library's buttons do. */
class LibraryActions(
    val newScore: () -> Unit,
    val openFile: () -> Unit,
    val open: (RecentFile) -> Unit,
    val remove: (RecentFile) -> Unit,
)
