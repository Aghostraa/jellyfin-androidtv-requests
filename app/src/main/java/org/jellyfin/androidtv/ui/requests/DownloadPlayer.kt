package org.jellyfin.androidtv.ui.requests

import android.content.Context
import android.view.View
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.jellyfin.androidtv.ui.ScreensaverLock
import org.jellyfin.androidtv.ui.base.CircularProgressIndicator
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import androidx.core.net.toUri
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.sdk.model.api.BaseItemDto
import java.io.File
import java.util.concurrent.TimeUnit

@Serializable
internal data class WatchSource(
	val playbackId: String,
	val title: String,
	val kind: String? = null,
	val tmdbId: Int? = null,
	val imdbId: String? = null,
	val season: Int? = null,
	val episode: Int? = null,
	val requestId: String? = null,
) {
	val checkpoint: String
		get() {
			val provider = imdbId ?: tmdbId?.let { "tmdb:$it" }
			return if (provider != null && kind != null) "$kind/$provider/$season/$episode" else playbackId
		}
	val label get() = if (season != null && episode != null) "$title · S${season} E${episode}" else title
}

internal fun Transfer.watchSource() = WatchSource(requireNotNull(playbackId), displayTitle, kind,
	imdbId = imdbId, season = season, episode = episode, requestId = appRequestId)

