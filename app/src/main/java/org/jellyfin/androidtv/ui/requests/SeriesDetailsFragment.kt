package org.jellyfin.androidtv.ui.requests

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.leanback.app.RowsSupportFragment
import androidx.leanback.widget.ClassPresenterSelector
import androidx.leanback.widget.HeaderItem
import androidx.leanback.widget.ListRow
import androidx.leanback.widget.ListRowPresenter
import androidx.leanback.widget.Row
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
import org.jellyfin.androidtv.data.model.InfoItem
import org.jellyfin.androidtv.data.service.BackgroundService
import org.jellyfin.androidtv.databinding.FragmentFullDetailsBinding
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.TextUnderButton
import org.jellyfin.androidtv.ui.itemdetail.MyDetailsOverviewRow
import org.jellyfin.androidtv.ui.itemhandling.BaseItemDtoBaseRowItem
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.playback.PlaybackLauncher
import org.jellyfin.androidtv.ui.presentation.CardPresenter
import org.jellyfin.androidtv.ui.presentation.CustomListRowPresenter
import org.jellyfin.androidtv.ui.presentation.MutableObjectAdapter
import org.jellyfin.androidtv.ui.presentation.MyDetailsOverviewRowPresenter
import org.jellyfin.androidtv.util.MarkdownRenderer
import org.jellyfin.androidtv.util.apiclient.JellyfinImage
import org.jellyfin.androidtv.util.apiclient.JellyfinImageSource
import org.jellyfin.androidtv.util.dp
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.api.client.extensions.playStateApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.koin.android.ext.android.inject
import java.time.LocalDate
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import org.jellyfin.androidtv.constant.ImageType as RowImageType

