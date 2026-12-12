package org.jellyfin.androidtv.ui.requests

import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind

/** Where the series page lands: the selected season tab and the focused episode row (-1 when the route names none). */
internal data class SeriesFocus(val season: Int = -1, val episode: Int = -1)

/**
 * Every route into an episode or a season opens the series page, never a season or episode page:
 * the route's season becomes the selected tab and its episode the focused row.
 * [season] and [episode] are the destination's arguments; [item] is the library item the route opened, if any.
 */
internal fun seriesFocus(season: Int, episode: Int, item: BaseItemDto?): SeriesFocus = when (item?.type) {
	BaseItemKind.EPISODE -> SeriesFocus(item.parentIndexNumber ?: -1, item.indexNumber ?: -1)
	BaseItemKind.SEASON -> SeriesFocus(item.indexNumber ?: season, -1)
	else -> SeriesFocus(season, if (season >= 0) episode else -1)
}

/** An episode row's state, as mockup A draws it. */
internal enum class EpisodeState { Watched, InProgress, UpNext, Ready, NotDownloaded, Upcoming }

internal fun episodeState(watched: Boolean, minutesLeft: Long?, upNext: Boolean, playable: Boolean, released: Boolean): EpisodeState = when {
	watched -> EpisodeState.Watched
	minutesLeft != null -> EpisodeState.InProgress
	upNext -> EpisodeState.UpNext
	playable -> EpisodeState.Ready
	!released -> EpisodeState.Upcoming
	else -> EpisodeState.NotDownloaded
}

/** The words a row shows for its state. */
internal fun episodeStateLabel(state: EpisodeState, minutesLeft: Long? = null, airDate: String? = null): String = when (state) {
	EpisodeState.Watched -> "Watched"
	EpisodeState.InProgress -> "$minutesLeft min left"
	EpisodeState.UpNext -> "Up next"
	EpisodeState.Ready -> "Ready to play"
	EpisodeState.NotDownloaded -> "Not downloaded"
	EpisodeState.Upcoming -> "Upcoming · ${airDate ?: "date to be announced"}"
}

/** What OK on the primary pill does. */
internal enum class PrimaryKind { Resume, Play, WatchNow, WatchWhenReady, Download, CaughtUp }

/** The primary pill's label: a first line and the episode title below it. */
internal data class PrimaryLabel(val title: String, val detail: String? = null)

internal fun primaryKind(resume: Boolean, playable: Boolean, watchNow: Boolean, waiting: Boolean, hasTarget: Boolean): PrimaryKind = when {
	!hasTarget -> PrimaryKind.CaughtUp
	resume && playable -> PrimaryKind.Resume
	playable -> PrimaryKind.Play
	watchNow -> PrimaryKind.WatchNow
	waiting -> PrimaryKind.WatchWhenReady
	else -> PrimaryKind.Download
}

internal fun primaryLabel(kind: PrimaryKind, season: Int?, episode: Int?, episodeName: String?, minutesLeft: Long? = null): PrimaryLabel {
	val target = "S$season E$episode"
	val title = when (kind) {
		PrimaryKind.Resume -> "Resume $target · $minutesLeft min left"
		PrimaryKind.Play -> "Play $target"
		PrimaryKind.WatchNow -> "Watch now $target"
		PrimaryKind.WatchWhenReady -> "Watch when ready $target"
		PrimaryKind.Download -> "Download & watch $target"
		PrimaryKind.CaughtUp -> return PrimaryLabel("You're caught up")
	}
	return PrimaryLabel(title, episodeName)
}

/** A season tab's caption: "12 episodes · 4 watched", "9 episodes · watched", "· not in library" when none is local. */
internal fun seasonTabCaption(episodes: Int, watched: Int, inLibrary: Boolean): String = listOfNotNull(
	"$episodes episodes",
	when {
		episodes > 0 && watched >= episodes -> "watched"
		watched > 0 -> "$watched watched"
		else -> null
	},
	"not in library".takeIf { !inLibrary },
).joinToString(" · ")

/** The row the list lands on: the route's episode, else the one in progress, else up next, else the first. */
internal fun landingEpisode(rows: List<Pair<Int, EpisodeState>>, routed: Int = -1): Int =
	rows.firstOrNull { it.first == routed }?.first
		?: rows.firstOrNull { it.second == EpisodeState.InProgress }?.first
		?: rows.firstOrNull { it.second == EpisodeState.UpNext }?.first
		?: rows.firstOrNull()?.first
		?: -1
