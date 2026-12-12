package org.jellyfin.androidtv.ui.requests

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Icon
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import org.jellyfin.androidtv.ui.base.MarqueeColors
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.ButtonBase
import org.jellyfin.androidtv.ui.shared.toolbar.ToolbarClock

/** A labelled action: a pill on the page, a line in More or in the episode panel. */
internal data class PillAction(val label: String, val detail: String? = null, val icon: Int? = null, val run: () -> Unit)

internal data class SeasonTab(val number: Int, val name: String, val caption: String)

internal data class EpisodeRow(
	val season: Int,
	val number: Int,
	val title: String,
	val state: EpisodeState,
	val stateLabel: String,
	val stillUrl: String?,
	val caption: String,
	val download: Boolean,
)

/** Everything the series page draws (mockup A, show page). */
internal data class SeriesPageUi(
	val title: String,
	val meta: List<String>,
	val pills: List<String>,
	val description: String,
	val primary: PrimaryLabel,
	val primaryEnabled: Boolean,
	val actions: List<PillAction>,
	val tabs: List<SeasonTab>,
	val selectedSeason: Int,
	val rows: List<EpisodeRow>,
	val landing: Int,
	val loadingRows: Boolean,
)

/** The glass side sheet: the episode panel, or the series page's More. */
internal data class SheetUi(val title: String, val info: String = "", val overview: String = "", val cast: String? = null, val actions: List<PillAction>)

internal class SeriesPageCallbacks(
	val primary: () -> Unit,
	val more: () -> Unit,
	val selectSeason: (Int) -> Unit,
	val play: (EpisodeRow) -> Unit,
	val download: (EpisodeRow) -> Unit,
	val panel: (EpisodeRow) -> Unit,
	val closeSheet: () -> Unit,
)

// Mockup A at 1920x1080 in px, halved: 96/54 px overscan, body text at least 24 px
private val Edge = 48.dp
private val Ring = Color(0xFFF3F6FB)
private val RowShape = RoundedCornerShape(6.dp)
private val PillShape = RoundedCornerShape(50)

