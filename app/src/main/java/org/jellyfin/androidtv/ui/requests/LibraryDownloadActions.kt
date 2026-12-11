package org.jellyfin.androidtv.ui.requests

import android.app.AlertDialog
import android.widget.Toast
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.ui.itemdetail.FullDetailsFragment
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.koin.android.ext.android.inject
import java.util.UUID

/** Native detail actions share the same idempotent requests and buffer-aware playback as Requests. */
fun FullDetailsFragment.downloadLibraryItem(item: BaseItemDto, nextSeason: Boolean) {
	val navigation by inject<NavigationRepository>()
	val cleanup by inject<MovieCleanupClient>()
	val api by inject<ApiClient>()
	val sessions by inject<SessionRepository>()
	lifecycleScope.launch {
		try {
			val session = sessions.currentSession.value ?: return@launch
			val prefs = RequestPreferences(requireContext(), "${session.serverId}/${session.userId}")
			if (prefs.read("pending") != null) throw BridgeFailure("Recover the pending request in Downloads first.")
			val client = BridgeClient(prefs.connection() ?: throw BridgeFailure("Connect the download bridge in Requests settings."))
			val library = RequestLibrary(api)
			if (item.type == BaseItemKind.MOVIE) {
				val title = library.catalogTitle(item.id)
				if (item.isArchivedMovie() || cleanup.isArchived(item.id)) {
					startMovieDownload(title, prefs, client, navigation, watch = true)
					prefs.write("archived/${item.id}", null)
				} else chooseCatalogFile(title, watch = false)
			} else startSeriesDownload(item, nextSeason, library, prefs, client, navigation)
		} catch (error: CancellationException) { throw error
		} catch (error: Exception) {
			Toast.makeText(requireContext(), error.message ?: "Download unavailable", Toast.LENGTH_LONG).show()
		}
	}
}

internal suspend fun startMovieDownload(title: CatalogTitle, prefs: RequestPreferences, client: BridgeClient, navigation: NavigationRepository, watch: Boolean) {
	if (prefs.read("pending") != null) throw BridgeFailure("Recover the pending request in Downloads first.")
	val offer = client.post<Offer>("catalog/availability", title.body())
	if (offer.requiresMatchConfirmation) throw BridgeFailure("The source year differs. Open Requests to choose the matching file.")
	val file = offer.options.maxWithOrNull(compareBy<FileOption> { it.resolution }.thenBy { it.sizeBytes })
		?: throw BridgeFailure("No available files for this movie.")
	val id = UUID.randomUUID().toString()
	val payload = buildJsonObject {
		put("request_id", id); put("offer_id", offer.offerId); put("quality_id", file.id); put("intent", if (watch) "watch" else "later")
	}
	prefs.write("title/$id", bridgeJson.encodeToString(title))
	prefs.savePending(payload)
	submitSaved(client, prefs, payload)
	navigation.navigate(Destinations.requests("downloads", if (watch) "$id:watch" else id))
}

internal suspend fun startSeriesDownload(
	item: BaseItemDto,
	nextSeason: Boolean,
	library: RequestLibrary,
	prefs: RequestPreferences,
	client: BridgeClient,
	navigation: NavigationRepository,
) {
	if (prefs.read("pending") != null) throw BridgeFailure("Recover the pending request in Downloads first.")
	val title = library.catalogTitle(item.id)
	val episodes = library.seriesEpisodes(item.seriesId ?: item.id)
	val (targetSeason, targetEpisode) = continuationTarget(item, episodes, nextSeason)
	val existing = episodes.firstOrNull { it.parentIndexNumber == targetSeason && it.indexNumber == targetEpisode }
	if (existing != null && !nextSeason) {
		navigation.navigate(Destinations.itemDetails(existing.id))
		return
	}
	val offer = client.post<Offer>("catalog/availability", buildJsonObject {
		title.body().forEach { (key, value) -> put(key, value) }
		put("season", targetSeason); put("episode", targetEpisode)
	})
	if (offer.requiresMatchConfirmation) throw BridgeFailure("The source year differs. Open Requests to choose the matching file.")
	val file = offer.options.maxWithOrNull(compareBy<FileOption> { it.resolution }.thenBy { it.sizeBytes })
		?: throw BridgeFailure("No available files for the next episode.")
	val id = UUID.randomUUID().toString()
	val payload = buildJsonObject {
		put("request_id", id); put("offer_id", offer.offerId); put("quality_id", file.id); put("intent", "watch")
	}
	prefs.write("title/$id", bridgeJson.encodeToString(title))
	prefs.savePending(payload)
	submitSaved(client, prefs, payload)
	navigation.navigate(Destinations.requests("downloads", "$id:watch"))
}

internal fun continuationTarget(item: BaseItemDto, episodes: List<BaseItemDto>, nextSeason: Boolean): Pair<Int, Int> {
	val watched = episodes.filter { it.userData?.played == true && (it.parentIndexNumber ?: 0) > 0 }
		.maxWithOrNull(compareBy<BaseItemDto> { it.parentIndexNumber }.thenBy { it.indexNumber })
	val season = item.parentIndexNumber ?: watched?.parentIndexNumber
		?: episodes.mapNotNull { it.parentIndexNumber }.filter { it > 0 }.minOrNull() ?: 1
	val last = if (item.type == BaseItemKind.EPISODE) item.indexNumber ?: 0
		else watched?.takeIf { it.parentIndexNumber == season }?.indexNumber ?: 0
	return if (nextSeason) season + 1 to 1 else season to last + 1
}

fun FullDetailsFragment.deletePreviousSeason(item: BaseItemDto) {
	val api by inject<ApiClient>()
	lifecycleScope.launch {
		try {
			val library = RequestLibrary(api)
			val series = item.seriesId ?: item.id
			val watched = library.seriesEpisodes(series).lastOrNull { it.userData?.played == true }
			val previous = (item.parentIndexNumber ?: watched?.parentIndexNumber ?: 1) - 1
			val season = api.tvShowsApi.getSeasons(seriesId = series).content.items.singleOrNull { it.indexNumber == previous && previous > 0 }
				?: throw BridgeFailure("No previous season in your library.")
			AlertDialog.Builder(requireContext()).setTitle("Delete season $previous?")
				.setMessage("Delete ${season.name} and its episodes from the server?")
				.setNegativeButton("Cancel", null).setPositiveButton("Delete") { _, _ ->
					lifecycleScope.launch {
						try {
							api.libraryApi.deleteItem(season.id)
							Toast.makeText(requireContext(), "Season $previous deleted", Toast.LENGTH_LONG).show()
						} catch (error: CancellationException) { throw error
						} catch (error: Exception) { Toast.makeText(requireContext(), error.message, Toast.LENGTH_LONG).show() }
					}
				}.show()
		} catch (error: CancellationException) { throw error
		} catch (error: Exception) { Toast.makeText(requireContext(), error.message, Toast.LENGTH_LONG).show() }
	}
}
