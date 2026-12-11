package org.jellyfin.androidtv.ui.requests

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
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.koin.android.ext.android.inject
import java.time.LocalDate
import java.util.UUID
import org.jellyfin.androidtv.constant.ImageType as RowImageType

/** Catalog movies use Jellyfin's actual detail row, poster rows, button strip, and backdrop service. */
class CatalogDetailsFragment : Fragment() {
	private val api by inject<ApiClient>()
	private val sessions by inject<SessionRepository>()
	private val navigation by inject<NavigationRepository>()
	private val backgrounds by inject<BackgroundService>()
	private val markdown by inject<MarkdownRenderer>()
	private val playback by inject<PlaybackLauncher>()
	private lateinit var rows: RowsSupportFragment
	private lateinit var presenter: MyDetailsOverviewRowPresenter
	private lateinit var adapter: MutableObjectAdapter<Row>
	private lateinit var download: TextUnderButton
	private lateinit var watch: TextUnderButton
	private var title: CatalogTitle? = null
	private var bridge: BridgeClient? = null
	private var prefs: RequestPreferences? = null
	private var watchSource: WatchSource? = null
	private var ownedItem: BaseItemDto? = null
	private var activeRequest: String? = null
	private var busy = false
	private var firstRender = true

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?) =
		FragmentFullDetailsBinding.inflate(inflater, container, false).root

	override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
		super.onViewCreated(view, savedInstanceState)
		rows = RowsSupportFragment()
		childFragmentManager.beginTransaction().replace(R.id.rowsFragment, rows).commitNow()
		presenter = MyDetailsOverviewRowPresenter(markdown)
		val selectors = ClassPresenterSelector().apply {
			addClassPresenter(MyDetailsOverviewRow::class.java, presenter)
			addClassPresenter(ListRow::class.java, CustomListRowPresenter(10.dp(requireContext())))
		}
		adapter = MutableObjectAdapter(selectors)
		rows.adapter = adapter
		rows.setOnItemViewClickedListener { _, item, _, _ ->
			when (item) {
				is CatalogPersonRow -> navigation.navigate(Destinations.requests("person", if (item.person.role == "Director") "${item.person.tmdbId}:director" else item.person.tmdbId.toString()))
				is CatalogMovieRow -> openRelated(item.catalog)
			}
		}
		val library = RequestLibrary(api)
		viewLifecycleOwner.lifecycleScope.launch {
			try {
				val session = sessions.currentSession.value ?: throw BridgeFailure("Sign in to Jellyfin first.")
				prefs = RequestPreferences(requireContext(), "${session.serverId}/${session.userId}")
				bridge = prefs?.connection()?.let(::BridgeClient)
				val seed = arguments?.getString("data")?.let { bridgeJson.decodeFromString<CatalogTitle>(it) }
					?: library.catalogTitle(UUID.fromString(requireArguments().getString("libraryId")))
				render(seed)
				bridge?.let { client -> render(client.post("catalog/detail", seed.body())) }
			} catch (error: CancellationException) { throw error
			} catch (error: Exception) { showError(error) }
		}
		viewLifecycleOwner.lifecycleScope.launch {
			viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
				while (true) {
					try { updateAvailability(library) }
					catch (error: CancellationException) { throw error }
					catch (_: Exception) { presenter.viewHolder?.setInfoValue1("Download status unavailable") }
					delay(4_000)
				}
			}
		}
	}

	override fun onResume() {
		super.onResume()
		title?.let { backgrounds.setCatalogBackdrop(it.backdropUrl) }
	}

	private fun render(value: CatalogTitle) {
		title = value
		backgrounds.setCatalogBackdrop(value.backdropUrl)
		val row = MyDetailsOverviewRow(catalogItem(value), imageDrawable = value.posterUrl, summary = value.overview,
			infoItem1 = InfoItem("Availability", "Checking…"),
			infoItem2 = value.runtimeMinutes?.let { InfoItem(getString(R.string.lbl_runs), getString(R.string.runtime_minutes, it)) } ?: InfoItem())
		download = button(R.drawable.ic_download, "Download") { choose(false) }
		watch = button(R.drawable.ic_play, "Download & watch") {
			val source = watchSource
			val local = ownedItem
			when {
				source != null -> navigation.navigate(Destinations.requests("player", bridgeJson.encodeToString(source)))
				local != null -> playback.launch(requireContext(), listOf(local))
				activeRequest != null -> navigation.navigate(Destinations.requests("downloads", "$activeRequest:watch"))
				else -> choose(true)
			}
		}
		row.addAction(download)
		row.addAction(watch)
		row.addAction(button(R.drawable.ic_heart, "More like this") {
			val preferences = prefs ?: return@button
			val liked = preferences.read("liked")?.let { bridgeJson.decodeFromString<List<CatalogTitle>>(it) }.orEmpty()
			preferences.write("liked", bridgeJson.encodeToString((listOf(value) + liked).distinctBy { it.identity }.take(8)))
			Toast.makeText(requireContext(), "Added to your taste preferences", Toast.LENGTH_SHORT).show()
		})
		lateinit var hide: TextUnderButton
		val isHidden = prefs?.read("hidden")?.let { bridgeJson.decodeFromString<Set<String>>(it).contains(value.identity) } == true
		hide = button(R.drawable.ic_delete, if (isHidden) "Show in recommendations" else "Not for me") {
			val preferences = prefs ?: return@button
			val hidden = preferences.read("hidden")?.let { bridgeJson.decodeFromString<Set<String>>(it) }.orEmpty()
			val restore = value.identity in hidden
			preferences.write("hidden", bridgeJson.encodeToString(if (restore) hidden - value.identity else (hidden + value.identity).take(100).toSet()))
			if (!restore) {
				val liked = preferences.read("liked")?.let { bridgeJson.decodeFromString<List<CatalogTitle>>(it) }.orEmpty()
				preferences.write("liked", bridgeJson.encodeToString(liked.filterNot { it.identity == value.identity }))
			}
			hide.setLabel(if (restore) "Not for me" else "Show in recommendations")
			Toast.makeText(requireContext(), if (restore) "Restored to recommendations" else "Hidden from personalized recommendations", Toast.LENGTH_SHORT).show()
		}
		row.addAction(hide)
		row.addAction(button(R.drawable.ic_download, "Downloads") { navigation.navigate(Destinations.requests("downloads")) })
		adapter.clear()
		adapter.add(row)
		if (value.people.isNotEmpty()) {
			val people = MutableObjectAdapter<Any>(CardPresenter(true, 120))
			value.people.sortedBy { it.role != "Director" }.forEach { people.add(CatalogPersonRow(it)) }
			adapter.add(ListRow(HeaderItem("Directors and cast"), people))
		}
		if (value.recommendations.isNotEmpty()) {
			val movies = MutableObjectAdapter<Any>(CardPresenter(true, 140))
			value.recommendations.forEach { movies.add(CatalogMovieRow(it)) }
			adapter.add(ListRow(HeaderItem("Related titles"), movies))
		}
		if (firstRender) {
			firstRender = false
			view?.post { download.requestFocus() }
		}
	}

	private fun button(icon: Int, label: String, action: () -> Unit) =
		TextUnderButton.create(requireContext(), icon, 40.dp(requireContext()), 2, label) { action() }

	private fun choose(forWatch: Boolean) {
		if (busy) return
		val movie = title ?: return
		viewLifecycleOwner.lifecycleScope.launch {
			busy = true
			download.isEnabled = false
			try { chooseCatalogFile(movie, forWatch) }
			catch (error: CancellationException) { throw error }
			catch (error: Exception) { showError(error) }
			finally { busy = false; download.isEnabled = true }
		}
	}

	private suspend fun updateAvailability(library: RequestLibrary) {
		val movie = title ?: return
		val local = library.index().owned(movie)?.takeUnless { it.isArchivedMovie() }
		ownedItem = local
		if (local != null) {
			watchSource = null
			watch.setLabel("Play")
			presenter.viewHolder?.setInfoValue1("Ready to play · in your library")
			return
		}
		val client = bridge
		if (client == null) { presenter.viewHolder?.setInfoValue1("Connect the download bridge"); return }
		val preferences = prefs ?: return
		val saved = preferences.read("latest-request")?.takeIf { id ->
			preferences.read("title/$id")?.let { bridgeJson.decodeFromString<CatalogTitle>(it).identity == movie.identity } == true
		}
		val status = saved?.let { client.post<DownloadStatus>("download/session", buildJsonObject { put("request_id", it) }) }
		val transfer = client.get<DownloadQueue>("downloads").transfers.firstOrNull { it.kind == movie.kind && movie.imdbId != null && it.imdbId == movie.imdbId }
		activeRequest = transfer?.appRequestId ?: saved
		watchSource = when {
			status?.canWatch == true && status.playbackId != null -> WatchSource(status.playbackId, movie.title, movie.kind, movie.tmdbId, movie.imdbId, requestId = saved)
			transfer?.canWatch == true && transfer.playbackId != null -> transfer.watchSource().copy(tmdbId = movie.tmdbId)
			else -> null
		}
		val label = when {
			watchSource != null -> "Ready to play"
			transfer?.status == "downloading" -> "Buffering · ${if (transfer.totalBytes > 0) transfer.downloadedBytes * 100 / transfer.totalBytes else 0}% downloaded"
			transfer != null -> "Queued"
			status?.state in setOf("complete", "existing") -> "Downloaded · scanning library"
			status != null -> status.state.replaceFirstChar { it.uppercase() }
			else -> "Not downloaded"
		}
		watch.setLabel(if (watchSource != null) "Watch now" else if (transfer != null) "Watch when ready" else "Download & watch")
		download.isEnabled = !busy && transfer == null && status?.state !in setOf("queued", "downloading", "pending", "requesting")
		presenter.viewHolder?.setInfoValue1(label)
	}

	private fun openRelated(movie: CatalogTitle) {
		viewLifecycleOwner.lifecycleScope.launch {
			try {
				val local = RequestLibrary(api).index().owned(movie)
				if (local != null) navigation.navigate(Destinations.itemDetails(local.id))
				else if (movie.kind == "series") navigation.navigate(Destinations.seriesDetails(bridgeJson.encodeToString(movie)))
				else navigation.navigate(Destinations.catalogDetails(bridgeJson.encodeToString(movie.copy(people = emptyList(), recommendations = emptyList()))))
			} catch (error: CancellationException) { throw error
			} catch (error: Exception) { showError(error) }
		}
	}

	private fun showError(error: Exception) { Toast.makeText(requireContext(), error.message ?: "Could not load this movie", Toast.LENGTH_LONG).show() }
}

