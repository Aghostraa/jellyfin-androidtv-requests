package org.jellyfin.androidtv.ui.requests

import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.PersonKind
import java.time.LocalDateTime

internal data class DirectorLibraryStats(
	val person: BaseItemDto,
	val libraryCount: Int,
	val watchedCount: Int,
	val lastWatched: LocalDateTime?,
)

internal enum class DirectorSort(val label: String) {
	LAST_WATCHED("Last watched"), MOST_WATCHED("Most watched"), IN_LIBRARY("Most in library"), NAME("Name");

	fun apply(people: List<DirectorLibraryStats>): List<DirectorLibraryStats> {
		val comparator = when (this) {
			LAST_WATCHED -> compareByDescending<DirectorLibraryStats> { it.lastWatched }.thenByDescending { it.watchedCount }.thenByDescending { it.libraryCount }
			MOST_WATCHED -> compareByDescending<DirectorLibraryStats> { it.watchedCount }.thenByDescending { it.lastWatched }.thenByDescending { it.libraryCount }
			IN_LIBRARY -> compareByDescending<DirectorLibraryStats> { it.libraryCount }.thenByDescending { it.watchedCount }.thenByDescending { it.lastWatched }
			NAME -> compareBy<DirectorLibraryStats> { it.person.name.orEmpty().lowercase() }
		}
		return people.sortedWith(comparator.thenBy { it.person.name.orEmpty().lowercase() }.thenBy { it.person.id })
	}
}

/** Count distinct library movies for each actual director, excluding cast and series credits. */
internal fun List<BaseItemDto>.directorStats(): List<DirectorLibraryStats> =
	filter { it.type == BaseItemKind.MOVIE }.distinctBy { it.id }
		.flatMap { movie -> movie.people.orEmpty().filter { it.type == PersonKind.DIRECTOR }.distinctBy { it.id }.map { it to movie } }
		.groupBy { it.first.id }
		.map { (_, credits) ->
			val director = credits.map { it.first }.firstOrNull { it.primaryImageTag != null } ?: credits.first().first
			val movies = credits.map { it.second }
			val watched = movies.filter { it.userData?.played == true }
			DirectorLibraryStats(
				person = BaseItemDto(id = director.id, name = director.name, type = BaseItemKind.PERSON,
					imageTags = director.primaryImageTag?.let { mapOf(ImageType.PRIMARY to it) }),
				libraryCount = movies.size,
				watchedCount = watched.size,
				lastWatched = watched.mapNotNull { it.userData?.lastPlayedDate }.maxOrNull(),
			)
		}
