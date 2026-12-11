package org.jellyfin.androidtv.ui.requests

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import java.util.UUID

internal const val ARCHIVED_MOVIE_TAG = "SwiftfinArchived"
fun BaseItemDto.isArchivedMedia() = tags.orEmpty().contains(ARCHIVED_MOVIE_TAG) || path?.endsWith(".strm", ignoreCase = true) == true
fun BaseItemDto.isArchivedMovie() = type == BaseItemKind.MOVIE && tags.orEmpty().contains(ARCHIVED_MOVIE_TAG)

@Serializable
internal data class MovieCleanupResult(val deletedFiles: Int, val freedBytes: Long, val archived: Boolean)

class MovieCleanupClient(
	private val context: Context,
	private val api: ApiClient,
	private val sessions: SessionRepository,
) {
	private fun preferences(): RequestPreferences {
		val session = sessions.currentSession.value ?: throw BridgeFailure("Sign in to Jellyfin first.")
		return RequestPreferences(context, "${session.serverId}/${session.userId}")
	}

	fun isArchived(id: UUID) = preferences().read("archived/$id") == "true"

	suspend fun archiveWatchedMovie(id: UUID): Boolean = archiveWatchedMedia(id, moviesOnly = true)

	suspend fun archiveWatchedMedia(id: UUID, moviesOnly: Boolean = false): Boolean {
		val item = api.userLibraryApi.getItem(id).content
		if (item.type !in (if (moviesOnly) listOf(BaseItemKind.MOVIE) else listOf(BaseItemKind.MOVIE, BaseItemKind.EPISODE)) || item.userData?.played != true) return false
		val session = sessions.currentSession.value ?: throw BridgeFailure("Sign in to Jellyfin first.")
		val prefs = preferences()
		val bridge = BridgeClient(prefs.connection() ?: throw BridgeFailure("Connect the download bridge in Requests settings before deleting movie files."))
		val result = bridge.post<MovieCleanupResult>(if (item.type == BaseItemKind.EPISODE) "episodes/archive" else "movies/archive", buildJsonObject {
			put("item_id", id.toString())
			put("jellyfin_token", session.accessToken)
		})
		if (result.archived) prefs.write("archived/$id", "true")
		return result.deletedFiles > 0
	}

	internal suspend fun watchedMovies(): List<BaseItemDto> = RequestLibrary(api).index().filter {
		it.type == BaseItemKind.MOVIE && it.userData?.played == true &&
			it.path?.endsWith(".strm", ignoreCase = true) != true
	}
}
