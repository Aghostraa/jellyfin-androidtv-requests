package org.jellyfin.androidtv.ui.requests

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.time.LocalDate

class SeriesAvailabilityTest : FunSpec({
	test("future and unknown air dates remain visible but cannot start a download") {
		val today = LocalDate.of(2026, 11, 13)
		CatalogEpisode(1, "Released", airDate = "2026-11-12").isReleased(today) shouldBe true
		CatalogEpisode(2, "Today", airDate = "2026-11-13").isReleased(today) shouldBe true
		CatalogEpisode(3, "Upcoming", airDate = "2026-11-14").isReleased(today) shouldBe false
		CatalogEpisode(4, "Announced").isReleased(today) shouldBe false
	}
	test("catalog series preserves chronological seasons and missing episodes without library data") {
		val series = bridgeJson.decodeFromString<CatalogTitle>("""{"tmdb_id":1,"kind":"series","title":"Example","season_cards":[{"number":1,"name":"Season 1","air_date":"2020-01-01"},{"number":2,"name":"Season 2","air_date":"2099-01-01"}]}""")
		series.seasonCards.map { it.number } shouldBe listOf(1, 2)
		val season = bridgeJson.decodeFromString<CatalogSeasonDetails>("""{"season":{"number":2,"name":"Season 2"},"episodes":[{"number":1,"name":"Episode","air_date":"2099-01-01"}]}""")
		season.episodes.size shouldBe 1
	}
	test("playback stays on the requested episode while later season episodes download") {
		val requested = WatchSource("first", "Show", season = 2, episode = 5)
		val later = WatchSource("later", "Show", season = 2, episode = 6)
		episodePlayback(2 to 5, listOf(requested, later)) shouldBe requested
		episodePlayback(2 to 6, listOf(requested, later)) shouldBe later
		episodePlayback(2 to 7, listOf(requested, later)) shouldBe null
		episodePlayback(null, listOf(requested)) shouldBe null
	}
})