@Composable
internal fun SeriesPage(ui: SeriesPageUi?, sheet: SheetUi?, focusRow: Int, callbacks: SeriesPageCallbacks) {
	val primary = remember { FocusRequester() }
	val more = remember { FocusRequester() }
	val tabs = remember { mutableMapOf<Int, FocusRequester>() }
	val rows = remember { mutableMapOf<Int, FocusRequester>() }
	var zone by remember { mutableStateOf(Zone.Actions) }
	var focused by remember { mutableStateOf<EpisodeRow?>(null) }
	var started by remember { mutableStateOf(false) }

	Box(Modifier.fillMaxSize()) {
		// The backdrop comes from the background service; A's left and bottom scrim keep the text readable
		Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to MarqueeColors.Background, 0.1f to MarqueeColors.Background.copy(alpha = 0.92f), 0.55f to MarqueeColors.Background.copy(alpha = 0.7f), 1f to MarqueeColors.Background.copy(alpha = 0.4f))))
		Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.3f to Color.Transparent, 0.7f to MarqueeColors.Background)))
		Row(Modifier.fillMaxWidth().padding(start = Edge, end = Edge, top = 27.dp), verticalAlignment = Alignment.CenterVertically) {
			Text("Series", fontSize = 13.sp, color = MarqueeColors.Muted)
			Spacer(Modifier.weight(1f))
			ToolbarClock()
		}
		if (ui == null) return@Box

		val selectedTab = remember(ui.selectedSeason) { tabs.getOrPut(ui.selectedSeason) { FocusRequester() } }
		val landing = remember(ui.landing) { rows.getOrPut(ui.landing) { FocusRequester() } }
		LaunchedEffect(Unit) { runCatching { primary.requestFocus() }; started = true }
		// Back from the panel puts focus back on the row that opened it
		LaunchedEffect(focusRow, sheet == null) {
			if (!started || sheet != null) return@LaunchedEffect
			if (focusRow == MORE_FOCUS) runCatching { more.requestFocus() } else if (focusRow >= 0) runCatching { rows[focusRow]?.requestFocus() }
		}

		BackHandler(enabled = sheet == null && zone != Zone.Actions) {
			if (zone == Zone.Rows) runCatching { selectedTab.requestFocus() } else runCatching { primary.requestFocus() }
		}

		Column(Modifier.fillMaxSize().padding(start = Edge, end = Edge, top = 66.dp, bottom = 27.dp)) {
			// Header
			Text(ui.title, fontSize = 44.sp, fontWeight = FontWeight.ExtraBold, color = MarqueeColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
			Spacer(Modifier.height(4.dp))
			Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
				ui.meta.forEachIndexed { index, part ->
					Text(part, fontSize = 12.sp, color = if (index == 0 && part.startsWith("★")) MarqueeColors.Text else MarqueeColors.Muted, fontWeight = if (index == 0) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
				}
				ui.pills.forEach { MetaPill(it) }
			}
			Spacer(Modifier.height(9.dp))
			Text(ui.description, fontSize = 13.sp, lineHeight = 19.sp, color = MarqueeColors.Text, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 500.dp))
			Spacer(Modifier.height(15.dp))
			// Actions: the wide primary, labelled secondaries, More
			Row(Modifier.onFocusChanged { if (it.hasFocus) zone = Zone.Actions }, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
				val down = Modifier.focusProperties { this.down = selectedTab }
				Pill(ui.primary.title, ui.primary.detail, down.focusRequester(primary), icon = R.drawable.ic_play, enabled = ui.primaryEnabled, wide = true, click = callbacks.primary)
				ui.actions.forEach { Pill(it.label, it.detail, down, icon = it.icon, click = it.run) }
				Pill("⋯", null, down.focusRequester(more), click = callbacks.more)
			}
			Spacer(Modifier.height(27.dp))
			// Season tabs: ←/→ switches the list in place
			Row(
				Modifier.horizontalScroll(rememberScrollState()).onFocusChanged { if (it.hasFocus) zone = Zone.Tabs },
				horizontalArrangement = Arrangement.spacedBy(7.dp),
			) {
				ui.tabs.forEach { tab ->
					val requester = remember(tab.number) { tabs.getOrPut(tab.number) { FocusRequester() } }
					SeasonTabView(tab, tab.number == ui.selectedSeason, Modifier.focusRequester(requester).focusProperties { up = primary; down = landing }) {
						if (tab.number != ui.selectedSeason) callbacks.selectSeason(tab.number)
					}
				}
			}
			Spacer(Modifier.height(4.dp))
			// Episodes: a compact list; the focused row's still on the right
			Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
				Column(
					Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).onFocusChanged { if (it.hasFocus) zone = Zone.Rows },
					verticalArrangement = Arrangement.spacedBy(0.dp),
				) {
					if (ui.loadingRows) Text("Loading episodes…", fontSize = 12.sp, color = MarqueeColors.Muted, modifier = Modifier.padding(10.dp))
					ui.rows.forEachIndexed { index, row ->
						val requester = remember(row.number) { rows.getOrPut(row.number) { FocusRequester() } }
						EpisodeRowView(
							row,
							Modifier.focusRequester(requester).then(if (index == 0) Modifier.focusProperties { up = selectedTab } else Modifier),
							onFocus = { focused = row },
							callbacks = callbacks,
						)
					}
				}
				val still = focused?.takeIf { it.season == ui.selectedSeason && ui.rows.contains(it) } ?: ui.rows.firstOrNull { it.number == ui.landing }
				if (still != null) Column(Modifier.width(280.dp)) {
					AsyncImage(
						model = still.stillUrl, contentDescription = null, contentScale = ContentScale.Crop,
						modifier = Modifier.fillMaxWidth().height(145.dp).clip(RoundedCornerShape(7.dp)).background(MarqueeColors.Surface),
					)
					Spacer(Modifier.height(6.dp))
					Text("S${still.season} E${still.number} · ${still.title}", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = MarqueeColors.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
					Text(still.caption, fontSize = 12.sp, color = MarqueeColors.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
				}
			}
		}

		if (sheet != null) Sheet(sheet, callbacks.closeSheet)
	}
}

