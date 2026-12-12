package org.jellyfin.androidtv.ui.requests

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.fragment.app.FragmentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.sdk.api.client.ApiClient
import org.koin.android.ext.android.inject

/** Debug-only visual regression harness using the production components. */
class RequestsPreviewActivity : FragmentActivity() {
	private val navigation by inject<NavigationRepository>()
	private val api by inject<ApiClient>()
	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		val fixtures = bridgeJson.decodeFromString<Discovery>(assets.open("requests-preview.json").bufferedReader().use { it.readText() })
		setContent {
			RequestTheme {
				val prefs = remember { RequestPreferences(applicationContext, "visual-preview") }
				var ready by remember { mutableStateOf(false) }
				LaunchedEffect(Unit) {
					// The fixture bridge URL is plain HTTP, which parse() refuses: keep the other modes alive.
					runCatching { prefs.save(BridgeConnection.parse("http://100.64.10.21:18791", "visual-preview-key-00000000000000")) }
					ready = true
				}
				when (intent.getStringExtra("mode")) {
					"series", "series-panel", "series-more", "settings", "chips" -> SeriesPreview(intent.getStringExtra("mode")!!, intent.getStringExtra("art"))
					"player" -> if (ready) DownloadPlayer(WatchSource("preview", "Fullscreen playback check"),
						prefs, RequestLibrary(api), navigation, this)
					else -> Column(Modifier.fillMaxSize().background(JellyfinTheme.colorScheme.background)) {
						val focus = remember { FocusRequester() }
						Text("Jellyfin Requests", Modifier.padding(start = 48.dp, top = 16.dp))
						RequestNavigation("detail", focus) {}
						LaunchedEffect(Unit) { focus.requestFocus() }
						LazyColumn(contentPadding = PaddingValues(horizontal = 48.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
							if (intent.getStringExtra("mode") == "detail") item { CatalogHero(fixtures.rows.first().items.first()) }
							items(fixtures.rows.size) { i -> TitleShelf(fixtures.rows[i].title, fixtures.rows[i].items, emptyList()) {} }
						}
					}
				}
			}
		}
	}
}
