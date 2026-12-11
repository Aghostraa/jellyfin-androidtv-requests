package org.jellyfin.androidtv.ui.requests

import kotlinx.serialization.Serializable

@Serializable
internal data class CatalogTitle(
	val tmdbId: Int,
	val kind: String,
	val title: String,
	val year: Int? = null,
	val overview: String = "",
	val posterUrl: String? = null,
	val backdropUrl: String? = null,
	val rating: Double = 0.0,
	val voteCount: Int = 0,
	val imdbId: String? = null,
	val genres: List<String> = emptyList(),
	val people: List<Person> = emptyList(),
	val recommendations: List<CatalogTitle> = emptyList(),
	val externalRatings: Ratings? = null,
	val runtimeMinutes: Int? = null,
	val releaseDate: String? = null,
	val tagline: String = "",
	val seasonCards: List<CatalogSeason> = emptyList(),
) {
	val identity get() = "$kind:$tmdbId"
}

@Serializable internal data class Ratings(val rottenTomatoes: Int? = null)
@Serializable internal data class Person(val tmdbId: Int, val name: String, val role: String, val profileUrl: String? = null)
@Serializable internal data class Filmography(val name: String, val items: List<CatalogTitle>, val role: String? = null)
@Serializable internal data class Category(val id: String, val name: String)
@Serializable internal data class Shelf(val id: String, val title: String, val items: List<CatalogTitle>)
@Serializable internal data class Discovery(val rows: List<Shelf>, val categories: List<Category> = emptyList(), val warnings: List<String> = emptyList())
@Serializable internal data class CatalogSearch(val items: List<CatalogTitle>, val people: List<Person> = emptyList(), val page: Int, val totalPages: Int)
@Serializable internal data class Health(val ready: Boolean, val catalogReady: Boolean = false)
@Serializable internal data class FileOption(val id: String, val resolution: Int, val encoding: String, val sizeBytes: Long)
@Serializable internal data class Offer(
	val offerId: String,
	val item: RequestItem,
	val options: List<FileOption>,
	val season: Int,
	val episode: Int,
	val requiresMatchConfirmation: Boolean = false,
)

@Serializable internal data class RequestItem(
	val id: String,
	val title: String,
	val year: Int? = null,
	val kind: String? = null,
	val state: String? = null,
	val error: String? = null,
	val tmdbId: Int? = null,
	val episodes: List<EpisodeStatus> = emptyList(),
	val downloadedAt: Double? = null,
	val requestedAt: Double? = null,
)

@Serializable internal data class EpisodeStatus(val season: Int, val episode: Int, val status: String)

@Serializable internal data class Transfer(
	val id: Int,
	val name: String,
	val status: String,
	val title: String? = null,
	val imdbId: String? = null,
	val kind: String? = null,
	val season: Int? = null,
	val episode: Int? = null,
	val createdAt: Double? = null,
	val downloadedBytes: Long = 0,
	val bufferedBytes: Long? = null,
	val totalBytes: Long = 0,
	val minimumWatchPercent: Int? = null,
	val canWatch: Boolean = false,
	val playbackId: String? = null,
	val appRequestId: String? = null,
) {
	val displayTitle get() = title ?: name
	val episodeLabel get() = if (season != null && episode != null) "S${season} E${episode}" else null
}

@Serializable internal data class DownloadQueue(val items: List<RequestItem>, val transfers: List<Transfer>)
@Serializable internal data class Receipt(val accepted: Boolean)
@Serializable internal data class DownloadStatus(
	val state: String,
	val error: String? = null,
	val canWatch: Boolean = false,
	val playbackId: String? = null,
	val item: RequestItem? = null,
	val transfer: Transfer? = null,
	val season: Int? = null,
	val episode: Int? = null,
	val minimumWatchPercent: Int? = null,
	val bufferedBytes: Long? = null,
	val totalBytes: Long? = null,
)
@Serializable internal data class Ticket(val path: String)
@Serializable internal data class SubtitleResults(val items: List<SubtitleChoice>)
@Serializable internal data class SubtitleChoice(val id: String, val name: String? = null, val release: String? = null, val language: String, val hearingImpaired: Boolean = false)
@Serializable internal data class SubtitleFile(val text: String, val language: String)

@Serializable internal data class CatalogSeason(val number: Int, val name: String, val overview: String = "", val airDate: String? = null, val episodeCount: Int = 0, val posterUrl: String? = null)
@Serializable internal data class CatalogEpisode(val number: Int, val name: String, val overview: String = "", val airDate: String? = null, val runtimeMinutes: Int? = null, val stillUrl: String? = null)
@Serializable internal data class CatalogSeasonDetails(val season: CatalogSeason, val episodes: List<CatalogEpisode>)
