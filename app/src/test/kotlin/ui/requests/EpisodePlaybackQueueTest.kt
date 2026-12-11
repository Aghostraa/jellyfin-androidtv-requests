package org.jellyfin.androidtv.ui.requests

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.LocationType
import org.jellyfin.sdk.model.api.MediaSourceInfo
import java.util.UUID

class EpisodePlaybackQueueTest : FunSpec({
	fun episode(number: Int, sources: Boolean = true, tags: List<String>? = null, locationType: LocationType? = null) = BaseItemDto(
		id = UUID.randomUUID(), type = BaseItemKind.EPISODE, parentIndexNumber = 1, indexNumber = number,
		mediaSources = if (sources) listOf(mockk<MediaSourceInfo>(relaxed = true)) else null,
		tags = tags, locationType = locationType,
	)

	test("playing an episode queues it and the following episodes for autoplay") {
		val season = (8..12).map { episode(it) }
		episodeQueue(season[1].id, season, queueNext = true).map { it.indexNumber } shouldBe listOf(9, 10, 11, 12)
		episodeQueue(season[1].id, season, queueNext = false).map { it.indexNumber } shouldBe listOf(9)
	}

	test("an episode without media sources, as the episode page's library list holds it, is never queued") {
		val thin = episode(10, sources = false)
		episodeQueue(thin.id, listOf(thin), queueNext = true).shouldBeEmpty()
		val full = episode(10)
		episodeQueue(full.id, listOf(full, episode(11, sources = false)), queueNext = true) shouldBe listOf(full)
	}

	test("autoplay stops before an archived or missing episode") {
		val start = episode(10)
		val archived = episode(11, tags = listOf(ARCHIVED_MOVIE_TAG))
		episodeQueue(start.id, listOf(start, archived, episode(12)), queueNext = true) shouldBe listOf(start)
		val virtual = episode(11, locationType = LocationType.VIRTUAL)
		episodeQueue(start.id, listOf(start, virtual), queueNext = true) shouldBe listOf(start)
	}

	test("an episode the server did not return starts nothing") {
		episodeQueue(UUID.randomUUID(), listOf(episode(1)), queueNext = true).shouldBeEmpty()
	}
})
