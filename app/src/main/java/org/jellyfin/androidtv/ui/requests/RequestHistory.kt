package org.jellyfin.androidtv.ui.requests

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.UpdateUserItemDataDto
import org.koin.compose.koinInject
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

@Serializable
internal data class WatchCheckpoint(
	val source: WatchSource,
	val positionMs: Long,
	val durationMs: Long,
	val updatedMs: Long,
	val finished: Boolean,
)

@Composable
internal fun SyncRequestHistory(owner: LifecycleOwner) {
	val sessions = koinInject<SessionRepository>()
	val api = koinInject<ApiClient>()
	val session by sessions.currentSession.collectAsState()
	val context = LocalContext.current.applicationContext
	val current = session ?: return

	LaunchedEffect(current.serverId, current.userId) {
		val prefs = RequestPreferences(context, "${current.serverId}/${current.userId}")
		val library = RequestLibrary(api)
		owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
			while (true) {
				for ((key, serialized) in prefs.entries("checkpoint/")) {
					try {
						val checkpoint = bridgeJson.decodeFromString<WatchCheckpoint>(serialized)
						val item = library.find(checkpoint.source) ?: continue
						if (sessions.currentSession.value != current) return@repeatOnLifecycle
						val latest = api.itemsApi.getItemUserData(itemId = item.id, userId = current.userId).content
						val updated = LocalDateTime.ofInstant(Instant.ofEpochMilli(checkpoint.updatedMs), ZoneOffset.UTC)
						if (latest.lastPlayedDate?.isAfter(updated) != true && prefs.read(key) == serialized &&
							sessions.currentSession.value == current
						) {
							val ticks = checkpoint.positionMs * 10_000
							val duration = item.runTimeTicks ?: (checkpoint.durationMs * 10_000)
							val percentage = if (duration > 0) (ticks * 100.0 / duration).coerceAtMost(100.0) else 0.0
							val finished = checkpoint.finished || percentage >= 90
							api.itemsApi.updateItemUserData(
								itemId = item.id,
								userId = current.userId,
								data = UpdateUserItemDataDto(
									played = latest.played || finished,
									playbackPositionTicks = if (finished) 0 else ticks,
									playedPercentage = if (finished) 100.0 else percentage,
									lastPlayedDate = updated,
									isFavorite = latest.isFavorite,
									playCount = latest.playCount,
									rating = latest.rating,
									unplayedItemCount = latest.unplayedItemCount,
									key = latest.key,
								),
							)
						}
						if (prefs.read(key) == serialized) prefs.write(key, null)
					} catch (e: CancellationException) {
						throw e
					} catch (_: Exception) {
						// Keep the checkpoint for the next library scan or network reconnect.
					}
				}
				delay(20_000)
			}
		}
	}
}
