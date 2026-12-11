package org.jellyfin.androidtv.ui.requests

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.UserItemDataDto
import java.time.LocalDateTime
import java.util.UUID

class ContinueEpisodeTest : FunSpec({
	val minute = 600_000_000L
	fun episode(number: Int, positionMinutes: Long, played: Boolean = false, lastPlayed: LocalDateTime? = null) = BaseItemDto(
		id = UUID.randomUUID(), type = BaseItemKind.EPISODE, parentIndexNumber = 1, indexNumber = number, runTimeTicks = 25 * minute,
		userData = UserItemDataDto(playbackPositionTicks = positionMinutes * minute, playCount = 0, isFavorite = false, played = played,
			lastPlayedDate = lastPlayed, key = "", itemId = UUID.randomUUID()),
	)
	val day = LocalDateTime.of(2026, 12, 1, 20, 0)

	test("the most recently played episode in progress is the one to continue, even after a later watched episode") {
		val e3 = episode(3, 22, lastPlayed = day)
		val e8 = episode(8, 20, lastPlayed = day.plusDays(1))
		val e12 = episode(12, 0, played = true, lastPlayed = day.plusDays(2))
		continueEpisode(listOf(e3, e8, e12)) shouldBe e8
	}

	test("no episode in progress means nothing to continue") {
		continueEpisode(listOf(episode(1, 0, played = true, lastPlayed = day), episode(2, 0))) shouldBe null
	}

	test("the label names the episode and the minutes left") {
		resumeLabel(episode(3, 22)) shouldBe "Resume S1E3 · 3 min left"
	}
})
