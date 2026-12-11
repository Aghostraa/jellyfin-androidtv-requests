package org.jellyfin.androidtv.ui.requests

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.UserItemDataDto
import java.util.UUID

class LibraryContinuationTest : FunSpec({
	val series = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.SERIES)
	fun episode(season: Int, number: Int, played: Boolean) = BaseItemDto(
		id = UUID.randomUUID(), type = BaseItemKind.EPISODE, parentIndexNumber = season, indexNumber = number,
		userData = UserItemDataDto(played = played, playbackPositionTicks = 0, playCount = 0, isFavorite = false, key = "test", itemId = UUID.randomUUID()),
	)
	test("continue after watched episodes even when server results arrive out of order") {
		val episodes = listOf(episode(2, 4, true), episode(1, 10, true), episode(2, 5, false), episode(0, 99, true))
		continuationTarget(series, episodes, false) shouldBe (2 to 5)
		continuationTarget(series, episodes, true) shouldBe (3 to 1)
	}
	test("episode detail continues from that episode instead of another watched season") {
		continuationTarget(episode(1, 3, false), listOf(episode(2, 7, true)), false) shouldBe (1 to 4)
	}
	test("an unwatched series starts at its first regular season and excludes specials") {
		continuationTarget(series, listOf(episode(0, 1, false), episode(2, 1, false)), false) shouldBe (2 to 1)
		continuationTarget(series, emptyList(), false) shouldBe (1 to 1)
	}
})
