package org.jellyfin.androidtv.ui.requests

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import java.util.UUID

class SeriesPageModelTest : FunSpec({
	fun item(type: BaseItemKind, season: Int? = null, episode: Int? = null) = BaseItemDto(
		id = UUID.randomUUID(), type = type,
		parentIndexNumber = if (type == BaseItemKind.EPISODE) season else null,
		indexNumber = if (type == BaseItemKind.EPISODE) episode else season,
	)

	test("an episode route opens the series page on its season with the episode focused") {
		seriesFocus(-1, -1, item(BaseItemKind.EPISODE, 2, 5)) shouldBe SeriesFocus(2, 5)
	}

	test("a season route selects that season, no episode") {
		seriesFocus(-1, -1, item(BaseItemKind.SEASON, 3)) shouldBe SeriesFocus(3, -1)
	}

	test("a series route lands on the page's own target") {
		seriesFocus(-1, -1, item(BaseItemKind.SERIES)) shouldBe SeriesFocus()
		seriesFocus(-1, -1, null) shouldBe SeriesFocus()
	}

	test("catalog season and episode arguments become focus, not a page") {
		seriesFocus(1, 8, null) shouldBe SeriesFocus(1, 8)
		seriesFocus(2, -1, null) shouldBe SeriesFocus(2, -1)
	}

	test("each row state follows watched, progress, up next, library and release") {
		episodeState(watched = true, minutesLeft = null, upNext = false, playable = true, released = true) shouldBe EpisodeState.Watched
		episodeState(watched = false, minutesLeft = 3, upNext = true, playable = true, released = true) shouldBe EpisodeState.InProgress
		episodeState(watched = false, minutesLeft = null, upNext = true, playable = false, released = true) shouldBe EpisodeState.UpNext
		episodeState(watched = false, minutesLeft = null, upNext = false, playable = true, released = true) shouldBe EpisodeState.Ready
		episodeState(watched = false, minutesLeft = null, upNext = false, playable = false, released = true) shouldBe EpisodeState.NotDownloaded
		episodeState(watched = false, minutesLeft = null, upNext = false, playable = false, released = false) shouldBe EpisodeState.Upcoming
	}

	test("row state words") {
		episodeStateLabel(EpisodeState.Watched) shouldBe "Watched"
		episodeStateLabel(EpisodeState.InProgress, minutesLeft = 3) shouldBe "3 min left"
		episodeStateLabel(EpisodeState.UpNext) shouldBe "Up next"
		episodeStateLabel(EpisodeState.Ready) shouldBe "Ready to play"
		episodeStateLabel(EpisodeState.NotDownloaded) shouldBe "Not downloaded"
		episodeStateLabel(EpisodeState.Upcoming, airDate = "2027-01-09") shouldBe "Upcoming · 2027-01-09"
	}

	test("the primary target maps to what OK does") {
		primaryKind(resume = true, playable = true, watchNow = false, waiting = false, hasTarget = true) shouldBe PrimaryKind.Resume
		primaryKind(resume = false, playable = true, watchNow = false, waiting = false, hasTarget = true) shouldBe PrimaryKind.Play
		primaryKind(resume = false, playable = false, watchNow = true, waiting = false, hasTarget = true) shouldBe PrimaryKind.WatchNow
		primaryKind(resume = false, playable = false, watchNow = false, waiting = true, hasTarget = true) shouldBe PrimaryKind.WatchWhenReady
		primaryKind(resume = false, playable = false, watchNow = false, waiting = false, hasTarget = true) shouldBe PrimaryKind.Download
		primaryKind(resume = false, playable = false, watchNow = false, waiting = false, hasTarget = false) shouldBe PrimaryKind.CaughtUp
	}

	test("the primary label names the target episode") {
		primaryLabel(PrimaryKind.Resume, 1, 3, "Liriope", minutesLeft = 3) shouldBe PrimaryLabel("Resume S1 E3 · 3 min left", "Liriope")
		primaryLabel(PrimaryKind.Play, 2, 5, "Love and Be Loved") shouldBe PrimaryLabel("Play S2 E5", "Love and Be Loved")
		primaryLabel(PrimaryKind.WatchNow, 1, 9, "Ivy") shouldBe PrimaryLabel("Watch now S1 E9", "Ivy")
		primaryLabel(PrimaryKind.WatchWhenReady, 1, 9, "Ivy") shouldBe PrimaryLabel("Watch when ready S1 E9", "Ivy")
		primaryLabel(PrimaryKind.Download, 1, 9, null) shouldBe PrimaryLabel("Download & watch S1 E9", null)
		primaryLabel(PrimaryKind.CaughtUp, null, null, null) shouldBe PrimaryLabel("You're caught up", null)
	}

	test("season tab captions") {
		seasonTabCaption(12, 4, inLibrary = true) shouldBe "12 episodes · 4 watched"
		seasonTabCaption(9, 9, inLibrary = true) shouldBe "9 episodes · watched"
		seasonTabCaption(10, 0, inLibrary = true) shouldBe "10 episodes"
		seasonTabCaption(10, 0, inLibrary = false) shouldBe "10 episodes · not in library"
	}

	test("the list lands on the routed episode, else in progress, else up next, else the first") {
		val rows = listOf(1 to EpisodeState.Watched, 2 to EpisodeState.UpNext, 3 to EpisodeState.InProgress, 4 to EpisodeState.Ready)
		landingEpisode(rows, routed = 4) shouldBe 4
		landingEpisode(rows) shouldBe 3
		landingEpisode(rows.filter { it.second != EpisodeState.InProgress }) shouldBe 2
		landingEpisode(listOf(1 to EpisodeState.Watched, 2 to EpisodeState.Ready)) shouldBe 1
		landingEpisode(emptyList()) shouldBe -1
		landingEpisode(rows, routed = 99) shouldBe 3
	}
})
