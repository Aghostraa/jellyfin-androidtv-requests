package org.jellyfin.androidtv.ui.requests

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.UserItemDataDto
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

class ResumeStartTest : FunSpec({
	fun episode(positionTicks: Long?, played: Boolean = false) = BaseItemDto(
		id = UUID.randomUUID(), type = BaseItemKind.EPISODE,
		userData = positionTicks?.let {
			UserItemDataDto(
				playbackPositionTicks = it, playCount = 0, isFavorite = false, played = played,
				key = "", itemId = UUID.randomUUID(),
			)
		},
	)

	// 1 minute 12 seconds in ticks (100 ns)
	val oneTwelve = 720_000_000L

	test("an episode watched part way starts where it was left") {
		resumeStartMs(episode(oneTwelve), preroll = 0.seconds) shouldBe 72_000
	}

	test("the resume preroll steps back, never before the start") {
		resumeStartMs(episode(oneTwelve), preroll = 10.seconds) shouldBe 62_000
		resumeStartMs(episode(30_000_000L), preroll = 10.seconds) shouldBe 0
	}

	test("an episode never started, or without user data, starts at the beginning") {
		resumeStartMs(episode(0L), preroll = 0.seconds) shouldBe null
		resumeStartMs(episode(null), preroll = 0.seconds) shouldBe null
	}
})
