package org.jellyfin.androidtv.ui.requests

import android.os.Bundle
import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import androidx.fragment.compose.content
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.BuildConfig
import org.jellyfin.androidtv.ui.update.AppUpdater
import androidx.lifecycle.repeatOnLifecycle
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.util.apiclient.itemImages
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.search.composable.SearchVoiceInput
import org.jellyfin.androidtv.ui.search.composable.SearchTextInput
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbar
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbarActiveButton
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.koin.android.ext.android.inject
import java.util.UUID

class RequestsFragment : Fragment() {
	private val sessionRepository by inject<SessionRepository>()
	private val navigation by inject<NavigationRepository>()
	private val api by inject<ApiClient>()
	private val movieCleanup by inject<MovieCleanupClient>()

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?) = content {
		val session by sessionRepository.currentSession.collectAsState()
		val current = session ?: return@content
		RequestTheme {
		key(current.serverId, current.userId) {
			val preferences = remember { RequestPreferences(requireContext().applicationContext, "${current.serverId}/${current.userId}") }
			val library = remember { RequestLibrary(api) }
			val page = arguments?.getString("page") ?: "explore"
			val data = arguments?.getString("data")
			if (page == "player" && data != null) {
				DownloadPlayer(bridgeJson.decodeFromString(data), preferences, library, navigation, viewLifecycleOwner)
			} else {
				RequestsPage(page, data, preferences, library)
			}
		}
		}
	}

	@Composable
	private fun RequestsPage(page: String, data: String?, prefs: RequestPreferences, library: RequestLibrary) {
		var client by remember { mutableStateOf<BridgeClient?>(null) }
		val connection = rememberAction()
		val first = remember { FocusRequester() }
		val content = remember { FocusRequester() }
		val activeChip = remember { FocusRequester() }
		val topLevel = page in RequestTopLevelPages
		LaunchedEffect(Unit) {
			connection.execute {
				client = prefs.connection()?.let(::BridgeClient)
			}
			// Sub-pages start on their Back button
			if (!topLevel) runCatching { first.requestFocus() }
		}
		// Top-level pages start in their content, once it is there
		LaunchedEffect(client) {
			if (topLevel && client != null) {
				withFrameNanos { }
				// My library starts on its active filter chip, also after Back from a title (S25)
				if (page != "collections" || runCatching { activeChip.requestFocus() }.isFailure) runCatching { content.requestFocus() }
			}
		}
		Column(Modifier.fillMaxSize().background(JellyfinTheme.colorScheme.background)) {
			MainToolbar(toolbarButtonFor(page))
			if (!topLevel) RequestNavigation(page, first) { navigation.goBack() }
			connection.Status()
			val bridge = client
			Box(Modifier.fillMaxSize().focusRequester(content).focusGroup()) { when {
				page == "settings" -> Settings(prefs, bridge) { client = it }
				page == "collections" -> Collections(library, bridge, prefs, data, activeChip)
				page == "directors" -> Directors(library, prefs)
				page == "power" -> ServerPowerScreen(requireContext(), bridge, viewLifecycleOwner)
				bridge == null && !connection.busy -> Text("Connect the download bridge in Bridge settings.", modifier = Modifier.padding(48.dp))
				bridge == null -> Unit
				page == "cleanup" -> MovieCleanupPage()
				page == "downloads" -> Downloads(bridge, prefs, data)
				page == "detail" && data != null -> Details(bridge, prefs, library, bridgeJson.decodeFromString(data))
				page == "person" && data != null -> FilmographyPage(bridge, prefs, library, data.substringBefore(':').toInt(), data.endsWith(":director"))
				page == "library-item" && data != null -> {
					var title by remember { mutableStateOf<CatalogTitle?>(null) }
					val lookup = rememberAction()
					LaunchedEffect(data) { lookup.execute { title = library.catalogTitle(UUID.fromString(data)) } }
					lookup.Status()
					title?.let { Details(bridge, prefs, library, it) }
				}
				page == "library-subtitles" && data != null -> LibrarySubtitles(bridge, library, UUID.fromString(data))
				else -> Explore(bridge, prefs, library, if (page == "search") data.orEmpty() else "")
			} }
		}
	}

	@Composable
	private fun Settings(prefs: RequestPreferences, current: BridgeClient?, onSave: (BridgeClient) -> Unit) {
		var address by rememberSaveable { mutableStateOf(prefs.read("address").orEmpty()) }
		var secret by remember { mutableStateOf("") }
		var username by remember { mutableStateOf("") }
		var password by remember { mutableStateOf("") }
		val action = rememberAction()
		Column(
			Modifier.padding(horizontal = 48.dp, vertical = 16.dp).widthIn(max = 720.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 48.dp),
			verticalArrangement = Arrangement.spacedBy(8.dp),
		) {
			Heading("App")
			Action("Check for app updates · ${BuildConfig.VERSION_NAME}") {
				AppUpdater.checkNow(requireActivity(), viewLifecycleOwner.lifecycleScope)
			}
			Heading("Download bridge")
			Action("Delete watched movie files · keep thumbnails") { open("cleanup") }
			Text("Server URL")
			Entry(address, { address = it }, "Server URL")
			Text("Access key")
			Entry(secret, { secret = it }, "Access key", password = true)
			Action("Save and test connection", enabled = !action.busy) {
				action.run {
					val reusable = secret.isBlank() && withContext(Dispatchers.IO) {
						BridgeConnection.canReuseKey(prefs.read("address"), address)
					}
					val config = BridgeConnection.parse(address, secret.ifBlank {
						if (reusable) prefs.savedKey().orEmpty() else ""
					})
					val bridge = BridgeClient(config)
					val health = bridge.get<Health>("health")
					prefs.save(config)
					secret = ""
					onSave(bridge)
					action.message = when {
						!health.ready -> "Connected. The download source is unavailable."
						!health.catalogReady -> "Connected. The catalog provider is unavailable."
						else -> "Connected to the download bridge."
					}
				}
			}
			action.Status()
			if (current != null) {
				Heading("OpenSubtitles")
				Entry(username, { username = it }, "Username")
				Entry(password, { password = it }, "Password", password = true)
				Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
					Action("Sign in", enabled = !action.busy && username.isNotBlank() && password.isNotEmpty()) {
						val submitted = password
						password = ""
						action.run {
							current.post<JsonObject>("subtitles/login", buildJsonObject {
								put("username", username.trim())
								put("password", submitted)
							})
							action.message = "Signed in to OpenSubtitles."
						}
					}
					Action("Check account", enabled = !action.busy) {
						action.run {
							val state = current.post<JsonObject>("subtitles/account", buildJsonObject {})
							action.message = when {
								state["configured"]?.jsonPrimitive?.content != "true" -> "The bridge has no OpenSubtitles key."
								state["connected"]?.jsonPrimitive?.content == "true" -> "Signed in to OpenSubtitles."
								else -> "Sign in to connect your OpenSubtitles account."
							}
						}
					}
				}
			}
		}
	}

	@Composable
	private fun Explore(client: BridgeClient, prefs: RequestPreferences, library: RequestLibrary, initialQuery: String) {
		var query by rememberSaveable { mutableStateOf(initialQuery.take(200)) }
		var kind by rememberSaveable { mutableStateOf("all") }
		var genre by rememberSaveable { mutableStateOf("all") }
		var showFilters by rememberSaveable { mutableStateOf(false) }
		var hideWatched by rememberSaveable { mutableStateOf(false) }
		var index by remember { mutableStateOf<List<BaseItemDto>>(emptyList()) }
		var revision by remember { mutableStateOf(0) }
		var activeSeries by remember { mutableStateOf<List<BaseItemDto>>(emptyList()) }
		val results = rememberAction()
		val libraryLoad = rememberAction()
		var discovery by remember { mutableStateOf<Discovery?>(null) }
		var search by remember { mutableStateOf<CatalogSearch?>(null) }
		val draft = query.trim()
		val keyboard = LocalSoftwareKeyboardController.current
		val filterFocus = remember { FocusRequester() }

		LaunchedEffect(Unit) {
			libraryLoad.execute {
				index = library.index()
				activeSeries = library.recentSeries(index)
			}
		}
		LaunchedEffect(draft, kind, genre, hideWatched, index, activeSeries, revision) {
			search = null
			results.execute {
				if (draft.isNotEmpty()) {
					delay(350)
					search = client.post("catalog/search", buildJsonObject { put("query", draft) })
				} else {
					val manual = prefs.read("liked")?.let { bridgeJson.decodeFromString<List<CatalogTitle>>(it) }.orEmpty()
					val hidden = prefs.read("hidden")?.let { bridgeJson.decodeFromString<Set<String>>(it) }.orEmpty()
					discovery = client.post("catalog/discover", discoveryBody(kind, genre, hideWatched, index, activeSeries, manual, hidden))
				}
			}
		}

		LazyColumn(
			Modifier.fillMaxSize(),
			contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 48.dp, end = 48.dp, top = 12.dp, bottom = 48.dp),
			verticalArrangement = Arrangement.spacedBy(12.dp),
		) {
			item {
				// Pick A: mic, search field and Filters on one line
				Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
					SearchVoiceInput({ query = it.take(200) }, { keyboard?.hide() })
					SearchTextInput(query, { query = it.take(200) }, {
						keyboard?.hide()
						filterFocus.requestFocus()
					}, Modifier.weight(1f), placeholder = "Search movies and shows to download", keyboardOnOk = true)
					Action(if (showFilters) "Hide filters" else "Filters", Modifier.focusRequester(filterFocus)) { showFilters = !showFilters }
				}
			}
			if (showFilters) item {
				Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
					Action("Refresh") { revision++ }
					if (draft.isEmpty() && showFilters) {
						Action(if (kind == "all") "All titles" else if (kind == "movie") "Movies" else "Series") {
							kind = when (kind) { "all" -> "movie"; "movie" -> "series"; else -> "all" }
							genre = "all"
						}
						Action(if (hideWatched) "Watched hidden" else "Hide watched") { hideWatched = !hideWatched }
						Action("Reset taste") {
							prefs.write("liked", null)
							prefs.write("hidden", null)
							revision++
						}
					}
				}
			}
			item { results.Status(); libraryLoad.message?.let { Text(it) } }
			if (draft.isEmpty()) {
				if (showFilters) item {
					Row(Modifier.bleed(48.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 48.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						Action(if (genre == "all") "✓ All genres" else "All genres") { genre = "all" }
						discovery?.categories.orEmpty().forEach { category ->
							Action(if (genre == category.id) "✓ ${category.name}" else category.name) { genre = category.id }
						}
					}
				}
				discovery?.warnings.orEmpty().forEach { warning -> item { Text(warning) } }
				items(discovery?.rows.orEmpty(), key = { it.id }) { shelf ->
					TitleShelf(shelf.title, shelf.items, index, ::claimReturnFocus) { openCatalogTitle(it, index) }
				}
			} else {
				val current = search
				if (current != null) {
					if (current.people.isNotEmpty()) item { People(current.people) }
					item { TitleShelf("Movies and series", current.items, index, ::claimReturnFocus) { openCatalogTitle(it, index) } }
					if (current.items.isEmpty() && current.people.isEmpty()) item { Text("No catalog results.") }
					if (current.page < current.totalPages) item {
						Action("More results", enabled = !results.busy) {
							results.run {
								val next = client.post<CatalogSearch>("catalog/search", buildJsonObject {
									put("query", draft)
									put("page", current.page + 1)
								})
								if (query.trim() == draft) search = next.copy(
									items = (current.items + next.items).distinctBy { it.identity },
									people = (current.people + next.people).distinctBy { it.tmdbId },
								)
							}
						}
					}
				}
			}
			item { Text("Metadata from TMDB. This app is not endorsed or certified by TMDB. Critic scores via OMDb.") }
		}
	}

	@Composable
	private fun Details(client: BridgeClient, prefs: RequestPreferences, library: RequestLibrary, title: CatalogTitle) {
		var detail by remember { mutableStateOf(title) }
		var activeTransfers by remember { mutableStateOf<List<Transfer>>(emptyList()) }
		LaunchedEffect(title.identity, client) {
			viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
				while (true) {
					try {
						activeTransfers = client.get<DownloadQueue>("downloads").transfers
					} catch (e: CancellationException) {
						throw e
					} catch (_: Exception) {
						activeTransfers = emptyList()
					}
					delay(10_000)
				}
			}
		}
		val active = activeTransfers.filter { detail.imdbId != null && it.imdbId == detail.imdbId && it.kind == detail.kind }
		var index by remember { mutableStateOf<List<BaseItemDto>>(emptyList()) }
		var offer by remember { mutableStateOf<Offer?>(null) }
		var season by rememberSaveable { mutableStateOf("") }
		var episode by rememberSaveable { mutableStateOf("") }
		var pending by remember { mutableStateOf(prefs.read("pending") != null) }
		val load = rememberAction()
		val libraryLoad = rememberAction()
		val action = rememberAction()
		val context = LocalContext.current
		LaunchedEffect(title.identity) { load.execute { detail = client.post("catalog/detail", title.body()) } }
		LaunchedEffect(Unit) { libraryLoad.execute { index = library.index() } }

		LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 48.dp, end = 48.dp, top = 12.dp, bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
			item {
				CatalogHero(detail)
				load.Status()
				libraryLoad.message?.let { Text(it) }
			}
			item {
				Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
					index.owned(detail)?.let { item ->
						Action("Open in Jellyfin") { navigation.navigate(Destinations.itemDetails(item.id)) }
					}
					Action("More like this") {
						val list = prefs.read("liked")?.let { bridgeJson.decodeFromString<List<CatalogTitle>>(it) }.orEmpty()
						prefs.write("liked", bridgeJson.encodeToString((listOf(title) + list).distinctBy { it.identity }.take(8)))
						val hidden = prefs.read("hidden")?.let { bridgeJson.decodeFromString<Set<String>>(it) }.orEmpty()
						prefs.write("hidden", bridgeJson.encodeToString(hidden - title.identity))
						action.message = "Added to your taste preferences."
					}
					Action("Not for me") {
						val hidden = prefs.read("hidden")?.let { bridgeJson.decodeFromString<Set<String>>(it) }.orEmpty()
						prefs.write("hidden", bridgeJson.encodeToString((setOf(title.identity) + hidden).take(100).toSet()))
						val liked = prefs.read("liked")?.let { bridgeJson.decodeFromString<List<CatalogTitle>>(it) }.orEmpty()
						prefs.write("liked", bridgeJson.encodeToString(liked.filterNot { it.identity == title.identity }))
						action.message = "Hidden from personalized recommendations."
					}
				}
			}
			items(active, key = { "active-${it.id}" }) { transfer ->
				Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
					Text(listOfNotNull(transfer.episodeLabel, transfer.status).joinToString(" · "))
					if (transfer.canWatch && transfer.playbackId != null) {
						Action("Watch now") { openPlayer(transfer.watchSource().copy(tmdbId = detail.tmdbId)) }
					}
				}
			}
			item {
				Heading("Download")
				if (title.kind == "series") {
					Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
						Column(Modifier.width(180.dp)) {
							Text("Starting season (optional)")
							Entry(season, { season = it.take(2); offer = null }, "Season", number = true)
						}
						Column(Modifier.width(180.dp)) {
							Text("Starting episode (optional)")
							Entry(episode, { episode = it.take(3); offer = null }, "Episode", number = true)
						}
					}
				}
				Action("Show available files", enabled = !action.busy) {
					offer = null
					action.run {
						val fromSeason = season.trim().takeIf { it.isNotEmpty() }?.toIntOrNull()
						val fromEpisode = episode.trim().takeIf { it.isNotEmpty() }?.toIntOrNull()
						if ((season.isNotBlank() && (fromSeason ?: 0) !in 1..99) || (episode.isNotBlank() && (fromEpisode ?: 0) !in 1..999)) {
							throw BridgeFailure("Choose season 1–99 and episode 1–999.")
						}
						val draft = season to episode
						val found = client.post<Offer>("catalog/availability", buildJsonObject {
							title.body().forEach { (key, value) -> put(key, value) }
							fromSeason?.let { put("season", it) }
							fromEpisode?.let { put("episode", it) }
						})
						if (draft == (season to episode)) offer = found
					}
				}
				action.Status()
				if (pending) Action("Open Downloads to recover the pending request") { open("downloads") }
			}
			offer?.let { found ->
				item {
					Text("${found.item.title}${found.item.year?.let { " ($it)" }.orEmpty()}" +
						if (title.kind == "series") " · S${found.season} E${found.episode}" else "")
					if (found.requiresMatchConfirmation) Text("The source release year differs. Choose a file only if this is the correct title.")
					if (title.kind == "series") Text("Later episodes use this quality when available, otherwise the highest resolution and largest file at that resolution.")
					if (found.options.isEmpty()) Text("No available files.")
				}
				items(found.options, key = { it.id }) { file ->
					Action("Download · ${file.resolution}p · ${file.encoding} · ${Formatter.formatFileSize(context, file.sizeBytes)}",
						enabled = !action.busy && !pending) {
						action.run {
							val id = UUID.randomUUID().toString()
							val payload = buildJsonObject {
								put("request_id", id)
								put("offer_id", found.offerId)
								put("quality_id", file.id)
								put("intent", "later")
								put("confirm_source_match", found.requiresMatchConfirmation)
							}
							prefs.write("title/$id", bridgeJson.encodeToString(title))
							prefs.savePending(payload)
							pending = true
							try {
								submitSaved(client, prefs, payload)
								open("downloads", id)
							} finally { pending = prefs.read("pending") != null }
						}
					}
				}
			}
			if (detail.people.isNotEmpty()) item { People(detail.people) }
			if (detail.recommendations.isNotEmpty()) item { TitleShelf("Related titles", detail.recommendations, index, ::claimReturnFocus) { openCatalogTitle(it, index) } }
		}
	}

	@Composable
	private fun Downloads(client: BridgeClient, prefs: RequestPreferences, selected: String?) {
		var queue by remember { mutableStateOf<DownloadQueue?>(null) }
		var status by remember { mutableStateOf<DownloadStatus?>(null) }
		var pending by remember { mutableStateOf(prefs.read("pending")) }
		var requestId by rememberSaveable { mutableStateOf(selected?.substringBefore(':') ?: prefs.read("latest-request")) }
		val refresh = rememberAction()
		val action = rememberAction()
		val context = LocalContext.current
		var autoWatch by rememberSaveable { mutableStateOf(selected?.endsWith(":watch") == true) }
		fun source(value: DownloadStatus): WatchSource {
			val saved = requestId?.let { prefs.read("title/$it") }?.let { bridgeJson.decodeFromString<CatalogTitle>(it) }
			return WatchSource(
				requireNotNull(value.playbackId), value.item?.title ?: saved?.title ?: "Download",
				value.item?.kind ?: saved?.kind, saved?.tmdbId,
				value.transfer?.imdbId ?: saved?.imdbId, value.season, value.episode,
				value.transfer?.appRequestId ?: requestId,
			)
		}
		LaunchedEffect(client, requestId) {
			status = null
			viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
				while (true) {
					refresh.execute {
						queue = client.get("downloads")
						requestId?.let { id ->
							val update = client.post<DownloadStatus>("download/session", buildJsonObject { put("request_id", id) })
							status = update
							if (autoWatch && update.canWatch && update.playbackId != null) {
								autoWatch = false
								openPlayer(source(update))
							}
						}
					}
					delay(if (refresh.message == null) 5_000 else 12_000)
				}
			}
		}
		LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 48.dp, end = 48.dp, top = 12.dp, bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
			item { Heading("Downloads"); refresh.Status(); action.Status() }
			pending?.let { saved ->
				item {
					Text("The last request has not been confirmed. Retry uses the same request ID.")
					Action("Retry saved request", enabled = !action.busy) {
						action.run {
							try {
								submitSaved(client, prefs, bridgeJson.decodeFromString(saved))
								requestId = prefs.read("latest-request")
							} finally {
								pending = prefs.read("pending")
							}
						}
					}
				}
			}
			status?.let { value ->
				item {
					Text("${value.item?.title ?: "Latest request"} · ${value.state}")
					value.error?.let { Text(it) }
					if (value.canWatch && value.playbackId != null) {
						Action("Watch requested file") {
							openPlayer(source(value))
						}
					} else if (value.state in setOf("queued", "downloading", "pending", "requesting")) {
						value.minimumWatchPercent?.let { Text("Playback becomes available at $it% buffered.") }
					}
				}
			}
			items(queue?.transfers.orEmpty().sortedByDescending { it.createdAt }, key = { it.id }) { transfer ->
				TransferCard(transfer) { openPlayer(transfer.watchSource()) }
			}
			if (queue?.items?.isNotEmpty() == true) item { Heading("Recent requests") }
			items(queue?.items.orEmpty().sortedByDescending { it.downloadedAt ?: it.requestedAt }, key = { it.id }) { item ->
				val complete = item.episodes.count { it.status in setOf("complete", "existing") }
				StatusRow(
					item.title, item.state ?: "requested",
					listOfNotNull(
						if (item.episodes.isEmpty()) null else "$complete/${item.episodes.size} episodes",
						item.downloadedAt?.let { "Downloaded ${android.text.format.DateFormat.getMediumDateFormat(context).format(java.util.Date((it * 1000).toLong()))}" },
						item.error,
					).joinToString(" · "),
				)
			}
			if (queue?.let { it.transfers.isEmpty() && it.items.isEmpty() } == true) item { Text("No downloads or recent requests.") }
		}
	}

	@Composable
	private fun FilmographyPage(client: BridgeClient, prefs: RequestPreferences, library: RequestLibrary, id: Int, director: Boolean = false) {
		var filmography by remember { mutableStateOf<Filmography?>(null) }
		var index by remember { mutableStateOf<List<BaseItemDto>>(emptyList()) }
		var count by rememberSaveable { mutableStateOf(30) }
		val fetch = rememberAction()
		val owned = rememberAction()
		LaunchedEffect(id, director) {
			fetch.execute {
				val response = client.post<Filmography>("catalog/person", buildJsonObject { put("person_id", id); if (director) put("role", "Director") })
				if (director && response.role != "Director") throw BridgeFailure("Update the download bridge to browse director-only credits.")
				filmography = response
			}
		}
		LaunchedEffect(Unit) { owned.execute { index = library.index() } }
		LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 48.dp, end = 48.dp, top = 12.dp, bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
			item { fetch.Status(); owned.Status() }
			filmography?.let { credits ->
				item { Heading(credits.name) }
				val local = credits.items.filter { index.owned(it) != null }
				val missing = credits.items.filter { index.owned(it) == null }
				val unwatched = local.filter { index.owned(it)?.userData?.played != true }
				if (local.isNotEmpty()) item { TitleShelf("In your library", local, index, ::claimReturnFocus) { openCatalogTitle(it, index) } }
				item { TitleShelf("Unwatched", unwatched.take(count), index, ::claimReturnFocus) { openCatalogTitle(it, index) } }
				item {
					Heading("Missing movies")
					LazyRow(Modifier.bleed(48.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 48.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
						items(missing.take(count), key = { it.identity }) { movie ->
							Column(Modifier.width(160.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
								PosterCard(movie.title, movie.year?.toString().orEmpty(), movie.posterUrl, false) { openTitle(movie) }
								Action("Download", enabled = !fetch.busy) {
									fetch.run { downloadMissing(client, prefs, movie) }
								}
							}
						}
					}
				}
				if (count < credits.items.size) item { Action("Show more credits") { count += 30 } }
			}
		}
	}

	private suspend fun downloadMissing(client: BridgeClient, prefs: RequestPreferences, title: CatalogTitle) {
		startMovieDownload(title, prefs, client, navigation, watch = false)
	}

	@Composable
	private fun MovieCleanupPage() {
		var movies by remember { mutableStateOf<List<BaseItemDto>>(emptyList()) }
		var loaded by remember { mutableStateOf(false) }
		val load = rememberAction()
		val action = rememberAction()
		LaunchedEffect(Unit) { load.execute { movies = movieCleanup.watchedMovies(); loaded = true } }
		LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(48.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
			item {
				Heading("Delete watched movie files")
				Text("Only watched movies with local video files are eligible. Thumbnails and movie details stay in your library for Download & rewatch. Series and episodes are excluded.")
				load.Status(); action.Status()
				if (loaded) Action("Delete files for ${movies.size} watched movies", enabled = movies.isNotEmpty() && !action.busy) {
					android.app.AlertDialog.Builder(requireContext()).setTitle("Delete watched movie files?")
						.setMessage("Delete video files for ${movies.size} watched movies from the server? Movie artwork and details will be kept.")
						.setNegativeButton("Cancel", null).setPositiveButton("Delete files") { _, _ ->
							action.run {
								var deleted = 0
								var failed = 0
								var firstError: String? = null
								val remaining = mutableListOf<BaseItemDto>()
								for (movie in movies) {
									try { if (movieCleanup.archiveWatchedMovie(movie.id)) deleted++ }
									catch (error: CancellationException) { throw error }
									catch (error: Exception) { failed++; remaining += movie; if (firstError == null) firstError = error.message }
								}
								movies = remaining
								action.message = "$deleted movie files cleaned up. $failed failed. Thumbnails and details kept." + firstError?.let { " $it" }.orEmpty()
							}
						}.show()
				}
			}
			items(movies, key = { it.id }) { Text(it.name ?: "Movie") }
		}
	}

	@Composable
	private fun Collections(library: RequestLibrary, bridge: BridgeClient?, prefs: RequestPreferences, initialKind: String?, activeChip: FocusRequester) {
		var index by remember { mutableStateOf<List<BaseItemDto>>(emptyList()) }
		var kind by rememberSaveable { mutableStateOf(if (initialKind == "series") "series" else "movie") }
		var sort by rememberSaveable { mutableStateOf(LibrarySort.RECENT) }
		var count by rememberSaveable { mutableStateOf(30) }
		var caughtUp by remember { mutableStateOf<List<BaseItemDto>>(emptyList()) }
		LaunchedEffect(index) {
			if (index.isEmpty()) return@LaunchedEffect
				try {
					caughtUp = library.recentSeries(index).take(12).filter { series ->
						val episodes = library.seriesEpisodes(series.id).filter { (it.parentIndexNumber ?: 0) > 0 }
						episodes.isNotEmpty() && episodes.all { it.userData?.played == true }
					}
				} catch (error: CancellationException) { throw error } catch (_: Exception) { caughtUp = emptyList() }
		}
		val action = rememberAction()
		LaunchedEffect(Unit) { action.execute { index = library.index() } }
		var transfers by remember { mutableStateOf<List<Transfer>>(emptyList()) }
		LaunchedEffect(bridge) {
			val client = bridge ?: return@LaunchedEffect
			viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
				while (true) {
					try {
						transfers = client.get<DownloadQueue>("downloads").transfers
					} catch (e: CancellationException) {
						throw e
					} catch (_: Exception) {
						transfers = emptyList()
					}
					delay(10_000)
				}
			}
		}
		val watchable = transfers.filter { it.kind == kind && it.canWatch && it.playbackId != null }
		val titles = sort.apply(index.filter { it.catalogKind() == kind })
		val genres = titles.flatMap { item -> item.genres.orEmpty().map { it to item } }.groupBy({ it.first }, { it.second })
		LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 48.dp, end = 48.dp, top = 12.dp, bottom = 48.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
			item {
				Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
					libraryChips(kind).forEach { chip ->
						Chip(chip.label, chip.selected, if (chip.kind == libraryFocusChip(kind)) Modifier.focusRequester(activeChip) else Modifier) { kind = chip.kind }
					}
					Action("Sort: ${sort.label}") { sort = LibrarySort.entries[(sort.ordinal + 1) % LibrarySort.entries.size] }
					Action("Directors") { open("directors") }
				}
				action.Status()
				if (!action.busy && titles.isEmpty()) Text("No titles in this collection.")
			}
			if (kind == "series" && bridge != null && caughtUp.isNotEmpty()) item {
				Heading("Next episode · download the rest of the season")
				LazyRow(Modifier.bleed(48.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 48.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
					items(caughtUp, key = { it.id }) { series ->
						PosterCard(series.name ?: "Series", "Download & watch next episode",
							series.itemImages[ImageType.PRIMARY]?.getUrl(api), owned = true) {
							action.run { startSeriesDownload(series, false, library, prefs, bridge, navigation) }
						}
					}
				}
			}

			if (watchable.isNotEmpty()) item {
				Heading("Watch while downloading")
				LazyRow(Modifier.bleed(48.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 48.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
					items(watchable, key = { it.id }) { transfer ->
						Action(listOfNotNull(transfer.displayTitle, transfer.episodeLabel).joinToString(" · ")) {
							openPlayer(transfer.watchSource())
						}
					}
				}
			}
			item { LibraryShelf(sort.label, titles.take(count)) }
			if (count < titles.size) item { Action("Show more titles") { count += 30 } }
			item { LibraryShelf("Unwatched", titles.filter { it.userData?.played != true }.take(30)) }
			item { LibraryShelf("Favorites", titles.filter { it.userData?.isFavorite == true }.take(30)) }
			genres.entries.sortedBy { it.key }.forEach { (genre, items) ->
				item { LibraryShelf(genre, items.take(30)) }
			}
		}
	}

	@Composable
	private fun Directors(library: RequestLibrary, prefs: RequestPreferences) {
		var people by remember { mutableStateOf<List<DirectorLibraryStats>>(emptyList()) }
		var sort by rememberSaveable { mutableStateOf(prefs.read("director-sort")?.let { runCatching { DirectorSort.valueOf(it) }.getOrNull() } ?: DirectorSort.LAST_WATCHED) }
		val load = rememberAction()
		LaunchedEffect(Unit) { load.execute { people = library.directorStatistics() } }
		LazyVerticalGrid(
			columns = GridCells.Adaptive(144.dp), modifier = Modifier.fillMaxSize(),
			contentPadding = androidx.compose.foundation.layout.PaddingValues(48.dp),
			horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp),
		) {
			item(span = { GridItemSpan(maxLineSpan) }) {
				Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
					Heading("Directors")
					Row(Modifier.bleed(48.dp).horizontalScroll(rememberScrollState()).padding(horizontal = 48.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						DirectorSort.entries.forEach { option ->
							Action(if (sort == option) "✓ ${option.label}" else option.label) {
								sort = option
								prefs.write("director-sort", option.name)
							}
						}
					}
					Text("Watched and total counts refer to movies in your library.")
					load.Status()
				}
			}
			gridItems(sort.apply(people), key = { it.person.id }) { stats ->
				val person = stats.person
				val last = stats.lastWatched?.format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.SHORT)) ?: "Not watched yet"
				PosterCard(person.name ?: "Director", "${stats.watchedCount} watched · ${stats.libraryCount} total\n$last",
					person.itemImages[ImageType.PRIMARY]?.getUrl(api), false, metadataLines = 2) {
					load.run {
						val id = library.personTmdb(person.id)
						open("person", "$id:director")
					}
				}
			}
		}
	}

	@Composable
	private fun LibraryShelf(label: String, titles: List<BaseItemDto>) {
		if (titles.isEmpty()) return
		Heading(label)
		LazyRow(
			Modifier.bleed(48.dp).focusRestorer().focusGroup(),
			contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 48.dp, vertical = 4.dp),
			horizontalArrangement = Arrangement.spacedBy(12.dp),
		) {
			items(titles, key = { it.id }) { item ->
				PosterCard(item.name ?: "Untitled", if (item.isArchivedMovie()) "Download & rewatch" else item.productionYear?.toString().orEmpty(),
					item.itemImages[ImageType.PRIMARY]?.getUrl(api), owned = false) {
					navigation.navigate(Destinations.itemDetails(item.id))
				}
			}
		}
	}

	@Composable
	private fun People(people: List<Person>) {
		Heading("Directors and cast")
		LazyRow(Modifier.bleed(48.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 48.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
			items(people.sortedBy { it.role != "Director" }, key = { it.tmdbId }) { person ->
				Action("${person.name} · ${person.role}") { open("person", if (person.role == "Director") "${person.tmdbId}:director" else person.tmdbId.toString()) }
			}
		}
	}

	private fun open(page: String, data: String? = null) = navigation.navigate(Destinations.requests(page, data))
	/** The title last opened from a shelf; its card takes focus again when the page comes back. */
	private var returnFocus: String? = null
	private fun claimReturnFocus(identity: String): Boolean = (identity == returnFocus).also { if (it) returnFocus = null }

	private fun openCatalogTitle(title: CatalogTitle, index: List<BaseItemDto>) {
		returnFocus = title.identity
		val owned = index.owned(title)
		if (owned != null) navigation.navigate(Destinations.itemDetails(owned.id)) else openTitle(title)
	}

	private fun openTitle(title: CatalogTitle) {
		val data = bridgeJson.encodeToString(title.copy(recommendations = emptyList(), people = emptyList()))
		if (title.kind == "movie") navigation.navigate(Destinations.catalogDetails(data)) else navigation.navigate(Destinations.seriesDetails(data))
	}
	private fun openPlayer(source: WatchSource) = open("player", bridgeJson.encodeToString(source))
}

