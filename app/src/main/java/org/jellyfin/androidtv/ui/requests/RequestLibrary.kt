package org.jellyfin.androidtv.ui.requests

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import org.jellyfin.sdk.api.client.extensions.mediaSegmentsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.PersonKind
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.LocationType
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.jellyfin.sdk.model.api.SortOrder

internal class RequestLibrary(private val api: ApiClient) {
	private suspend fun titleFor(item: BaseItemDto): BaseItemDto {
		if (item.type != BaseItemKind.EPISODE && item.type != BaseItemKind.SEASON) return item
		val seriesId = item.seriesId ?: throw BridgeFailure("This episode has no matching series.")
		return api.userLibraryApi.getItem(seriesId).content
	}

	suspend fun catalogTitle(id: UUID): CatalogTitle {
		val item = titleFor(api.userLibraryApi.getItem(id).content)
		val tmdb = item.provider("Tmdb")?.toIntOrNull()
			?: throw BridgeFailure("This library title has no TMDB identity.")
		return CatalogTitle(tmdb, item.catalogKind(), item.name ?: "Untitled", item.productionYear, imdbId = item.provider("Imdb"))
	}

	suspend fun subtitleIdentity(id: UUID): WatchSource {
		val item = api.userLibraryApi.getItem(id).content
		val title = titleFor(item)
		val tmdb = title.provider("Tmdb")?.toIntOrNull()
		val imdb = title.provider("Imdb")
		if (tmdb == null && imdb == null) throw BridgeFailure("This item has no TMDB or IMDb identity.")
		return WatchSource("", item.name ?: "Untitled", title.catalogKind(), tmdb, imdb,
			season = item.parentIndexNumber, episode = item.indexNumber)
	}

	suspend fun uploadSubtitle(id: UUID, file: SubtitleFile, choice: SubtitleChoice) = uploadBridgeSubtitle(api, id, file, choice)

	suspend fun find(source: WatchSource): BaseItemDto? {
		if (source.kind == null || (source.imdbId == null && source.tmdbId == null)) return null
		val title = index().singleOrNull { item ->
			item.catalogKind() == source.kind &&
				((source.imdbId != null && item.provider("Imdb").equals(source.imdbId, ignoreCase = true)) ||
					(source.tmdbId != null && item.provider("Tmdb")?.toIntOrNull() == source.tmdbId))
		} ?: return null
		if (source.kind != "series") return title.takeUnless { it.isArchivedMovie() }
		val season = source.season ?: return null
		val episode = source.episode ?: return null
		return api.tvShowsApi.getEpisodes(seriesId = title.id, season = season, isMissing = false)
			.content.items.singleOrNull { it.parentIndexNumber == season && it.indexNumber == episode }?.takeUnless { it.isArchivedMedia() }
	}

	suspend fun intro(item: BaseItemDto): LongRange? = api.mediaSegmentsApi
		.getItemSegments(item.id, includeSegmentTypes = listOf(MediaSegmentType.INTRO))
		.content.items.firstOrNull { it.startTicks >= 0 && it.endTicks > it.startTicks }
		?.let { (it.startTicks / 10_000)..<(it.endTicks / 10_000) }

	suspend fun recentSeries(index: List<BaseItemDto>): List<BaseItemDto> {
		val episodes = api.itemsApi.getItems(
			includeItemTypes = listOf(BaseItemKind.EPISODE),
			recursive = true,
			enableUserData = true,
			isPlayed = true,
			sortBy = listOf(ItemSortBy.DATE_PLAYED),
			sortOrder = listOf(SortOrder.DESCENDING),
			limit = 40,
		).content.items
		val byId = index.associateBy { it.id }
		return episodes.mapNotNull { it.seriesId?.let(byId::get) }.distinctBy { it.id }
	}

	suspend fun directorStatistics(): List<DirectorLibraryStats> = index().directorStats()

	suspend fun directors(): List<BaseItemDto> = DirectorSort.MOST_WATCHED.apply(directorStatistics()).map { it.person }

	suspend fun personTmdb(id: UUID): Int = api.userLibraryApi.getItem(id).content.provider("Tmdb")?.toIntOrNull()
		?: throw BridgeFailure("This director has no TMDB identity.")

	suspend fun seriesEpisodes(id: UUID): List<BaseItemDto> = api.tvShowsApi.getEpisodes(
		seriesId = id, isMissing = false, enableUserData = true, fields = listOf(ItemFields.PATH, ItemFields.TAGS),
	).content.items.sortedWith(compareBy({ it.parentIndexNumber ?: 0 }, { it.indexNumber ?: 0 }))

	/**
	 * The video queue for playing a library episode: that episode, then the following ones for autoplay
	 * (as upstream's details page builds it), fetched with media sources so the player can pick streams.
	 */
	suspend fun episodePlaybackQueue(episode: BaseItemDto, queueNext: Boolean): List<BaseItemDto> {
		val seriesId = episode.seriesId ?: return episodeQueue(episode.id, listOf(api.userLibraryApi.getItem(episode.id).content), false)
		val items = api.tvShowsApi.getEpisodes(
			seriesId = seriesId, startItemId = episode.id, isMissing = false, enableUserData = true,
			limit = if (queueNext) EPISODE_QUEUE_LIMIT else 1, fields = ItemRepository.itemFields,
		).content.items
		return episodeQueue(episode.id, items, queueNext)
	}

	private var cachedIndex: Pair<Long, List<BaseItemDto>>? = null