@OptIn(UnstableApi::class)
@Composable
internal fun DownloadPlayer(
	source: WatchSource,
	preferences: RequestPreferences,
	library: RequestLibrary,
	navigation: NavigationRepository,
	lifecycleOwner: LifecycleOwner,
) {
	val context = LocalContext.current
	val player = remember(source) { createPlayer(context) }
	val checkpoint = "position/${source.checkpoint}"
	val playback = rememberAction()
	val subtitleAction = rememberAction()
	var bridge by remember { mutableStateOf<BridgeClient?>(null) }
	var stream by remember { mutableStateOf<String?>(null) }
	var playerError by remember { mutableStateOf<String?>(null) }
	var completed by remember { mutableStateOf(false) }
	var playing by remember { mutableStateOf(false) }
	var controlsVisible by remember { mutableStateOf(true) }
	var playerView by remember { mutableStateOf<PlayerView?>(null) }
	var subtitlesOpen by remember { mutableStateOf(false) }
	var language by remember { mutableStateOf("en") }
	var subtitles by remember { mutableStateOf<List<SubtitleChoice>>(emptyList()) }
	var subtitleFile by remember { mutableStateOf<File?>(null) }
	var subtitleLanguage by remember { mutableStateOf<String?>(null) }
	var libraryItem by remember { mutableStateOf<BaseItemDto?>(null) }
	var intro by remember { mutableStateOf<LongRange?>(null) }
	var position by remember { mutableStateOf(0L) }
	var next by remember { mutableStateOf<Transfer?>(null) }
	var nextLibraryItem by remember { mutableStateOf<BaseItemDto?>(null) }
	val libraryLookup = rememberAction()
	var initialPosition by remember { mutableStateOf(preferences.read(checkpoint)?.toLongOrNull() ?: 0L) }
	var wasPlaying by remember { mutableStateOf(false) }

	var lastCheckpoint by remember { mutableStateOf(0L) }
	fun saveCheckpoint() {
		val ended = player.playbackState == Player.STATE_ENDED
		val current = player.currentPosition
		if (current <= 0 || playerError != null || current == lastCheckpoint) return
		lastCheckpoint = current
		preferences.write(checkpoint, if (ended) null else current.toString())
		if (source.imdbId != null || source.tmdbId != null) {
			val record = WatchCheckpoint(source, current, player.duration.coerceAtLeast(0), System.currentTimeMillis(), ended)
			preferences.write("checkpoint/${source.checkpoint}", bridgeJson.encodeToString(record))
		}
	}

	suspend fun connect() {
		val client = preferences.connection()?.let(::BridgeClient)
			?: throw BridgeFailure("Connect the bridge in Bridge settings.")
		val ticket = client.post<Ticket>("playback", buildJsonObject { put("id", source.playbackId) })
		bridge = client
		stream = client.streamUrl(ticket)
		playerError = null
	}

	fun prepare(url: String, startMs: Long, play: Boolean) {
		val media = MediaItem.Builder().setUri(url)
		subtitleFile?.let { file ->
			media.setSubtitleConfigurations(listOf(
				MediaItem.SubtitleConfiguration.Builder(file.toUri())
					.setMimeType(MimeTypes.APPLICATION_SUBRIP)
					.setLanguage(subtitleLanguage)
					.setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
					.build(),
			))
		}
		player.setMediaItem(media.build(), startMs)
		player.prepare()
		player.playWhenReady = play && lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
	}

	LaunchedEffect(source) {
		playback.execute {
			connect()
			prepare(requireNotNull(stream), initialPosition, true)
		}
	}

	LaunchedEffect(source, bridge) {
		val client = bridge ?: return@LaunchedEffect
		lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
			while (true) {
				libraryLookup.execute {
					libraryItem = library.find(source)
					intro = libraryItem?.let { library.intro(it) }
					if (source.kind == "series" && source.season != null && source.episode != null) {
						next = client.get<DownloadQueue>("downloads").transfers.firstOrNull {
							it.season == source.season && it.episode == source.episode + 1 &&
								((source.requestId != null && it.appRequestId == source.requestId) ||
									(source.imdbId != null && it.imdbId == source.imdbId))
						}
						nextLibraryItem = if (next?.canWatch == true) null else library.find(source.copy(episode = source.episode + 1))
					}
				}
				delay(20_000)
			}
		}
	}

	LaunchedEffect(player) {
		lifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
			while (true) {
				position = player.currentPosition
				saveCheckpoint()
				delay(2_000)
			}
		}
	}

	DisposableEffect(player, lifecycleOwner) {
		val listener = object : Player.Listener {
			override fun onIsPlayingChanged(isPlaying: Boolean) {
				playing = isPlaying
			}
			override fun onPlayerError(error: PlaybackException) {
				playerError = "Playback was interrupted. Retry when the file is available."
			}

			override fun onPlaybackStateChanged(playbackState: Int) {
				completed = playbackState == Player.STATE_ENDED
				if (completed) {
					lastCheckpoint = 0
					saveCheckpoint()
				}
			}
		}
		val observer = LifecycleEventObserver { _, event ->
			when (event) {
				Lifecycle.Event.ON_PAUSE -> {
					wasPlaying = player.playWhenReady
					saveCheckpoint()
					player.pause()
				}
				Lifecycle.Event.ON_RESUME -> if (wasPlaying && !subtitlesOpen) player.play()
				else -> Unit
			}
		}
		player.addListener(listener)
		lifecycleOwner.lifecycle.addObserver(observer)
		onDispose {
			saveCheckpoint()
			lifecycleOwner.lifecycle.removeObserver(observer)
			player.removeListener(listener)
			player.release()
			subtitleFile?.delete()
		}
	}


	ScreensaverLock(enabled = playing || playback.busy)
	fun closeSubtitles() {
		subtitlesOpen = false
		if (wasPlaying) player.play()
		playerView?.requestFocus()
	}
	BackHandler(enabled = subtitlesOpen || controlsVisible) {
		if (subtitlesOpen) closeSubtitles()
		else {
			playerView?.hideController()
			playerView?.requestFocus()
		}
	}

	Box(Modifier.fillMaxSize().background(Color.Black)) {
		AndroidView(
			factory = { viewContext ->
				PlayerView(viewContext).apply {
					layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
					this.player = player
					useController = true
					controllerShowTimeoutMs = 4_000
					controllerAutoShow = true
					setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
					setShowNextButton(false)
					setShowPreviousButton(false)
					setShowSubtitleButton(true)
					setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { visibility ->
						controlsVisible = visibility == View.VISIBLE
					})
					keepScreenOn = true
					isFocusable = true
					playerView = this
					requestFocus()
				}
			},
			modifier = Modifier.fillMaxSize(),
		)
		if (controlsVisible || playerError != null || playback.message != null || completed) {
			Column(
				Modifier.align(Alignment.TopStart).fillMaxWidth()
					.background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .9f), Color.Transparent)))
					.padding(horizontal = 48.dp, vertical = 24.dp)
					.onFocusChanged { focus ->
						playerView?.controllerShowTimeoutMs = if (focus.hasFocus) 0 else 4_000
						if (focus.hasFocus) playerView?.showController()
					}.focusGroup(),
				verticalArrangement = Arrangement.spacedBy(12.dp),
			) {
				Text(source.label, color = Color.White, fontSize = 24.sp, lineHeight = 30.sp,
					fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
				Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
					Action("‹ Back") { navigation.goBack() }
					val introRange = intro
					if (introRange != null && position in introRange) {
						Action("Skip intro") { player.seekTo(introRange.last + 1) }
					} else if (introRange == null && position < 120_000 && player.duration > position + 90_000 && player.isCurrentMediaItemSeekable) {
						Action("Skip 90 seconds") {
							player.seekTo((player.currentPosition + 90_000).coerceAtMost(player.duration.takeIf { it > 0 } ?: Long.MAX_VALUE))
						}
					}
					if (bridge != null && (source.tmdbId != null || source.imdbId != null)) {
						Action("Find subtitles") {
							wasPlaying = player.playWhenReady
							player.pause()
							subtitlesOpen = true
						}
					}
					libraryItem?.let { item ->
						Action("Open in Jellyfin") { navigation.navigate(Destinations.itemDetails(item.id)) }
					}
				}
			}
		}
		if (playback.busy && stream == null) {
			Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
				CircularProgressIndicator(Modifier.size(40.dp))
				Text("Preparing playback…", color = Color.White)
			}
		}
		val error = playerError ?: playback.message
		if (error != null) {
			Column(
				Modifier.align(Alignment.Center).width(480.dp).background(Color.Black.copy(alpha = .9f)).padding(24.dp),
				verticalArrangement = Arrangement.spacedBy(16.dp),
			) {
				Heading("Playback interrupted")
				Text(error, color = Color.White)
				Action("Retry playback", enabled = !playback.busy) {
					playback.run {
						initialPosition = maxOf(player.currentPosition, preferences.read(checkpoint)?.toLongOrNull() ?: 0L)
						connect()
						prepare(requireNotNull(stream), initialPosition, true)
					}
				}
			}
		}
		if (completed) {
			Column(
				Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = 144.dp)
					.background(Color.Black.copy(alpha = .85f)).padding(20.dp),
				verticalArrangement = Arrangement.spacedBy(12.dp),
			) {
				Text("Playback complete", color = Color.White, fontSize = 20.sp)
				val episode = next
				if (episode?.canWatch == true && episode.playbackId != null) {
					Action("Watch next episode") {
						navigation.navigate(Destinations.requests("player", bridgeJson.encodeToString(episode.watchSource())), replace = true)
					}
				} else {
					nextLibraryItem?.let { item ->
						Action("Next episode in Jellyfin") { navigation.navigate(Destinations.itemDetails(item.id)) }
					}
					if (episode != null) Text("The next episode is ${episode.status}.", color = Color.White)
				}
			}
		}
	}
	if (subtitlesOpen) {
		Dialog(onDismissRequest = { closeSubtitles() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
			RequestTheme {
				Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .35f)), contentAlignment = Alignment.CenterEnd) {
					Column(
						Modifier.fillMaxHeight().width(400.dp).background(org.jellyfin.androidtv.ui.base.JellyfinTheme.colorScheme.background).padding(32.dp).focusGroup(),
						verticalArrangement = Arrangement.spacedBy(12.dp),
					) {
						Heading("Subtitles")
						Action("‹ Back to video") { closeSubtitles() }
						Text("Language", fontSize = 14.sp)
						Entry(language, { language = it.take(5) }, "en, de, fa…")
						Action("Search OpenSubtitles", enabled = !subtitleAction.busy) {
							val client = bridge ?: return@Action
							subtitleAction.run {
								subtitles = client.post<SubtitleResults>("subtitles/search", source.subtitleQuery(language)).items
								if (subtitles.isEmpty()) subtitleAction.message = "No matching subtitles."
							}
						}
						subtitleAction.Status()
						LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
							items(subtitles, key = { it.id }) { option ->
								Action(option.name ?: option.release ?: option.language, enabled = !subtitleAction.busy) {
									val client = bridge ?: return@Action
									val url = stream ?: return@Action
									subtitleAction.run {
										val result = client.post<SubtitleFile>("subtitles/download", buildJsonObject {
											put("id", option.id)
											put("playback_id", source.playbackId)
										})
										val file = File.createTempFile("jellyfin-subtitle-", ".srt", context.cacheDir)
										file.writeText(result.text)
										val previousFile = subtitleFile
										subtitleFile = file
										subtitleLanguage = result.language
										prepare(url, player.currentPosition, wasPlaying)
										previousFile?.delete()
										subtitlesOpen = false
										playerView?.requestFocus()
									}
								}
							}
						}
					}
				}
			}
		}
	}

}

@OptIn(UnstableApi::class)
private fun createPlayer(context: Context): ExoPlayer {
	val streaming = OkHttpClient.Builder()
		.followRedirects(false)
		.followSslRedirects(false)
		.connectTimeout(10, TimeUnit.SECONDS)
		.readTimeout(125, TimeUnit.SECONDS)
		.build()
	val dataSource = DefaultDataSource.Factory(context, OkHttpDataSource.Factory(streaming))
	val renderers = DefaultRenderersFactory(context)
		.setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
	return ExoPlayer.Builder(context, renderers)
		.setMediaSourceFactory(DefaultMediaSourceFactory(dataSource))
		.build()
}
