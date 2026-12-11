package org.jellyfin.androidtv.ui.requests

import android.util.Base64
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.UploadSubtitleDto
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.subtitleApi
import java.util.Locale
import java.util.UUID

internal fun BaseItemDto.hasRequestActions() = type in setOf(BaseItemKind.MOVIE, BaseItemKind.SERIES, BaseItemKind.EPISODE)

internal fun WatchSource.subtitleQuery(language: String) = buildJsonObject {
	put("kind", kind ?: "movie")
	put("language", language.trim().lowercase(Locale.ROOT))
	tmdbId?.let { put("tmdb_id", it) }
	imdbId?.let { put("imdb_id", it) }
	season?.let { put("season", it) }
	episode?.let { put("episode", it) }
}

internal suspend fun uploadBridgeSubtitle(api: ApiClient, id: UUID, file: SubtitleFile, choice: SubtitleChoice) {
	val language = runCatching { Locale.forLanguageTag(file.language).getISO3Language() }.getOrDefault(file.language)
	api.subtitleApi.uploadSubtitle(
		itemId = id,
		data = UploadSubtitleDto(
			language = language,
			format = "srt",
			isForced = false,
			isHearingImpaired = choice.hearingImpaired,
			data = Base64.encodeToString(file.text.encodeToByteArray(), Base64.NO_WRAP),
		),
	)
}

@Composable
internal fun LibrarySubtitles(bridge: BridgeClient, library: RequestLibrary, itemId: UUID) {
	val action = rememberAction()
	var language by remember { mutableStateOf("en") }
	var results by remember { mutableStateOf<List<SubtitleChoice>>(emptyList()) }
	LazyColumn(Modifier.padding(horizontal = 48.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
		item {
			Heading("Find subtitles for this library item")
			Text("Subtitle language code, such as en, de or fa")
			Entry(language, { language = it.take(5); results = emptyList() }, "Language")
			Action("Search OpenSubtitles", enabled = !action.busy) {
				val draft = language
				action.run {
					val source = library.subtitleIdentity(itemId)
					val response = bridge.post<SubtitleResults>("subtitles/search", source.subtitleQuery(draft))
					if (draft == language) results = response.items
					if (response.items.isEmpty()) action.message = "No matching subtitles."
				}
			}
			action.Status()
		}
		items(results, key = { it.id }) { choice ->
			Action(choice.name ?: choice.release ?: choice.language, enabled = !action.busy) {
				action.run {
					val file = bridge.post<SubtitleFile>("subtitles/download", buildJsonObject { put("id", choice.id) })
					library.uploadSubtitle(itemId, file, choice)
					results = emptyList()
					action.message = "Subtitle added. Select it from the Jellyfin player’s subtitle menu."
				}
			}
		}
	}
}
