package org.jellyfin.androidtv.ui.requests

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.BaseItemPerson
import org.jellyfin.sdk.model.api.PersonKind
import org.jellyfin.sdk.model.api.UserItemDataDto
import java.time.LocalDateTime
import java.util.UUID

class DirectorLibraryStatsTest : FunSpec({
	val lynch = BaseItemPerson(id = UUID.randomUUID(), name = "David Lynch", type = PersonKind.DIRECTOR)
	val other = BaseItemPerson(id = UUID.randomUUID(), name = "Other director", type = PersonKind.DIRECTOR)
	fun movie(people: List<BaseItemPerson>, played: Boolean, date: String? = null, type: BaseItemKind = BaseItemKind.MOVIE) = BaseItemDto(
		id = UUID.randomUUID(), type = type, people = people,
		userData = UserItemDataDto(played = played, playbackPositionTicks = 0, playCount = if (played) 3 else 0,
			isFavorite = false, key = "movie", itemId = UUID.randomUUID(), lastPlayedDate = date?.let(LocalDateTime::parse)),
	)
	test("director totals count distinct movies, include co-directors, and exclude acting and series") {
		val shared = movie(listOf(lynch, lynch, other), true, "2026-11-01T20:00:00")
		val recent = movie(listOf(lynch), true, "2026-11-12T20:00:00")
		val unwatched = movie(listOf(other), false)
		val actorOnly = movie(listOf(lynch.copy(type = PersonKind.ACTOR)), true)
		val series = movie(listOf(lynch), true, type = BaseItemKind.SERIES)
		val stats = listOf(shared, shared, recent, unwatched, actorOnly, series).directorStats().associateBy { it.person.id }
		stats.getValue(lynch.id).libraryCount shouldBe 2
		stats.getValue(lynch.id).watchedCount shouldBe 2
		stats.getValue(lynch.id).lastWatched shouldBe LocalDateTime.parse("2026-11-12T20:00:00")
		stats.getValue(other.id).libraryCount shouldBe 2
		stats.getValue(other.id).watchedCount shouldBe 1
	}

	fun stats(name: String, library: Int, watched: Int, date: String?) = DirectorLibraryStats(
		BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.PERSON, name = name), library, watched, date?.let(LocalDateTime::parse),
	)
	val recent = stats("Recent", 1, 1, "2026-11-12T20:00:00")
	val watched = stats("Most watched", 5, 4, "2026-10-01T20:00:00")
	val library = stats("Largest library", 8, 2, "2026-09-01T20:00:00")
	val unseen = stats("Unseen", 3, 0, null)
	val people = listOf(unseen, library, watched, recent)
	test("last watched puts the latest completed viewing first and unseen directors last") {
		DirectorSort.LAST_WATCHED.apply(people).map { it.person.name } shouldBe listOf("Recent", "Most watched", "Largest library", "Unseen")
	}
	test("most watched uses distinct watched movies rather than total library size") {
		DirectorSort.MOST_WATCHED.apply(people).first().person.name shouldBe "Most watched"
	}
	test("most in library includes unwatched movies") {
		DirectorSort.IN_LIBRARY.apply(people).first().person.name shouldBe "Largest library"
	}
	test("an unwatched director retains their library count and has no watched date") {
		val result = listOf(movie(listOf(other), false)).directorStats().single()
		result.libraryCount shouldBe 1
		result.watchedCount shouldBe 0
		result.lastWatched shouldBe null
	}
})
