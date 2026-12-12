package org.jellyfin.androidtv.ui.requests

import android.content.ActivityNotFoundException
import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import android.widget.Toast
import android.app.AlertDialog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.fragment.app.Fragment
import androidx.fragment.compose.content
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.data.service.BackgroundService
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.playback.PlaybackLauncher
import org.jellyfin.androidtv.util.sdk.TrailerUtils
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.playStateApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.LocationType
import org.koin.android.ext.android.inject
import java.time.LocalDate
import java.util.Locale
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * The series page (S25, mockup A): header, labelled pill actions, season tabs that switch in place, a compact episode
 * list with the focused episode's still, and the episode panel on Menu or long-press. A route to an episode or a season
 * lands here with that season selected and that episode focused: there is no season or episode page.
 */
class SeriesDetailsFragment : Fragment() {
	private val api by inject<ApiClient>()
	private val sessions by inject<SessionRepository>()
	private val navigation by inject<NavigationRepository>()
	private val backgrounds by inject<BackgroundService>()
	private val playback by inject<PlaybackLauncher>()
	private val userPreferences by inject<UserPreferences>()
	private val cleanup by inject<MovieCleanupClient>()
	private lateinit var prefs: RequestPreferences
	private lateinit var client: BridgeClient
	private lateinit var title: CatalogTitle
	private var focus = SeriesFocus()
	private var selectedSeason = -1
	private var localSeries: BaseItemDto? = null
	private var localEpisodes = emptyList<BaseItemDto>()
	private var busy = false
	private var loaded = false
	private var statusText: String? = null
	private var primaryKind = PrimaryKind.Download
	private var primaryTarget: Pair<Int, Int>? = null
	private var statusSource: WatchSource? = null
	private var activeRequest: String? = null
	private val seasonCache = mutableMapOf<Int, CatalogSeasonDetails>()
	private var panelFor: Pair<Int, Int>? = null
	private var panelItem: BaseItemDto? = null
	private var versionIndex = 0
	private var chapters = false