/** Complete catalog seasons/episodes, presented with the app's native details and cards. */
class SeriesDetailsFragment : Fragment() {
	private val api by inject<ApiClient>()
	private val sessions by inject<SessionRepository>()
	private val navigation by inject<NavigationRepository>()
	private val backgrounds by inject<BackgroundService>()
	private val markdown by inject<MarkdownRenderer>()
	private val playback by inject<PlaybackLauncher>()
	private val userPreferences by inject<UserPreferences>()
		private val cleanup by inject<MovieCleanupClient>()
	private lateinit var rows: RowsSupportFragment
	private lateinit var presenter: MyDetailsOverviewRowPresenter
	private lateinit var adapter: MutableObjectAdapter<Row>
	private lateinit var prefs: RequestPreferences
	private lateinit var client: BridgeClient
	private lateinit var title: CatalogTitle
	private var season = -1
	private var episode = -1
	private var localSeries: BaseItemDto? = null
	private var localEpisodes = emptyList<BaseItemDto>()
	private var details: CatalogSeasonDetails? = null
	private var busy = false
	private var loaded = false
	private var initialFocus = true
	private var playButton: TextUnderButton? = null
	private var statusSource: WatchSource? = null
	private var activeRequest: String? = null
	private var nextEpisode: Pair<Int, CatalogEpisode>? = null
	private val seasonCache = mutableMapOf<Int, CatalogSeasonDetails>()
	/** On the series page, the season whose episodes show below the seasons (one-page series flow). */
	private var browseSeason = -1
	private val browseCards by lazy { MutableObjectAdapter<Any>(CardPresenter(true, 200)) }

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?) = FragmentFullDetailsBinding.inflate(inflater, container, false).root

	override fun onViewCreated(view: View, state: Bundle?) {
		rows = RowsSupportFragment()
		childFragmentManager.beginTransaction().replace(R.id.rowsFragment, rows).commitNow()
		presenter = MyDetailsOverviewRowPresenter(markdown)
		adapter = MutableObjectAdapter(ClassPresenterSelector().apply {
			addClassPresenter(MyDetailsOverviewRow::class.java, presenter)
			addClassPresenter(ListRow::class.java, CustomListRowPresenter(10.dp(requireContext())))
		})
		rows.adapter = adapter
		rows.setOnItemViewClickedListener { _, item, _, _ ->
			when (item) {
				is SeasonCard -> open(item.season.number)
				// On the series page and for the next episode, an episode plays (or is fetched to watch) in one click
				is EpisodeCard -> if (!item.next && season >= 0) open(season, item.episode.number) else runTask {
					if (!item.episode.isReleased()) throw BridgeFailure("This episode has not been released yet.")
					val existing = local(item.episode.number, item.season)
					if (playable(existing)) playEpisode(requireNotNull(existing))
					else chooseCatalogFile(title, true, item.season, item.episode.number)
				}
			}
		}
		rows.setOnItemViewSelectedListener { _, item, _, _ ->
			if (item is SeasonCard && season < 0 && item.season.number != browseSeason) browse(item.season.number)
		}
		runTask {
			val session = sessions.currentSession.value ?: throw BridgeFailure("Sign in to Jellyfin first.")
			prefs = RequestPreferences(requireContext(), "${session.serverId}/${session.userId}")
			val library = RequestLibrary(api)
			val id = arguments?.getString("libraryId")?.let(UUID::fromString)
			season = requireArguments().getInt("season", -1)
			episode = requireArguments().getInt("episode", -1)
			if (id != null) {
				val item = api.userLibraryApi.getItem(id).content
				if (season < 0 && item.type == BaseItemKind.SEASON) season = item.indexNumber ?: -1
				if (item.type == BaseItemKind.EPISODE) {
					season = item.parentIndexNumber ?: -1; episode = item.indexNumber ?: -1
				}
			}
			try {
				client = BridgeClient(prefs.connection() ?: throw BridgeFailure("Connect the download bridge in Requests settings."))
				val seed = arguments?.getString("data")?.let { bridgeJson.decodeFromString<CatalogTitle>(it) } ?: library.catalogTitle(requireNotNull(id))
				title = client.post("catalog/detail", seed.body())
				localSeries = library.index().owned(title)
				refreshLocal()
				if (season >= 0) details = loadSeason(season)
				if (episode >= 0) prepareNext()
				if (season < 0) browseSeason = runCatching { target().first }.getOrNull()
					?: title.seasonCards.map { it.number }.sorted().let { numbers -> numbers.firstOrNull { it > 0 } ?: numbers.firstOrNull() ?: -1 }
				if (browseSeason >= 0) runCatching { loadSeason(browseSeason) }
				loaded = true
				render()
			} catch (error: CancellationException) { throw error
			} catch (error: Exception) {
				if (id != null) { navigation.navigate(Destinations.nativeItemDetails(id), true); throw error }
				throw error
			}
		}
		viewLifecycleOwner.lifecycleScope.launch {
			viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
				if (loaded) { refreshLocal(); render() }
				while (true) {
					if (loaded && !busy) try { updateStatus() } catch (error: CancellationException) { throw error } catch (_: Exception) { presenter.viewHolder?.setInfoValue1("Status unavailable · open Downloads to retry") }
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
	private suspend fun prepareNext() {
		nextEpisode = details?.episodes?.firstOrNull { it.number > episode }?.let { season to it }
		if (nextEpisode == null) {
			val next = title.seasonCards.firstOrNull { it.number > season } ?: return
			nextEpisode = loadSeason(next.number).episodes.firstOrNull()?.let { next.number to it }
		}
	}
	private fun local(number: Int, s: Int = season) = localEpisodes.firstOrNull { it.parentIndexNumber == s && it.indexNumber == number }
	private fun watched(number: Int, s: Int = season) = local(number, s)?.userData?.played ?: (prefs.read("episode-watched/${title.tmdbId}/$s/$number") == "true")
	private fun playable(item: BaseItemDto?) = item != null && !item.isArchivedMedia() && item.isPlaceHolder != true && item.locationType != org.jellyfin.sdk.model.api.LocationType.VIRTUAL
	private fun selected() = details?.episodes?.firstOrNull { it.number == episode }

	private fun render() {
		backgrounds.setCatalogBackdrop(title.backdropUrl)
		val ep = selected()
		val summary = ep?.overview ?: details?.season?.overview?.takeIf { it.isNotBlank() } ?: title.overview
		val heading = ep?.let { "${it.number}. ${it.name}" } ?: details?.season?.name ?: title.title
		val item = catalogItem(title).copy(name = heading, type = if (episode >= 0) BaseItemKind.EPISODE else if (season >= 0) BaseItemKind.SEASON else BaseItemKind.SERIES,
			premiereDate = (ep?.airDate ?: details?.season?.airDate ?: title.releaseDate)?.let { runCatching { LocalDate.parse(it).atStartOfDay() }.getOrNull() },
			runTimeTicks = ep?.runtimeMinutes?.toLong()?.times(600_000_000L),
			productionYear = (ep?.airDate ?: details?.season?.airDate)?.take(4)?.toIntOrNull() ?: title.year)
		val row = MyDetailsOverviewRow(item, imageDrawable = ep?.stillUrl ?: details?.season?.posterUrl ?: title.posterUrl, summary = summary,
			infoItem1 = InfoItem("Availability", "Checking…"), infoItem2 = InfoItem(if (season >= 0) title.title else "Seasons", if (episode >= 0) "S$season · E$episode" else if (season >= 0) "${details?.episodes?.size ?: 0} episodes" else "${title.seasonCards.size}"))
		val play = button(R.drawable.ic_play, if (episode >= 0) "Play / download & watch" else "Continue watching") { continueWatching() }
		playButton = play
		play.isEnabled = (ep?.let { it.isReleased() || playable(local(it.number)) }) ?: (season < 0 || details?.episodes?.any { it.isReleased() } == true)
		row.addAction(play)
		row.addAction(button(R.drawable.ic_download, if (episode >= 0) "Download from here" else if (season >= 0) "Download season" else "Download next episodes") {
			runTask { val target = target(wholeSeason = season >= 0 && episode < 0); chooseCatalogFile(title, false, target.first, target.second, findAvailable = episode < 0) }
		})
		if (episode >= 0) {
			row.addAction(button(R.drawable.ic_download, "Download this episode") { runTask { requireReleased(); chooseCatalogFile(title, false, season, episode, single = true) } })
		}
		if (season >= 0) {
			row.addAction(button(R.drawable.ic_check, if (episode >= 0 && watched(episode)) "Mark unwatched" else if (episode >= 0) "Mark watched & clean up" else if (details?.episodes?.filter { it.isReleased() }?.takeIf { it.isNotEmpty() }?.all { watched(it.number) } == true) "Mark season unwatched" else "Mark season watched & clean up") { markWatched() })
			row.addAction(button(R.drawable.ic_delete, "Clean up watched episodes") { cleanWatched() })
			val previous = title.seasonCards.lastOrNull { it.number in 1 until season }
			if (previous != null) row.addAction(button(R.drawable.ic_delete, "Clean up previous season") { cleanWatched(previous.number) })
			val next = title.seasonCards.firstOrNull { it.number > season }
			if (next != null) row.addAction(button(R.drawable.ic_download, "Download next season") { runTask {
				val first = loadSeason(next.number).episodes.firstOrNull { it.isReleased() } ?: throw BridgeFailure("No episodes released yet.")
				chooseCatalogFile(title, false, next.number, first.number, findAvailable = true)
			} })
		}
		row.addAction(button(R.drawable.ic_download, "Downloads") { navigation.navigate(Destinations.requests("downloads")) })
		adapter.clear(); adapter.add(row)
		val cards = MutableObjectAdapter<Any>(CardPresenter(true, if (season < 0) 140 else 200))
		if (season < 0) {
			title.seasonCards.sortedBy { it.number }.forEach { card -> cards.add(SeasonCard(title, card, localEpisodes.any { it.parentIndexNumber == card.number && playable(it) })) }
			adapter.add(ListRow(HeaderItem("Seasons · open one to manage it"), cards))
			if (browseSeason >= 0) {
				fillBrowse()
				adapter.add(ListRow(HeaderItem(browseHeader()), browseCards))
			}
		} else if (episode < 0) {
			// Catalog rows are permanent; local items only supply playback and watched state.
			details?.episodes?.sortedBy { it.number }?.forEach { entry -> cards.add(EpisodeCard(title, season, entry, playable(local(entry.number)), watched(entry.number))) }
			adapter.add(ListRow(HeaderItem("Episodes"), cards))
		} else {
			nextEpisode?.let { (s, next) ->
				cards.add(EpisodeCard(title, s, next, playable(local(next.number, s)), watched(next.number, s), next = true))
				adapter.add(ListRow(HeaderItem("Next episode · play or download remaining episodes"), cards))
			}
		}
		if (initialFocus) { initialFocus = false; view?.post { play.requestFocus(); selectBrowsedSeason() } }
	}

	private fun browseHeader() = "${title.seasonCards.firstOrNull { it.number == browseSeason }?.name ?: "Season $browseSeason"} · play or download an episode"
	private fun browseCard(number: Int, entry: CatalogEpisode) = local(entry.number, number).let { item ->
		EpisodeCard(title, number, entry, playable(item), watched(entry.number, number), local = item)
	}
	private fun fillBrowse() {
		val entries = seasonCache[browseSeason]?.episodes ?: return
		browseCards.replaceAll(entries.sortedBy { it.number }.map { browseCard(browseSeason, it) }, areItemsTheSame = { old, new ->
			(old as? EpisodeCard)?.itemId == (new as? EpisodeCard)?.itemId
		}, areContentsTheSame = { _, _ -> false })
	}
	/** Shows a season's episodes below the seasons, without leaving the page. */
	private fun browse(number: Int) {
		browseSeason = number
		viewLifecycleOwner.lifecycleScope.launch {
			try { loadSeason(number) } catch (error: CancellationException) { throw error } catch (_: Exception) { return@launch }
			if (browseSeason != number) return@launch
			fillBrowse()
			val index = (0 until adapter.size()).firstOrNull { (adapter.get(it) as? ListRow)?.adapter === browseCards }
			if (index != null) adapter.set(index, ListRow(HeaderItem(browseHeader()), browseCards))
			else adapter.add(ListRow(HeaderItem(browseHeader()), browseCards))
		}
	}
	/** The seasons row starts on the season the viewer is in, so its episodes match what shows below. */
	private fun selectBrowsedSeason() {
		if (season >= 0 || browseSeason < 0) return
		val index = title.seasonCards.sortedBy { it.number }.indexOfFirst { it.number == browseSeason }.takeIf { it >= 0 } ?: return
		(rows.getRowViewHolder(1) as? ListRowPresenter.ViewHolder)?.gridView?.selectedPosition = index
	}

	private fun requireReleased() { if (selected()?.isReleased() != true && !playable(local(episode))) throw BridgeFailure("This episode has not been released yet.") }
	/** On the series page, the episode the viewer is in the middle of comes first (S18). */
	private fun resumeEpisode() = if (season < 0 && episode < 0) continueEpisode(localEpisodes) else null
	private suspend fun target(wholeSeason: Boolean = false, resume: Boolean = false): Pair<Int, Int> {
		if (episode >= 0) { requireReleased(); return season to episode }
		if (resume) resumeEpisode()?.let { return requireNotNull(it.parentIndexNumber) to requireNotNull(it.indexNumber) }
		val seasons = if (season >= 0) listOf(season) else title.seasonCards.filter { it.number > 0 }.sortedBy { it.number }.map { it.number }
		val played = localEpisodes.filter { it.userData?.played == true }.mapNotNull { item -> item.parentIndexNumber?.let { s -> item.indexNumber?.let { s to it } } } +
			prefs.entries("episode-watched/${title.tmdbId}/").filterValues { it == "true" }.keys.mapNotNull { key ->
				val parts = key.split('/'); val s = parts.getOrNull(2)?.toIntOrNull(); val e = parts.getOrNull(3)?.toIntOrNull()
				if (s != null && e != null && watched(e, s)) s to e else null
			}
		val latest = played.filter { (season < 0 && it.first > 0) || it.first == season }.maxWithOrNull(compareBy({ it.first }, { it.second }))
		for (number in seasons) {
			if (!wholeSeason && latest != null && number < latest.first) continue
			val candidates = loadSeason(number).episodes.filter { it.isReleased() }
			val first = candidates.firstOrNull { wholeSeason || ((!watched(it.number, number)) && (latest == null || number > latest.first || it.number > latest.second)) }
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
			else -> chooseCatalogFile(title, true, target.first, target.second, skipEpisodes = if (episode >= 0) emptyList() else loadSeason(target.first).episodes.filter { watched(it.number, target.first) }.map { it.number }, findAvailable = episode < 0)
		}
	}
	/** [localEpisodes] carry no media sources; the player needs the full items, and the next ones for autoplay. */
	private suspend fun playEpisode(item: BaseItemDto) {
		val queue = RequestLibrary(api).episodePlaybackQueue(item, userPreferences[UserPreferences.mediaQueuingEnabled])
		if (queue.isEmpty()) throw BridgeFailure("This episode cannot be played yet.")
		// Start where the viewer left off, as upstream's details page resumes
		val preroll = userPreferences[UserPreferences.resumeSubtractDuration].toIntOrNull()?.seconds ?: Duration.ZERO
		playback.launch(requireContext(), queue, position = resumeStartMs(queue.first(), preroll))
	}
	private fun markWatched() = runTask {
		val entries = details?.episodes.orEmpty().filter { it.isReleased() && (episode < 0 || it.number == episode) }
		if (entries.isEmpty()) throw BridgeFailure("No released episodes to mark watched yet.")
		val played = !entries.all { watched(it.number) }
		for (entry in entries) {
			local(entry.number)?.let { if (played) api.playStateApi.markPlayedItem(itemId = it.id) else api.playStateApi.markUnplayedItem(itemId = it.id) }
			prefs.write("episode-watched/${title.tmdbId}/$season/${entry.number}", played.toString())
		}
		try {
			if (played) for (entry in entries) local(entry.number)?.let { cleanup.archiveWatchedMedia(it.id) }
		} finally { refreshLocal(); render() }
		Toast.makeText(requireContext(), if (played) "Marked watched · watched episode files cleaned up" else "Marked unwatched", Toast.LENGTH_LONG).show()
	}
	private fun cleanWatched(seasonNumber: Int = season) = runTask {
		var count = 0
		for (item in localEpisodes.filter { it.parentIndexNumber == seasonNumber && (seasonNumber != season || episode < 0 || it.indexNumber == episode) && it.userData?.played == true && playable(it) }) {
			if (cleanup.archiveWatchedMedia(item.id)) count++
		}
		refreshLocal(); render()
		Toast.makeText(requireContext(), "$count watched episode files removed · thumbnails kept", Toast.LENGTH_LONG).show()
	}
	private suspend fun updateStatus() {
		val before = localEpisodes.map { Triple(it.id, playable(it), it.userData?.played) }
		refreshLocal()
		if (before != localEpisodes.map { Triple(it.id, playable(it), it.userData?.played) }) {
			val position = rows.selectedPosition
			render()
			rows.setSelectedPosition(position.coerceAtLeast(0))
		}
		val target = runCatching { target(resume = true) }.getOrNull()
		val owned = target?.let { local(it.second, it.first) }
		val resume = resumeEpisode()?.takeIf { it.id == owned?.id }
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
		val state = when {
			episode >= 0 && selected()?.isReleased() != true && !playable(owned) -> "Upcoming · ${selected()?.airDate ?: "release date to be announced"}"
			playable(owned) -> "Ready to play · in your library"
			statusSource != null -> "Ready to play"
			activeRequest != null && transfer == null -> "Queued · waiting for episode"
			transfer != null -> "${transfer.status.replaceFirstChar { it.uppercase() }} · ${if (transfer.totalBytes > 0) transfer.downloadedBytes * 100 / transfer.totalBytes else 0}%"
			target == null -> "You're caught up"
			else -> "Not downloaded · S${target.first} E${target.second}"
		}
		presenter.viewHolder?.setInfoValue1(state)
		playButton?.setLabel(when { resume != null && playable(owned) -> resumeLabel(resume); playable(owned) -> "Play"; statusSource != null -> "Watch now"; activeRequest != null || transfer != null -> "Watch when ready"; else -> "Download & watch" })
	}
	private fun open(s: Int, e: Int = -1) { navigation.navigate(Destinations.seriesDetails(bridgeJson.encodeToString(title.copy(people = emptyList(), recommendations = emptyList())), season = s, episode = e)) }
	private fun button(icon: Int, label: String, action: () -> Unit) = TextUnderButton.create(requireContext(), icon, 40.dp(requireContext()), 2, label) { if (!busy) action() }
	private fun runTask(block: suspend () -> Unit) { if (busy) return; viewLifecycleOwner.lifecycleScope.launch {
		busy = true
		try { block() } catch (error: CancellationException) { throw error } catch (error: Exception) { Toast.makeText(requireContext(), error.message ?: "Could not load series", Toast.LENGTH_LONG).show() } finally { busy = false }
	} }
}

internal fun CatalogEpisode.isReleased(today: LocalDate = LocalDate.now()): Boolean = airDate?.let { runCatching { !LocalDate.parse(it).isAfter(today) }.getOrDefault(false) } ?: false
private suspend fun <K, V> MutableMap<K, V>.getOrPutSuspend(key: K, value: suspend () -> V): V = this[key] ?: value().also { this[key] = it }

private class SeasonCard(val series: CatalogTitle, val season: CatalogSeason, available: Boolean) : BaseItemDtoBaseRowItem(
	BaseItemDto(id = UUID.nameUUIDFromBytes("${series.identity}/season/${season.number}".toByteArray()), name = season.name, type = BaseItemKind.SEASON, productionYear = season.airDate?.take(4)?.toIntOrNull()),
) {
	override val isUnavailable = !available
	override fun getSubText(context: Context) = listOfNotNull(season.airDate?.take(4), "${season.episodeCount} episodes").joinToString(" · ")
	override fun getImage(imageType: RowImageType) = seriesImage(itemId!!, season.posterUrl ?: series.posterUrl, 2f / 3f)
}
private class EpisodeCard(
	val series: CatalogTitle, val season: Int, val episode: CatalogEpisode, available: Boolean, played: Boolean, val next: Boolean = false, local: BaseItemDto? = null,
) : BaseItemDtoBaseRowItem(
	// The library item's user data draws the card's watched mark and progress bar
	BaseItemDto(id = UUID.nameUUIDFromBytes("${series.identity}/$season/${episode.number}".toByteArray()), name = "${episode.number}. ${episode.name}", type = BaseItemKind.EPISODE,
		mediaType = local?.mediaType ?: org.jellyfin.sdk.model.api.MediaType.UNKNOWN, userData = local?.userData),
) {
	override val isUnavailable = !available
	override val isPlayed = played
	private val minutesLeft = local?.let { episodeMinutesLeft(it) }
	override fun getCardName(context: Context) = if (next) "S$season E${episode.number} · ${episode.name}" else "${episode.number}. ${episode.name}"
	override fun getSubText(context: Context) = listOfNotNull(episode.airDate, when {
		isPlayed -> "Watched"
		minutesLeft != null -> "In progress · $minutesLeft min left"
		!episode.isReleased() -> "Upcoming"
		!isUnavailable -> "Ready to play"
		else -> "Not downloaded"
	}).joinToString(" · ")
	override fun getImage(imageType: RowImageType) = seriesImage(itemId!!, episode.stillUrl ?: series.backdropUrl ?: series.posterUrl, 16f / 9f)
}
private fun seriesImage(id: UUID, url: String?, ratio: Float) = url?.let { JellyfinImage(id, JellyfinImageSource.ITEM, ImageType.PRIMARY, "", null, ratio, null, externalUrl = it) }

/** The series page's continue episode: the most recently played episode watched part way, or null when none is. */
internal fun continueEpisode(episodes: List<BaseItemDto>): BaseItemDto? = episodes
	.filter { it.parentIndexNumber != null && it.indexNumber != null && episodeMinutesLeft(it) != null }
	.sortedByDescending { it.userData?.lastPlayedDate }
	.firstOrNull()

/** The series button's label for the continue episode. */
internal fun resumeLabel(item: BaseItemDto) = "Resume S${item.parentIndexNumber}E${item.indexNumber} · ${episodeMinutesLeft(item)} min left"

/** Minutes left of an episode watched part way, or null when it is not in progress. */
internal fun episodeMinutesLeft(item: BaseItemDto): Long? {
	val position = item.userData?.playbackPositionTicks?.takeIf { it > 0 && item.userData?.played != true } ?: return null
	val runtime = item.runTimeTicks?.takeIf { it > position } ?: return null
	return ((runtime - position) / 600_000_000L).coerceAtLeast(1)
}

/** Never let later queued episodes replace the episode the viewer is continuing. */
internal fun episodePlayback(target: Pair<Int, Int>?, sources: List<WatchSource>): WatchSource? =
	target?.let { (season, episode) -> sources.firstOrNull { it.season == season && it.episode == episode } }