internal suspend fun submitSaved(client: BridgeClient, prefs: RequestPreferences, payload: JsonObject) {
	try {
		val receipt = client.post<Receipt>("download", payload)
		if (!receipt.accepted) throw BridgeFailure("The bridge did not accept this request.")
		prefs.write("latest-request", payload["request_id"]?.jsonPrimitive?.content)
		prefs.savePending(null)
	} catch (e: BridgeFailure) {
		if ((e.status ?: 0) in 400..499 && e.status !in setOf(408, 429)) prefs.savePending(null)
		throw e
	}
}

internal fun CatalogTitle.body() = buildJsonObject {
	put("tmdb_id", tmdbId)
	put("kind", kind)
}

@Composable
internal fun rememberAction(): ScreenAction {
	val scope = rememberCoroutineScope()
	return remember(scope) { ScreenAction(scope) }
}

internal class ScreenAction(private val scope: CoroutineScope) {
	var busy by mutableStateOf(false)
		private set
	var message by mutableStateOf<String?>(null)

	fun run(block: suspend () -> Unit) {
		if (!busy) scope.launch(start = CoroutineStart.UNDISPATCHED) { execute(block) }
	}

	suspend fun execute(block: suspend () -> Unit) {
		busy = true
		message = null
		try {
			block()
		} catch (e: CancellationException) {
			throw e
		} catch (e: BridgeFailure) {
			message = e.message
		} catch (_: Exception) {
			message = "Could not load this information. Check your connection and try again."
		} finally {
			busy = false
		}
	}

	@Composable
	fun Status() {
		if (busy) Text("Working…")
		message?.let { Text(it) }
	}
}