	private var ui by mutableStateOf<SeriesPageUi?>(null)
	private var sheet by mutableStateOf<SheetUi?>(null)
	private var focusRow by mutableIntStateOf(-1)

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?) = content {
		RequestTheme {
			SeriesPage(ui, sheet, focusRow, SeriesPageCallbacks(
				primary = { if (!busy) continueWatching() },
				more = { openMore() },
				selectSeason = ::selectSeason,
				play = { if (!busy) playRow(it.season, it.number) },
				download = { row -> runTask { requireReleased(row.season, row.number); chooseCatalogFile(title, false, row.season, row.number, single = true) } },
				panel = { openPanel(it.season, it.number) },
				closeSheet = ::closeSheet,
			))
		}
	}

	override fun onViewCreated(view: android.view.View, state: Bundle?) {
		runTask {
			val session = sessions.currentSession.value ?: throw BridgeFailure("Sign in to Jellyfin first.")
			prefs = RequestPreferences(requireContext(), "${session.serverId}/${session.userId}")
			val library = RequestLibrary(api)
			val id = arguments?.getString("libraryId")?.let(UUID::fromString)
			val routed = id?.let { api.userLibraryApi.getItem(it).content }
			focus = seriesFocus(requireArguments().getInt("season", -1), requireArguments().getInt("episode", -1), routed)
			try {
				client = BridgeClient(prefs.connection() ?: throw BridgeFailure("Connect the download bridge in Requests settings."))
				val seed = arguments?.getString("data")?.let { bridgeJson.decodeFromString<CatalogTitle>(it) } ?: library.catalogTitle(requireNotNull(id))
				title = client.post("catalog/detail", seed.body())
				localSeries = library.index().owned(title)?.let { runCatching { api.userLibraryApi.getItem(it.id).content }.getOrDefault(it) }
				refreshLocal()
				primaryTarget = runCatching { target(resume = true) }.getOrNull()
				selectedSeason = focus.season.takeIf { number -> title.seasonCards.any { it.number == number } }
					?: primaryTarget?.first
					?: title.seasonCards.map { it.number }.sorted().let { numbers -> numbers.firstOrNull { it > 0 } ?: numbers.firstOrNull() ?: -1 }
				if (selectedSeason >= 0) runCatching { loadSeason(selectedSeason) }
				primaryKind = localPrimaryKind()
				loaded = true
				render()
			} catch (error: CancellationException) { throw error
			} catch (error: Exception) {
				// Without the bridge there is no catalog to draw this page from: the native page is the fallback (tower A1)
				if (id != null) { navigation.navigate(Destinations.nativeItemDetails(id), true); throw error }
				throw error
			}
		}
		viewLifecycleOwner.lifecycleScope.launch {
			viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
				if (loaded) { refreshLocal(); render() }
				while (true) {
					if (loaded && !busy) try { updateStatus() } catch (error: CancellationException) { throw error } catch (_: Exception) {
						statusText = "Status unavailable · open Downloads to retry"; render()
					}
					delay(4_000)
				}
			}
		}
	}

	override fun onResume() { super.onResume(); if (loaded) backgrounds.setCatalogBackdrop(title.backdropUrl) }

	private suspend fun refreshLocal() {
		if (localSeries == null && ::title.isInitialized) localSeries = RequestLibrary(api).index().owned(title)
		localEpisodes = localSeries?.let { RequestLibrary(api).seriesEpisodes(it.id) }.orEmpty()
	}
	private suspend fun loadSeason(number: Int): CatalogSeasonDetails = seasonCache.getOrPutSuspend(number) {
		client.post("catalog/season", buildJsonObject { for ((key, value) in title.body()) put(key, value); put("season", number) })
	}
	private fun local(number: Int, s: Int) = localEpisodes.firstOrNull { it.parentIndexNumber == s && it.indexNumber == number }
	private fun watched(number: Int, s: Int) = local(number, s)?.userData?.played ?: (prefs.read("episode-watched/${title.tmdbId}/$s/$number") == "true")
	private fun playable(item: BaseItemDto?) = item != null && !item.isArchivedMedia() && item.isPlaceHolder != true && item.locationType != LocationType.VIRTUAL
	private fun entry(s: Int, e: Int) = seasonCache[s]?.episodes?.firstOrNull { it.number == e }
	private fun requireReleased(s: Int, e: Int) { if (entry(s, e)?.isReleased() != true && !playable(local(e, s))) throw BridgeFailure("This episode has not been released yet.") }

	private fun localPrimaryKind(): PrimaryKind {
		val target = primaryTarget
		val owned = target?.let { local(it.second, it.first) }
		val resume = resumeEpisode()?.takeIf { it.id == owned?.id }
		return primaryKind(resume != null, playable(owned), statusSource != null, activeRequest != null, target != null)
	}

	private fun render() {
		if (!loaded) return
		backgrounds.setCatalogBackdrop(title.backdropUrl)
		val details = seasonCache[selectedSeason]
		val target = primaryTarget
		val targetEntry = target?.let { entry(it.first, it.second) }
		val minutes = target?.let { local(it.second, it.first) }?.let(::episodeMinutesLeft)
		val primary = primaryLabel(primaryKind, target?.first, target?.second, targetEntry?.name, minutes)
		val rows = details?.episodes.orEmpty().sortedBy { it.number }.map { episode -> row(selectedSeason, episode) }
		val series = localSeries
		val nextSeason = title.seasonCards.filter { it.number > selectedSeason }.minByOrNull { it.number }
		ui = SeriesPageUi(
			title = title.title,
			meta = listOfNotNull(
				title.rating.takeIf { it > 0 }?.let { String.format(Locale.US, "★ %.1f", it) },
				title.year?.toString(),
				title.genres.takeIf { it.isNotEmpty() }?.joinToString(" / "),
				"${title.seasonCards.count { it.number > 0 }} seasons".takeIf { title.seasonCards.count { it.number > 0 } > 1 },
			),
			pills = listOfNotNull(series?.officialRating, series?.status, statusText),
			description = details?.season?.overview?.takeIf { it.isNotBlank() } ?: title.overview,
			primary = primary,
			// Caught up still answers OK with "You're caught up", as today
			primaryEnabled = true,
			actions = listOfNotNull(
				nextSeason?.let { next -> PillAction("Download next season", icon = R.drawable.ic_download) { downloadSeason(next.number) } },
				PillAction("Download next episodes", icon = R.drawable.ic_download) { runTask { val t = target(); chooseCatalogFile(title, false, t.first, t.second, findAvailable = true) } },
				PillAction("Downloads", icon = R.drawable.ic_download) { navigation.navigate(Destinations.requests("downloads")) },
			),
			tabs = title.seasonCards.sortedBy { it.number }.map { card ->
				val known = seasonCache[card.number]?.episodes
				val count = known?.size ?: card.episodeCount
				val seen = known?.count { watched(it.number, card.number) } ?: localEpisodes.count { it.parentIndexNumber == card.number && it.userData?.played == true }
				SeasonTab(card.number, card.name, seasonTabCaption(count, seen, localEpisodes.any { it.parentIndexNumber == card.number && playable(it) }))
			},
			selectedSeason = selectedSeason,
			rows = rows,
			landing = landingEpisode(rows.map { it.number to it.state }, if (focus.season == selectedSeason) focus.episode else -1),
			loadingRows = details == null,
		)
	}

	private fun row(s: Int, episode: CatalogEpisode): EpisodeRow {
		val item = local(episode.number, s)
		val minutes = item?.let(::episodeMinutesLeft)
		val state = episodeState(watched(episode.number, s), minutes, primaryTarget == (s to episode.number), playable(item), episode.isReleased())
		val stateLabel = episodeStateLabel(state, minutes, episode.airDate)
		val library = when {
			playable(item) -> "Ready to play · in your library"
			!episode.isReleased() -> "Upcoming"
			else -> "Not downloaded"
		}
		return EpisodeRow(
			season = s, number = episode.number, title = episode.name, state = state, stateLabel = stateLabel,
			stillUrl = episode.stillUrl ?: title.backdropUrl,
			caption = listOfNotNull(episode.airDate, episode.runtimeMinutes?.let { "$it min" }, library).joinToString(" · "),
			download = !playable(item) && episode.isReleased() && state != EpisodeState.Watched,
		)
	}

	private fun selectSeason(number: Int) {
		selectedSeason = number
		render()
		viewLifecycleOwner.lifecycleScope.launch {
			try { loadSeason(number) } catch (error: CancellationException) { throw error } catch (_: Exception) { return@launch }
			if (selectedSeason == number) render()
		}
	}

	/** On the series page, the episode the viewer is in the middle of comes first (S18). */
	private fun resumeEpisode() = continueEpisode(localEpisodes)
	private suspend fun target(resume: Boolean = false): Pair<Int, Int> {
		if (resume) resumeEpisode()?.let { return requireNotNull(it.parentIndexNumber) to requireNotNull(it.indexNumber) }
		val seasons = title.seasonCards.filter { it.number > 0 }.sortedBy { it.number }.map { it.number }
		val played = localEpisodes.filter { it.userData?.played == true }.mapNotNull { item -> item.parentIndexNumber?.let { s -> item.indexNumber?.let { s to it } } } +
			prefs.entries("episode-watched/${title.tmdbId}/").filterValues { it == "true" }.keys.mapNotNull { key ->
				val parts = key.split('/'); val s = parts.getOrNull(2)?.toIntOrNull(); val e = parts.getOrNull(3)?.toIntOrNull()
				if (s != null && e != null && watched(e, s)) s to e else null
			}
		val latest = played.filter { it.first > 0 }.maxWithOrNull(compareBy({ it.first }, { it.second }))
		for (number in seasons) {
			if (latest != null && number < latest.first) continue
			val candidates = loadSeason(number).episodes.filter { it.isReleased() }
			val first = candidates.firstOrNull { ((!watched(it.number, number)) && (latest == null || number > latest.first || it.number > latest.second)) }
			if (first != null) return number to first.number
		}
		throw BridgeFailure("You're caught up. No more released episodes are available yet.")
	}

	private fun continueWatching() = runTask {
		val target = target(resume = true)
		val item = local(target.second, target.first)
		when {
			playable(item) -> playEpisode(requireNotNull(item))
			statusSource != null -> navigation.navigate(Destinations.requests("player", bridgeJson.encodeToString(requireNotNull(statusSource))))
			activeRequest != null -> navigation.navigate(Destinations.requests("downloads", "$activeRequest:watch"))
			else -> chooseCatalogFile(title, true, target.first, target.second, skipEpisodes = loadSeason(target.first).episodes.filter { watched(it.number, target.first) }.map { it.number }, findAvailable = true)
		}
	}
	/** OK on a row: play or resume it when it is in the library, else fetch it to watch. */
	private fun playRow(s: Int, e: Int) = runTask {
		val existing = local(e, s)
		if (playable(existing)) playEpisode(requireNotNull(existing))
		else { requireReleased(s, e); chooseCatalogFile(title, true, s, e) }
	}
	private fun downloadSeason(number: Int) = runTask {
		val first = loadSeason(number).episodes.firstOrNull { it.isReleased() } ?: throw BridgeFailure("No episodes released yet.")
		chooseCatalogFile(title, false, number, first.number, findAvailable = true)
	}
	/** [localEpisodes] carry no media sources; the player needs the full items, and the next ones for autoplay. */
	private suspend fun playEpisode(item: BaseItemDto, fromStart: Boolean = false, position: Int? = null) {
		val queue = RequestLibrary(api).episodePlaybackQueue(item, userPreferences[UserPreferences.mediaQueuingEnabled])
		if (queue.isEmpty()) throw BridgeFailure("This episode cannot be played yet.")
		// A chosen version plays that version (upstream's Select version)
		val version = panelItem?.takeIf { it.id == item.id }?.mediaSources?.getOrNull(versionIndex)?.takeIf { versionIndex > 0 }?.id
		val items = if (version != null) listOf(api.userLibraryApi.getItem(UUID.fromString(version)).content) + queue.drop(1) else queue
		// Start where the viewer left off, as upstream's details page resumes
		val preroll = userPreferences[UserPreferences.resumeSubtractDuration].toIntOrNull()?.seconds ?: Duration.ZERO
		playback.launch(requireContext(), items, position = position ?: if (fromStart) 0 else resumeStartMs(items.first(), preroll))
	}
	private fun markWatched(s: Int, e: Int? = null) = runTask {
		val entries = loadSeason(s).episodes.filter { (it.isReleased() || playable(local(it.number, s))) && (e == null || it.number == e) }
		if (entries.isEmpty()) throw BridgeFailure("No released episodes to mark watched yet.")
		val played = !entries.all { watched(it.number, s) }
		for (entry in entries) {
			local(entry.number, s)?.let { if (played) api.playStateApi.markPlayedItem(itemId = it.id) else api.playStateApi.markUnplayedItem(itemId = it.id) }
			prefs.write("episode-watched/${title.tmdbId}/$s/${entry.number}", played.toString())
		}
		try {
			if (played) for (entry in entries) local(entry.number, s)?.let { cleanup.archiveWatchedMedia(it.id) }
		} finally { refreshLocal(); afterChange() }
		Toast.makeText(requireContext(), if (played) "Marked watched · watched episode files cleaned up" else "Marked unwatched", Toast.LENGTH_LONG).show()
	}
	private fun cleanWatched(s: Int, e: Int? = null) = runTask {
		var count = 0
		for (item in localEpisodes.filter { it.parentIndexNumber == s && (e == null || it.indexNumber == e) && it.userData?.played == true && playable(it) }) {
			if (cleanup.archiveWatchedMedia(item.id)) count++
		}
		refreshLocal(); afterChange()
		Toast.makeText(requireContext(), "$count watched episode files removed · thumbnails kept", Toast.LENGTH_LONG).show()
	}
	private suspend fun afterChange() {
		primaryTarget = runCatching { target(resume = true) }.getOrNull()
		primaryKind = localPrimaryKind()
		render()
		panelFor?.let { (s, e) -> buildPanel(s, e) }
	}

	// The series page's More: season actions for the selected tab, trailers and delete where they apply
	private fun openMore() {
		val s = selectedSeason
		val entries = seasonCache[s]?.episodes.orEmpty().filter { it.isReleased() }
		val allWatched = entries.isNotEmpty() && entries.all { watched(it.number, s) }
		val name = title.seasonCards.firstOrNull { it.number == s }?.name ?: "Season $s"
		val previous = title.seasonCards.filter { it.number in 1 until s }.maxByOrNull { it.number }
		val series = localSeries
		panelFor = null
		focusRow = MORE_FOCUS
		sheet = SheetUi(title.title, name, actions = listOfNotNull(
			PillAction("Download $name") { closeSheet(); downloadSeason(s) },
			PillAction(if (allWatched) "Mark $name unwatched" else "Mark $name watched & clean up") { closeSheet(); markWatched(s) },
			PillAction("Clean up watched episodes", name) { closeSheet(); cleanWatched(s) },
			previous?.let { PillAction("Clean up previous season", it.name) { closeSheet(); cleanWatched(it.number) } },
			series?.takeIf(::hasTrailers)?.let { item -> PillAction("Play trailers") { closeSheet(); playTrailers(item) } },
			series?.takeIf { it.canDelete == true }?.let { item -> PillAction("Delete series") { confirmDelete(item, title.title) { navigation.goBack() } } },
		))
	}

	private fun openPanel(s: Int, e: Int) {
		panelFor = s to e
		versionIndex = 0
		chapters = false
		focusRow = e
		panelItem = null
		buildPanel(s, e)
		val item = local(e, s) ?: return
		viewLifecycleOwner.lifecycleScope.launch {
			// The full item carries versions, chapters, trailers and the delete right
			panelItem = try { api.userLibraryApi.getItem(item.id).content } catch (error: CancellationException) { throw error } catch (_: Exception) { null }
			if (panelFor == s to e) buildPanel(s, e)
		}
	}

	/** The episode panel: every action the episode page had, plus upstream's for a library episode (tower A1). */
	private fun buildPanel(s: Int, e: Int) {
		val entry = entry(s, e) ?: return
		val item = local(e, s)
		val full = panelItem?.takeIf { it.id == item?.id }
		val minutes = item?.let(::episodeMinutesLeft)
		val watchedNow = watched(e, s)
		val heading = "S$s E$e · ${entry.name}"
		if (chapters && full != null) {
			sheet = SheetUi(heading, "Chapters", actions = full.chapters.orEmpty().map { chapter ->
				val ms = (chapter.startPositionTicks / 10_000).toInt()
				PillAction(chapter.name ?: "Chapter", formatTime(ms)) { closeSheet(); runTask { playEpisode(requireNotNull(item), position = ms) } }
			})
			return
		}
		val versions = full?.mediaSources.orEmpty()
		sheet = SheetUi(
			title = heading,
			info = listOfNotNull(entry.airDate, entry.runtimeMinutes?.let { "$it min" }, episodeStateLabel(episodeState(watchedNow, minutes, false, playable(item), entry.isReleased()), minutes, entry.airDate)).joinToString(" · "),
			overview = entry.overview,
			cast = title.people.take(8).takeIf { it.isNotEmpty() }?.joinToString(", ") { if (it.role.isNotBlank()) "${it.name} (${it.role})" else it.name },
			actions = listOfNotNull(
				when {
					playable(item) && minutes != null -> PillAction("Resume", "$minutes min left") { closeSheet(); playRow(s, e) }
					playable(item) -> PillAction("Play") { closeSheet(); playRow(s, e) }
					entry.isReleased() -> PillAction("Download & watch") { closeSheet(); playRow(s, e) }
					else -> null
				},
				if (playable(item) && minutes != null) PillAction("Play from start") { closeSheet(); runTask { playEpisode(requireNotNull(item), fromStart = true) } } else null,
				if (playable(item) && versions.size > 1) PillAction("Version", versions.getOrNull(versionIndex)?.name) { versionIndex = (versionIndex + 1) % versions.size; buildPanel(s, e) } else null,
				if (playable(item) && full?.chapters.orEmpty().isNotEmpty()) PillAction("Chapters", "${full?.chapters?.size}") { chapters = true; buildPanel(s, e) } else null,
				full?.takeIf(::hasTrailers)?.let { PillAction("Play trailer") { closeSheet(); playTrailers(it) } },
				if (entry.isReleased() && !playable(item)) PillAction("Download this episode") { closeSheet(); runTask { chooseCatalogFile(title, false, s, e, single = true) } } else null,
				if (entry.isReleased()) PillAction("Download from here") { closeSheet(); runTask { chooseCatalogFile(title, false, s, e) } } else null,
				if (entry.isReleased() || item != null) PillAction(if (watchedNow) "Mark unwatched" else "Mark watched & clean up") { markWatched(s, e) } else null,
				if (item?.userData?.played == true && playable(item)) PillAction("Clean up this episode") { cleanWatched(s, e) } else null,
				item?.let { local -> PillAction(if (local.userData?.isFavorite == true) "Remove from favourites" else "Add to favourites") { toggleFavorite(local) } },
				item?.let { local -> PillAction("Find subtitles") { closeSheet(); navigation.navigate(Destinations.requests("library-subtitles", local.id.toString())) } },
				full?.takeIf { it.canDelete == true }?.let { PillAction("Delete") { confirmDelete(it, heading) { closeSheet() } } },
			),
		)
	}

	private fun closeSheet() {
		if (chapters && panelFor != null) { chapters = false; panelFor?.let { (s, e) -> buildPanel(s, e) }; return }
		sheet = null
		panelFor = null
		panelItem = null
	}

	private fun toggleFavorite(item: BaseItemDto) = runTask {
		if (item.userData?.isFavorite == true) api.userLibraryApi.unmarkFavoriteItem(itemId = item.id) else api.userLibraryApi.markFavoriteItem(itemId = item.id)
		refreshLocal(); afterChange()
	}

	private fun hasTrailers(item: BaseItemDto) = (item.localTrailerCount ?: 0) > 0 || item.remoteTrailers.orEmpty().isNotEmpty()

	/** Upstream's Play trailers: a local trailer in the player, else the remote one in its app. */
	private fun playTrailers(item: BaseItemDto) = runTask {
		if ((item.localTrailerCount ?: 0) > 0) {
			val trailers = api.userLibraryApi.getLocalTrailers(item.id).content
			playback.launch(requireContext(), trailers)
		} else try {
			TrailerUtils.getExternalTrailerIntent(requireContext(), item)?.let(::startActivity)
		} catch (_: ActivityNotFoundException) {
			throw BridgeFailure(getString(R.string.no_player_message))
		}
	}

	/** Upstream's Delete, with its confirmation. */
	private fun confirmDelete(item: BaseItemDto, name: String, after: () -> Unit) {
		AlertDialog.Builder(requireContext())
			.setTitle("Delete $name?")
			.setMessage(R.string.item_delete_confirm_message)
			.setNegativeButton(R.string.lbl_no, null)
			.setPositiveButton(R.string.lbl_delete) { _, _ ->
				runTask {
					api.libraryApi.deleteItem(item.id)
					Toast.makeText(requireContext(), getString(R.string.item_deleted, name), Toast.LENGTH_LONG).show()
					after()
					runCatching { refreshLocal(); afterChange() }
				}
			}
			.show()
	}

	private suspend fun updateStatus() {
		val before = localEpisodes.map { Triple(it.id, playable(it), it.userData?.played) }
		refreshLocal()
		val changed = before != localEpisodes.map { Triple(it.id, playable(it), it.userData?.played) }
		val target = runCatching { target(resume = true) }.getOrNull()
		primaryTarget = target
		val owned = target?.let { local(it.second, it.first) }
		val saved = prefs.read("latest-request")?.takeIf { id -> prefs.read("title/$id")?.let { bridgeJson.decodeFromString<CatalogTitle>(it).identity == title.identity } == true }
		val savedStatus = saved?.let { client.post<DownloadStatus>("download/session", buildJsonObject { put("request_id", it) }) }?.takeIf { target != null && it.season == target.first && it.episode == target.second }
		val transfers = client.get<DownloadQueue>("downloads").transfers
		val transfer = transfers.firstOrNull { it.kind == "series" && title.imdbId != null && it.imdbId == title.imdbId && target != null && it.season == target.first && it.episode == target.second }
		activeRequest = transfer?.appRequestId ?: saved.takeIf { savedStatus?.state in setOf("queued", "pending", "requesting", "downloading") }
		val sources = listOfNotNull(
			savedStatus?.takeIf { it.canWatch && it.playbackId != null }?.let { WatchSource(it.playbackId!!, title.title, "series", title.tmdbId, title.imdbId, season = it.season, episode = it.episode, requestId = saved) },
			transfer?.takeIf { it.canWatch && it.playbackId != null }?.watchSource()?.copy(tmdbId = title.tmdbId),
		)
		statusSource = episodePlayback(target, sources)
		statusText = when {
			playable(owned) -> "Ready to play · in your library"
			statusSource != null -> "Ready to play"
			activeRequest != null && transfer == null -> "Queued · waiting for episode"
			transfer != null -> "${transfer.status.replaceFirstChar { it.uppercase() }} · ${if (transfer.totalBytes > 0) transfer.downloadedBytes * 100 / transfer.totalBytes else 0}%"
			target == null -> "You're caught up"
			else -> "Not downloaded · S${target.first} E${target.second}"
		}
		primaryKind = localPrimaryKind()
		render()
		if (changed) panelFor?.let { (s, e) -> if (!chapters) buildPanel(s, e) }
	}

	private fun runTask(block: suspend () -> Unit) { if (busy) return; viewLifecycleOwner.lifecycleScope.launch {
		busy = true
		try { block() } catch (error: CancellationException) { throw error } catch (error: Exception) { Toast.makeText(requireContext(), error.message ?: "Could not load series", Toast.LENGTH_LONG).show() } finally { busy = false }
	} }
}