	suspend fun index(): List<BaseItemDto> {
		cachedIndex?.let { (time, index) -> if (System.nanoTime() - time < 15_000_000_000L) return index }
		val result = mutableListOf<BaseItemDto>()
		var offset = 0
		do {
			val page = api.itemsApi.getItems(
				includeItemTypes = listOf(BaseItemKind.MOVIE, BaseItemKind.SERIES),
				fields = listOf(ItemFields.PROVIDER_IDS, ItemFields.GENRES, ItemFields.PEOPLE, ItemFields.PATH, ItemFields.TAGS),
				recursive = true,
				enableUserData = true,
				sortBy = listOf(ItemSortBy.DATE_CREATED),
				sortOrder = listOf(SortOrder.DESCENDING),
				startIndex = offset,
				limit = 250,
			).content
			if (page.items.isEmpty()) break
			result += page.items
			offset += page.items.size
		} while (offset < page.totalRecordCount)
		cachedIndex = System.nanoTime() to result
		return result
	}
}

internal fun BaseItemDto.provider(provider: String) =
	providerIds?.entries?.firstOrNull { it.key.equals(provider, ignoreCase = true) }?.value

private const val EPISODE_QUEUE_LIMIT = 150

/**
 * Queue from [start] onward. Every item needs its media sources: the player reads them before it asks the server
 * for playback info, and an episode without them crashed the second playback of a session. The queue stops at the
 * first episode that cannot play here (archived to a placeholder, missing), so autoplay never lands on it.
 */
internal fun episodeQueue(start: UUID, episodes: List<BaseItemDto>, queueNext: Boolean): List<BaseItemDto> =
	episodes.dropWhile { it.id != start }
		.takeWhile { !it.mediaSources.isNullOrEmpty() && !it.isArchivedMedia() && it.isPlaceHolder != true && it.locationType != LocationType.VIRTUAL }
		.let { if (queueNext) it else it.take(1) }

/**
 * Where playback of [item] starts, in milliseconds: its saved position less the resume [preroll], never before 0.
 * Null when it was never started, so the player starts at the beginning as before.
 */
internal fun resumeStartMs(item: BaseItemDto, preroll: Duration): Int? {
	val ticks = item.userData?.playbackPositionTicks?.takeIf { it > 0 } ?: return null
	val position = (ticks / TICKS_PER_MS).milliseconds - preroll
	return position.inWholeMilliseconds.coerceAtLeast(0).toInt()
}

private const val TICKS_PER_MS = 10_000L

internal fun BaseItemDto.catalogKind() = if (type == BaseItemKind.SERIES) "series" else "movie"

internal fun List<BaseItemDto>.owned(title: CatalogTitle): BaseItemDto? {
	val candidates = filter { item ->
		item.catalogKind() == title.kind && (
			item.provider("Tmdb")?.toIntOrNull() == title.tmdbId ||
				(title.imdbId != null && item.provider("Imdb").equals(title.imdbId, ignoreCase = true))
			)
	}
	return candidates.singleOrNull()
}

internal fun discoveryBody(
	kind: String,
	genre: String,
	hideWatched: Boolean,
	library: List<BaseItemDto>,
	activeSeries: List<BaseItemDto>,
	manual: List<CatalogTitle>,
	hidden: Set<String>,
) = buildJsonObject {
	val favorites = library.filter { it.userData?.isFavorite == true }
	val watched = library.filter { it.userData?.played == true }.sortedByDescending { it.userData?.lastPlayedDate }
	val seeds = manual.map { it.identity to buildJsonObject {
		put("kind", it.kind)
		put("tmdb_id", it.tmdbId)
		put("title", it.title.take(80))
		put("favorite", true)
	} } + (favorites + activeSeries + watched).mapNotNull { item ->
		val id = item.provider("Tmdb")?.toIntOrNull() ?: return@mapNotNull null
		val type = item.catalogKind()
		"$type:$id" to buildJsonObject {
			put("kind", type)
			put("tmdb_id", id)
			put("title", item.name.orEmpty().take(80))
			put("favorite", item.userData?.isFavorite == true)
		}
	}
	val diverse = listOfNotNull(seeds.firstOrNull { it.first.startsWith("movie:") }, seeds.firstOrNull { it.first.startsWith("series:") })
	put("kind", kind)
	put("genre", genre)
	put("hide_watched", hideWatched)
	put("seeds", JsonArray((diverse + seeds).distinctBy { it.first }.take(8).map { it.second }))
	put("watched", JsonArray(watched.mapNotNull { item ->
		item.provider("Tmdb")?.toIntOrNull()?.let { JsonPrimitive("${item.catalogKind()}:$it") }
	}.take(100)))
	put("hidden", JsonArray(hidden.take(100).map(::JsonPrimitive)))
	val genres = (favorites + activeSeries + watched.take(40)).flatMap { it.genres.orEmpty() }.groupingBy { it }.eachCount()
	put("preferred_genres", JsonArray(genres.entries.sortedByDescending { it.value }.take(12).map { JsonPrimitive(it.key) }))
}

internal enum class LibrarySort(val label: String) {
	RECENT("Recently added"), NAME("Title A–Z"), YEAR("Release year"), RATING("Rating"), UNWATCHED("Unwatched first");

	fun apply(items: List<BaseItemDto>): List<BaseItemDto> = when (this) {
		RECENT -> items.sortedByDescending { it.dateCreated }
		NAME -> items.sortedBy { it.name.orEmpty().lowercase() }
		YEAR -> items.sortedByDescending { it.productionYear }
		RATING -> items.sortedByDescending { it.communityRating }
		UNWATCHED -> items.sortedBy { it.userData?.played == true }
	}
}
