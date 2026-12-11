package org.jellyfin.androidtv.ui.playback.overlay

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.sdk.model.api.MediaSegmentDto
import org.jellyfin.sdk.model.api.MediaSegmentType
import java.util.UUID
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

class NextEpisodeTriggerTests : FunSpec({
	fun segment(type: MediaSegmentType, start: Long, end: Long) = MediaSegmentDto(
		id = UUID.randomUUID(), itemId = UUID.randomUUID(), type = type,
		startTicks = start.seconds.inWholeMicroseconds * 10, endTicks = end.seconds.inWholeMicroseconds * 10,
	)

	test("the popup opens when the credits (Outro segment) start") {
		val segments = listOf(segment(MediaSegmentType.INTRO, 60, 150), segment(MediaSegmentType.OUTRO, 2_520, 2_640))
		nextEpisodeTrigger(segments, runtime = 44.minutes) shouldBe 2_520.seconds
	}

	test("without credits it opens 30 seconds before the end") {
		nextEpisodeTrigger(emptyList(), runtime = 44.minutes) shouldBe 44.minutes - 30.seconds
	}

	test("without a known runtime or credits it does not open") {
		nextEpisodeTrigger(emptyList(), runtime = null) shouldBe null
		nextEpisodeTrigger(emptyList(), runtime = 20.seconds) shouldBe null
	}
})