/** [SeriesPage]'s focus after More closes: the More pill. */
internal const val MORE_FOCUS = -2

private fun formatTime(ms: Int): String {
	val total = ms / 1000
	val h = total / 3600; val m = total % 3600 / 60; val s = total % 60
	return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
}

internal fun CatalogEpisode.isReleased(today: LocalDate = LocalDate.now()): Boolean = airDate?.let { runCatching { !LocalDate.parse(it).isAfter(today) }.getOrDefault(false) } ?: false
private suspend fun <K, V> MutableMap<K, V>.getOrPutSuspend(key: K, value: suspend () -> V): V = this[key] ?: value().also { this[key] = it }

/** The series page's continue episode: the most recently played episode watched part way, or null when none is. */
internal fun continueEpisode(episodes: List<BaseItemDto>): BaseItemDto? = episodes
	.filter { it.parentIndexNumber != null && it.indexNumber != null && episodeMinutesLeft(it) != null }
	.sortedByDescending { it.userData?.lastPlayedDate }
	.firstOrNull()

/** Minutes left of an episode watched part way, or null when it is not in progress. */
internal fun episodeMinutesLeft(item: BaseItemDto): Long? {
	val position = item.userData?.playbackPositionTicks?.takeIf { it > 0 && item.userData?.played != true } ?: return null
	val runtime = item.runTimeTicks?.takeIf { it > position } ?: return null
	return ((runtime - position) / 600_000_000L).coerceAtLeast(1)
}

/** Never let later queued episodes replace the episode the viewer is continuing. */
internal fun episodePlayback(target: Pair<Int, Int>?, sources: List<WatchSource>): WatchSource? =
	target?.let { (season, episode) -> sources.firstOrNull { it.season == season && it.episode == episode } }
