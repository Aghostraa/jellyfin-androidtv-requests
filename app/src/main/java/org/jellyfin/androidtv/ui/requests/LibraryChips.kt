package org.jellyfin.androidtv.ui.requests

/** A My library filter chip: its label, the kind it shows, and whether it is the active one. */
internal data class LibraryChip(val label: String, val kind: String, val selected: Boolean)

/** The My library filter chips for the active [kind]: exactly the active one is selected. */
internal fun libraryChips(kind: String): List<LibraryChip> = listOf(
	LibraryChip("Movies", "movie", kind == "movie"),
	LibraryChip("Series", "series", kind == "series"),
)

/** The chip focus returns to, after Back from a title: the active one. */
internal fun libraryFocusChip(kind: String): String = libraryChips(kind).firstOrNull { it.selected }?.kind ?: "movie"