private enum class Zone { Actions, Tabs, Rows }

@Composable
private fun MetaPill(label: String) = Text(
	label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MarqueeColors.Muted, maxLines = 1,
	modifier = Modifier.border(1.dp, MarqueeColors.Line, RoundedCornerShape(3.dp)).background(MarqueeColors.Surface2.copy(alpha = 0.6f), RoundedCornerShape(3.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
)

@Composable
private fun Pill(label: String, detail: String?, modifier: Modifier = Modifier, icon: Int? = null, enabled: Boolean = true, wide: Boolean = false, click: () -> Unit) {
	ButtonBase(onClick = click, modifier = modifier.height(36.dp), enabled = enabled, shape = PillShape) {
		Row(
			Modifier.align(Alignment.Center).padding(horizontal = if (label == "⋯") 13.dp else 15.dp).then(if (wide) Modifier.widthIn(min = 120.dp) else Modifier),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(8.dp),
		) {
			if (icon != null) Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(if (wide) 13.dp else 12.dp))
			Column(verticalArrangement = Arrangement.Center) {
				Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
				if (detail != null) Text(detail, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 260.dp))
			}
		}
	}
}

@Composable
private fun SeasonTabView(tab: SeasonTab, selected: Boolean, modifier: Modifier, focus: () -> Unit) {
	val source = remember { MutableInteractionSource() }
	val focused by source.collectIsFocusedAsState()
	LaunchedEffect(focused) { if (focused) focus() }
	Box(
		modifier
			.combinedClickable(interactionSource = source, indication = null, onClick = focus)
			// Focus gets the pill fill; the selected season keeps the accent bar
			.background(if (focused) Color(0x38FFFFFF) else Color.Transparent, PillShape)
			.then(if (focused) Modifier.border(2.dp, Ring, PillShape) else Modifier)
			.padding(start = 13.dp, end = 13.dp, top = 5.dp, bottom = 3.dp),
	) {
		// Intrinsic width: in the scrolling row fillMaxWidth alone would have no bound and draw no bar
		Column(Modifier.width(IntrinsicSize.Max)) {
			Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
				Text(tab.name, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = if (selected || focused) MarqueeColors.Text else MarqueeColors.Muted, maxLines = 1)
				Text(tab.caption, fontSize = 12.sp, color = if (selected || focused) MarqueeColors.Text else MarqueeColors.Muted, maxLines = 1)
			}
			Spacer(Modifier.height(4.dp))
			Box(Modifier.fillMaxWidth().height(2.dp).background(if (selected) MarqueeColors.Accent else Color.Transparent, RoundedCornerShape(1.dp)))
		}
	}
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EpisodeRowView(row: EpisodeRow, modifier: Modifier, onFocus: () -> Unit, callbacks: SeriesPageCallbacks) {
	val source = remember { MutableInteractionSource() }
	val focused by source.collectIsFocusedAsState()
	LaunchedEffect(focused) { if (focused) onFocus() }
	Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
		Row(
			modifier
				.weight(1f)
				.onPreviewKeyEvent { event ->
					// Menu opens the episode panel; long-press does the same
					if (event.key == Key.Menu && event.type == KeyEventType.KeyUp) { callbacks.panel(row); true } else false
				}
				.combinedClickable(interactionSource = source, indication = null, onClick = { callbacks.play(row) }, onLongClick = { callbacks.panel(row) })
				.height(26.dp)
				.background(if (focused) Color(0x24FFFFFF) else if (row.state == EpisodeState.UpNext || row.state == EpisodeState.InProgress) Color(0x14FFFFFF) else Color.Transparent, RowShape)
				.then(if (focused) Modifier.border(2.dp, Ring, RowShape) else Modifier)
				.padding(horizontal = 10.dp),
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(11.dp),
		) {
			Text("${row.number}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MarqueeColors.Muted, modifier = Modifier.width(22.dp))
			Text(row.title, fontSize = 12.sp, color = if (row.state == EpisodeState.Watched) MarqueeColors.Muted else MarqueeColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
			StateText(row)
		}
		if (row.download) SmallPill("Download") { callbacks.download(row) }
	}
}

@Composable
private fun RowScope.StateText(row: EpisodeRow) {
	val color = when (row.state) {
		EpisodeState.UpNext -> MarqueeColors.Accent
		EpisodeState.InProgress -> MarqueeColors.Accent
		else -> MarqueeColors.Muted
	}
	val mark = if (row.state == EpisodeState.Watched) "✓ " else ""
	Text(mark + row.stateLabel, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = color, maxLines = 1)
}

@Composable
private fun SmallPill(label: String, click: () -> Unit) {
	ButtonBase(onClick = click, modifier = Modifier.height(22.dp), shape = PillShape) {
		Row(Modifier.align(Alignment.Center).padding(horizontal = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
			Icon(painterResource(R.drawable.ic_download), contentDescription = null, modifier = Modifier.size(10.dp))
			Text(label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
		}
	}
}

/** The glass side sheet on the right; Back closes it. */
@Composable
private fun Sheet(sheet: SheetUi, close: () -> Unit) {
	val first = remember { FocusRequester() }
	BackHandler(onBack = close)
	LaunchedEffect(sheet.title, sheet.actions.size) { runCatching { first.requestFocus() } }
	Box(Modifier.fillMaxSize().background(Color(0x66000000))) {
		Column(
			Modifier
				.align(Alignment.CenterEnd)
				.width(420.dp)
				.fillMaxHeight()
				.background(Color(0xF0121826))
				.border(1.dp, MarqueeColors.GlassEdge)
				.verticalScroll(rememberScrollState())
				.padding(start = 24.dp, end = Edge, top = 27.dp, bottom = 27.dp),
			verticalArrangement = Arrangement.spacedBy(7.dp),
		) {
			Text(sheet.title, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, color = MarqueeColors.Text, maxLines = 2, overflow = TextOverflow.Ellipsis)
			if (sheet.info.isNotBlank()) Text(sheet.info, fontSize = 12.sp, color = MarqueeColors.Muted)
			Spacer(Modifier.size(4.dp))
			sheet.actions.forEachIndexed { index, action ->
				val edges = Modifier.focusProperties {
					left = FocusRequester.Cancel
					right = FocusRequester.Cancel
					if (index == 0) up = FocusRequester.Cancel
					if (index == sheet.actions.lastIndex) down = FocusRequester.Cancel
				}
				ButtonBase(onClick = action.run, modifier = edges.then(if (index == 0) Modifier.focusRequester(first) else Modifier).fillMaxWidth().height(34.dp), shape = PillShape) {
					Row(Modifier.align(Alignment.CenterStart).padding(horizontal = 15.dp), verticalAlignment = Alignment.CenterVertically) {
						Text(action.label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
						if (action.detail != null) Text("  ${action.detail}", fontSize = 12.sp, maxLines = 1)
					}
				}
			}
			if (sheet.overview.isNotBlank()) {
				Spacer(Modifier.size(6.dp))
				Text(sheet.overview, fontSize = 13.sp, lineHeight = 19.sp, color = MarqueeColors.Text)
			}
			sheet.cast?.let { Text("Cast · $it", fontSize = 12.sp, lineHeight = 18.sp, color = MarqueeColors.Muted) }
		}
	}
}
