package org.jellyfin.androidtv.ui.requests

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.UserItemDataDto
import java.util.UUID

class EpisodeProgressTest : FunSpec({
	val minute = 600_000_000L
	fun episode(positionMinutes: Long, played: Boolean = false, runtimeMinutes: Long? = 45) = BaseItemDto(
		id = UUID.randomUUID(), type = BaseItemKind.EPISODE, runTimeTicks = runtimeMinutes?.times(minute),
		userData = UserItemDataDto(playbackPositionTicks = positionMinutes * minute, playCount = 0, isFavorite = false, played = played, key = "", itemId = UUID.randomUUID()),
	)

	test("an episode watched part way says how many minutes are left") {
		episodeMinutesLeft(episode(12)) shouldBe 33
	}

	test("an episode not started, finished, or without a runtime is not in progress") {
		episodeMinutesLeft(episode(0)) shouldBe null
		episodeMinutesLeft(episode(12, played = true)) shouldBe null
		episodeMinutesLeft(episode(12, runtimeMinutes = null)) shouldBe null
	}
})