internal fun catalogItem(title: CatalogTitle) = BaseItemDto(
	id = UUID.nameUUIDFromBytes(title.identity.toByteArray()), type = if (title.kind == "movie") BaseItemKind.MOVIE else BaseItemKind.SERIES,
	name = title.title, overview = title.overview, productionYear = title.year, genres = title.genres,
	communityRating = title.rating.takeIf { title.voteCount > 0 }?.toFloat(),
	criticRating = title.externalRatings?.rottenTomatoes?.toFloat(),
	premiereDate = title.releaseDate?.takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it).atStartOfDay() }.getOrNull() },
	runTimeTicks = title.runtimeMinutes?.toLong()?.times(600_000_000L), isPlaceHolder = true,
)

private fun externalImage(id: UUID, url: String?) = url?.let {
	JellyfinImage(id, JellyfinImageSource.ITEM, ImageType.PRIMARY, "", null, 2f / 3f, null, externalUrl = it)
}

private class CatalogMovieRow(val catalog: CatalogTitle) : BaseItemDtoBaseRowItem(catalogItem(catalog)) {
	override fun getImage(imageType: RowImageType) = externalImage(itemId!!, catalog.posterUrl)
}

private class CatalogPersonRow(val person: Person) : BaseItemDtoBaseRowItem(
	BaseItemDto(id = UUID.nameUUIDFromBytes("person:${person.tmdbId}".toByteArray()), type = BaseItemKind.PERSON, name = person.name),
) {
	override fun getImage(imageType: RowImageType) = externalImage(itemId!!, person.profileUrl)
}
