package org.jellyfin.androidtv.data.repository

import android.widget.Toast
import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import org.jellyfin.androidtv.ui.requests.MovieCleanupClient
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.playStateApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.UUID
import org.jellyfin.sdk.model.api.UserItemDataDto
import java.time.Instant

interface ItemMutationRepository {
	suspend fun setFavorite(item: UUID, favorite: Boolean): UserItemDataDto
	suspend fun setPlayed(item: UUID, played: Boolean): UserItemDataDto
}

class ItemMutationRepositoryImpl(
	private val api: ApiClient,
	private val dataRefreshService: DataRefreshService,
	private val movieCleanup: MovieCleanupClient,
	private val context: Context,
) : ItemMutationRepository {
	override suspend fun setFavorite(item: UUID, favorite: Boolean): UserItemDataDto {
		val response by when {
			favorite -> withContext(Dispatchers.IO) { api.userLibraryApi.markFavoriteItem(itemId = item) }
			else -> withContext(Dispatchers.IO) { api.userLibraryApi.unmarkFavoriteItem(itemId = item) }
		}

		dataRefreshService.lastFavoriteUpdate = Instant.now()
		return response
	}

	override suspend fun setPlayed(item: UUID, played: Boolean): UserItemDataDto {
		val response by when {
			played -> withContext(Dispatchers.IO) { api.playStateApi.markPlayedItem(itemId = item) }
			else -> withContext(Dispatchers.IO) { api.playStateApi.markUnplayedItem(itemId = item) }
		}

		if (played) {
			try {
				if (movieCleanup.archiveWatchedMedia(item)) {
					dataRefreshService.lastMoviePlayback = Instant.now()
					withContext(Dispatchers.Main) { Toast.makeText(context, "Watched file deleted · thumbnail kept · Download & rewatch is available", Toast.LENGTH_LONG).show() }
				}
			} catch (error: CancellationException) { throw error
			} catch (error: Exception) {
				withContext(Dispatchers.Main) { Toast.makeText(context, "Marked watched. File cleanup failed: ${error.message}", Toast.LENGTH_LONG).show() }
			}
		}

		return response
	}
}
