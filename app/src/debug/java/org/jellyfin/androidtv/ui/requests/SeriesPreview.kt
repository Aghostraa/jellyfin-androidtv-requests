package org.jellyfin.androidtv.ui.requests

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import org.jellyfin.androidtv.R
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.list.ListButton

/**
 * Debug-only: the production series page, More, episode panel, settings list and library chips with fixture data
 * (mockup A's Dark Matter frame), for emulator screenshots without a server or a bridge. [art] is a folder on the
 * device with backdrop.jpg and still.jpg, pushed by adb and never part of the build.
 */
@Composable
internal fun SeriesPreview(mode: String, art: String?) {
	val names = listOf("Episode 1", "Episode 2", "Episode 3", "Episode 4", "Love and Be Loved", "Episode 6", "Episode 7", "Episode 8", "Episode 9", "Episode 10")
	var season by remember { mutableIntStateOf(2) }
	var sheet by remember { mutableStateOf<SheetUi?>(null) }
	var focusRow by remember { mutableIntStateOf(-1) }
	fun rows(s: Int) = names.take(if (s == 1) 9 else 10).mapIndexed { index, name ->
		val n = index + 1
		val state = when {
			s == 1 || n < 5 -> EpisodeState.Watched
			n == 5 -> EpisodeState.UpNext
			n == 6 -> EpisodeState.Ready
			n == 10 -> EpisodeState.Upcoming
			else -> EpisodeState.NotDownloaded
		}
		EpisodeRow(s, n, if (s == 1) "Episode $n" else name, state, episodeStateLabel(state, airDate = "2026-12-24"), art?.let { "$it/still.jpg" },
			"2024-07-${10 + n} · 52 min · " + if (state == EpisodeState.NotDownloaded || state == EpisodeState.Upcoming) "Not downloaded" else "Ready to play · in your library",
			download = state == EpisodeState.NotDownloaded)
	}
	val panel = SheetUi(
		"S2 E5 · Love and Be Loved", "2024-07-14 · 52 min · Up next",
		"Jason and Amanda run out of time as the corridor narrows, and Daniela makes a choice that changes every version of the family.",
		"Joel Edgerton (Jason Dessen), Jennifer Connelly (Daniela Dessen), Alice Braga (Amanda Lucas)",
		listOf("Play", "Play from start", "Version", "Chapters", "Play trailer", "Download from here", "Mark watched & clean up", "Add to favourites", "Find subtitles", "Delete").map { label ->
			PillAction(label, when (label) { "Version" -> "1080p HEVC"; "Chapters" -> "6"; else -> null }) {}
		},
	)
	val more = SheetUi("Dark Matter", "Season 2", actions = listOf("Download Season 2", "Mark Season 2 watched & clean up", "Clean up watched episodes", "Clean up previous season", "Play trailers", "Delete series").map { PillAction(it) {} })
	LaunchedEffect(mode) { if (mode == "series-panel") { focusRow = 5; sheet = panel } else if (mode == "series-more") { focusRow = MORE_FOCUS; sheet = more } }

	when (mode) {
		"settings" -> SettingsListPreview()
		"chips" -> ChipsPreview()
		else -> Box(Modifier.fillMaxSize().background(JellyfinTheme.colorScheme.background)) {
			if (art != null) AsyncImage("$art/backdrop.jpg", null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = 0.75f)
			val list = rows(season)
			SeriesPage(
				SeriesPageUi(
					title = "Dark Matter", meta = listOf("★ 7.8", "2024", "Sci-Fi & Fantasy / Drama"), pills = listOf("TV-MA", "Continuing", "Ready to play · in your library"),
					description = "Physicist and family man Jason Dessen is abducted into an alternate version of his life, and the way back runs through every life he could have lived.",
					primary = primaryLabel(PrimaryKind.Play, 2, 5, "Love and Be Loved"), primaryEnabled = true,
					actions = listOf("Download next season", "Download next episodes", "Downloads").map { PillAction(it, icon = R.drawable.ic_download) {} },
					tabs = listOf(SeasonTab(1, "Season 1", seasonTabCaption(9, 9, true)), SeasonTab(2, "Season 2", seasonTabCaption(10, 4, true))),
					selectedSeason = season, rows = list, landing = landingEpisode(list.map { it.number to it.state }), loadingRows = false,
				),
				sheet, focusRow,
				SeriesPageCallbacks(
					primary = {}, more = { focusRow = MORE_FOCUS; sheet = more }, selectSeason = { season = it }, play = {}, download = {},
					panel = { focusRow = it.number; sheet = panel }, closeSheet = { sheet = null },
				),
			)
		}
	}
}

@Composable
private fun SettingsListPreview() {
	val first = remember { FocusRequester() }
	LaunchedEffect(Unit) { first.requestFocus() }
	Row(Modifier.fillMaxSize().background(JellyfinTheme.colorScheme.background)) {
		Column(Modifier.weight(1f)) {}
		Column(Modifier.width(350.dp).background(JellyfinTheme.colorScheme.surface).padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
			listOf("Authentication", "Customization", "Playback", "Download bridge", "Server", "Telemetry", "About").forEachIndexed { index, label ->
				ListButton(onClick = {}, headingContent = { Text(label) }, modifier = if (index == 1) Modifier.focusRequester(first) else Modifier)
			}
		}
	}
}

@Composable
private fun ChipsPreview() {
	val active = remember { FocusRequester() }
	LaunchedEffect(Unit) { active.requestFocus() }
	Column(Modifier.fillMaxSize().background(JellyfinTheme.colorScheme.background).padding(48.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
		Text("My library · Series active, focus back on it after Back")
		Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
			libraryChips("series").forEach { chip -> Chip(chip.label, chip.selected, if (chip.kind == libraryFocusChip("series")) Modifier.focusRequester(active) else Modifier) {} }
			Action("Sort: Recently added") {}
			Action("Directors") {}
		}
		Text("Series active, focus elsewhere: the selected look without focus")
		Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
			libraryChips("series").forEach { chip -> Chip(chip.label, chip.selected) {} }
		}
	}
}
