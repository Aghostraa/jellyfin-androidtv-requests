package org.jellyfin.androidtv.ui.requests

import android.text.format.Formatter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import org.jellyfin.androidtv.ui.composable.rememberTypeOnOk
import org.jellyfin.androidtv.ui.composable.typeOnOk
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.MarqueeColors
import org.jellyfin.androidtv.ui.base.ProvideTextStyle
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.base.button.ButtonBase
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import org.jellyfin.androidtv.ui.composable.item.ItemCard
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbarActiveButton
import org.jellyfin.sdk.model.api.BaseItemDto

@Composable
internal fun RequestTheme(content: @Composable () -> Unit) {
	JellyfinTheme {
		ProvideTextStyle(JellyfinTheme.typography.default.copy(
			color = JellyfinTheme.colorScheme.onBackground, fontSize = 16.sp, lineHeight = 24.sp,
		), content)
	}
}

/** The Requests pages the toolbar opens directly; every other page is a level below one of them. */
internal val RequestTopLevelPages = setOf("explore", "search", "downloads", "collections")

/** Which toolbar button stays lit on a Requests page. */
internal fun toolbarButtonFor(page: String): MainToolbarActiveButton = when (page) {
	"explore", "search", "detail", "person" -> MainToolbarActiveButton.Explore
	"downloads", "player" -> MainToolbarActiveButton.Downloads
	"collections", "directors", "library-item", "library-subtitles", "cleanup" -> MainToolbarActiveButton.Library
	else -> MainToolbarActiveButton.None
}

/** Widen a row by [edge] on both sides so it scrolls out to the screen edge past the page padding. */
internal fun Modifier.bleed(edge: Dp): Modifier = layout { measurable, constraints ->
	val extra = edge.roundToPx()
	val wide = if (constraints.hasBoundedWidth) constraints.maxWidth + 2 * extra else constraints.maxWidth
	val placeable = measurable.measure(constraints.copy(minWidth = wide, maxWidth = wide))
	layout(constraints.maxWidth, placeable.height) { placeable.place(-extra, 0) }
}

/** A sub-page's way out: Back (one level up) and where you are. */
@Composable
internal fun RequestNavigation(page: String, first: FocusRequester, back: () -> Unit) {
	Row(
		Modifier.fillMaxWidth().padding(horizontal = 48.dp, vertical = 14.dp),
		horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically,
	) {
		Action("‹ Back", Modifier.focusRequester(first), click = back)
		Text(
			requestPageTitle(page),
			color = MarqueeColors.Text, fontSize = 20.sp, fontWeight = FontWeight.Bold,
		)
	}
}

internal fun requestPageTitle(page: String): String = when (page) {
	"person" -> "Filmography"
	"cleanup" -> "Movie cleanup"
	"directors" -> "Directors"
	"library-subtitles" -> "Subtitles"
	"settings" -> "Download bridge"
	"power" -> "Server"
	"detail" -> "Explore"
	"library-item" -> "My library"
	"player" -> "Downloads"
	else -> "Explore"
}

@Composable
internal fun Heading(label: String) = Text(
	label, fontSize = 22.sp, fontWeight = FontWeight.SemiBold,
	color = JellyfinTheme.colorScheme.listHeader, modifier = Modifier.padding(bottom = 8.dp),
)

/** A filter chip: the selected one keeps a brighter fill and an accent ring, apart from the focus gradient. */
@Composable
internal fun Chip(label: String, selected: Boolean, modifier: Modifier = Modifier, click: () -> Unit) {
	val colors = JellyfinTheme.colorScheme
	Button(
		onClick = click,
		modifier = modifier.defaultMinSize(minHeight = 44.dp)
			.then(if (selected) Modifier.border(2.dp, MarqueeColors.Accent, RoundedCornerShape(50)) else Modifier)
			.semantics { this.selected = selected },
		colors = ButtonDefaults.colors(containerColor = if (selected) colors.buttonActive else colors.button, contentColor = colors.onButton),
	) {
		Text(if (selected) "✓ $label" else label, maxLines = 1)
	}
}

@Composable
internal fun Action(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, click: () -> Unit) {
	Button(onClick = click, modifier = modifier.defaultMinSize(minHeight = 44.dp), enabled = enabled) {
		Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis)
	}
}

@Composable
internal fun PosterCard(
	title: String, metadata: String, image: String?, owned: Boolean, metadataLines: Int = 1, modifier: Modifier = Modifier, open: () -> Unit,
) {
	var focused by remember { mutableStateOf(false) }
	val colors = JellyfinTheme.colorScheme
	// Pick A: the white ring sits around the art only, a small gap out; the caption stays plain text below
	ButtonBase(
		onClick = open,
		modifier = modifier.width(144.dp).onFocusChanged { focused = it.isFocused },
		shape = RoundedCornerShape(12.dp),
		colors = ButtonDefaults.colors(
			containerColor = Color.Transparent, focusedContainerColor = Color.Transparent,
			contentColor = colors.onBackground, focusedContentColor = colors.onBackground,
		),
	) {
		Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
			Box(
				Modifier.border(3.dp, if (focused) Color.White else Color.Transparent, RoundedCornerShape(12.dp)).padding(5.dp),
			) {
				ItemCard(Modifier.fillMaxWidth().aspectRatio(2f / 3f), image = {
					if (image == null) Text(title, Modifier.align(Alignment.Center).padding(12.dp), maxLines = 4)
					else AsyncImage(image, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
				}, overlay = if (owned) ({
					Text("In library", Modifier.align(Alignment.TopStart).padding(6.dp)
						.clip(RoundedCornerShape(4.dp)).background(colors.scrim).padding(horizontal = 6.dp, vertical = 2.dp),
						color = colors.onBackground, fontSize = 11.sp)
				}) else null)
			}
			Text(
				title, Modifier.padding(horizontal = 5.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
				fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
				color = if (focused) MarqueeColors.Text else MarqueeColors.Muted,
			)
			Text(
				metadata, Modifier.padding(horizontal = 5.dp), color = colors.listCaption, fontSize = 12.sp,
				maxLines = metadataLines, overflow = TextOverflow.Ellipsis,
			)
		}
	}
}

/** One request in a status list: its title, details and a coloured state pill. Focusable so D-pad can scroll the list. */
@Composable
internal fun StatusRow(title: String, state: String, detail: String) {
	var focused by remember { mutableStateOf(false) }
	val tone = when (state) {
		"complete", "ready", "existing" -> MarqueeColors.Accent
		"review", "failed", "error" -> MarqueeColors.Danger
		else -> MarqueeColors.Muted
	}
	val shape = RoundedCornerShape(14.dp)
	Row(
		Modifier.fillMaxWidth().onFocusChanged { focused = it.isFocused }.focusable()
			.clip(shape).background(if (focused) MarqueeColors.Surface3 else MarqueeColors.Surface)
			.border(3.dp, if (focused) Color.White else Color.Transparent, shape)
			.padding(horizontal = 20.dp, vertical = 12.dp),
		verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
	) {
		Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
			Text(title, color = MarqueeColors.Text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
			if (detail.isNotBlank()) Text(detail, color = MarqueeColors.Muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
		}
		Text(
			state.replaceFirstChar { it.uppercase() },
			Modifier.clip(RoundedCornerShape(999.dp)).background(tone.copy(alpha = 0.16f)).padding(horizontal = 12.dp, vertical = 4.dp),
			color = tone, fontSize = 13.sp, fontWeight = FontWeight.Bold,
		)
	}
}

@Composable
internal fun TitleShelf(
	label: String, titles: List<CatalogTitle>, index: List<BaseItemDto>,
	claimFocus: (String) -> Boolean = { false },
	open: (CatalogTitle) -> Unit,
) {
	if (titles.isEmpty()) return
	Column {
		Heading(label)
		LazyRow(
			Modifier.bleed(48.dp).focusRestorer().focusGroup(),
			contentPadding = PaddingValues(horizontal = 48.dp, vertical = 4.dp),
			horizontalArrangement = Arrangement.spacedBy(12.dp),
		) {
			items(titles.distinctBy { it.identity }, key = { it.identity }) { title ->
				val metadata = listOfNotNull(title.year?.toString(), if (title.kind == "series") "Series" else "Movie",
					if (title.voteCount > 0) "★ ${"%.1f".format(title.rating)}" else null).joinToString(" · ")
				// Back from a title lands on the card that opened it (Back = one level up, focus kept)
				val requester = remember { FocusRequester() }
				PosterCard(title.title, metadata, title.posterUrl, index.owned(title) != null, modifier = Modifier.focusRequester(requester)) { open(title) }
				LaunchedEffect(title.identity) { if (claimFocus(title.identity)) requester.requestFocus() }
			}
		}
	}
}

@Composable
internal fun CatalogHero(title: CatalogTitle) {
	val colors = JellyfinTheme.colorScheme
	Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.surface)) {
		title.backdropUrl?.let { url ->
			AsyncImage(url, contentDescription = null, modifier = Modifier.matchParentSize(), contentScale = ContentScale.Crop)
		}
		Box(Modifier.matchParentSize().background(Brush.horizontalGradient(listOf(colors.background, colors.background.copy(alpha = .95f), colors.background.copy(alpha = .65f)))))
		Row(Modifier.padding(24.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
			ItemCard(Modifier.width(112.dp).aspectRatio(2f / 3f), image = {
				AsyncImage(title.posterUrl, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
			})
			Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
				Text(title.title, fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
				Text(listOfNotNull(title.year?.toString(), if (title.kind == "series") "Series" else "Movie",
					if (title.voteCount > 0) "★ ${"%.1f".format(title.rating)} TMDB" else null,
					title.externalRatings?.rottenTomatoes?.let { "Critics $it%" }).joinToString(" · "),
					color = colors.listCaption, fontSize = 14.sp)
				if (title.genres.isNotEmpty()) Text(title.genres.joinToString(" · "), fontSize = 14.sp, color = colors.listCaption)
				if (title.overview.isNotBlank()) Text(title.overview, maxLines = 4, overflow = TextOverflow.Ellipsis, fontSize = 15.sp, lineHeight = 22.sp)
			}
		}
	}
}

@Composable
internal fun TransferCard(transfer: Transfer, watch: () -> Unit) {
	val colors = JellyfinTheme.colorScheme
	val context = LocalContext.current
	val fraction = if (transfer.totalBytes > 0) (transfer.downloadedBytes.toDouble() / transfer.totalBytes).coerceIn(0.0, 1.0).toFloat() else 0f
	val animatedFraction by animateFloatAsState(fraction, label = "downloadProgress")
	Column(
		Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(colors.surface).padding(20.dp).focusGroup(),
		verticalArrangement = Arrangement.spacedBy(10.dp),
	) {
		Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
			Column(Modifier.weight(1f)) {
				Text(transfer.displayTitle, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
				Text(listOfNotNull(transfer.episodeLabel, if (transfer.canWatch) "Ready to play" else if (transfer.status == "downloading") "Buffering" else transfer.status.replaceFirstChar { it.uppercase() }).joinToString(" · "),
					color = colors.listCaption, fontSize = 13.sp)
			}
			if (transfer.canWatch && transfer.playbackId != null) Action("▶ Watch now", click = watch)
		}
		Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(colors.seekbarBuffer.copy(alpha = .25f))) {
			Box(Modifier.fillMaxWidth(animatedFraction).height(4.dp).background(colors.rangeControlFill))
		}
		Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
			Text("${Formatter.formatFileSize(context, transfer.downloadedBytes)} / ${Formatter.formatFileSize(context, transfer.totalBytes)}", color = colors.listCaption, fontSize = 13.sp)
			if (!transfer.canWatch) transfer.minimumWatchPercent?.let { threshold ->
				val buffer = if (transfer.totalBytes > 0) ((transfer.bufferedBytes ?: 0) * 100.0 / transfer.totalBytes).toInt() else 0
				Text("Buffer $buffer% · ready at $threshold%", color = colors.listCaption, fontSize = 13.sp)
			}
		}
	}
}

@Composable
internal fun Entry(value: String, change: (String) -> Unit, label: String, password: Boolean = false, number: Boolean = false) {
	var focused by remember { mutableStateOf(false) }
	val colors = JellyfinTheme.colorScheme
	val focusManager = LocalFocusManager.current
	val shape = RoundedCornerShape(12.dp)
	val typeOnOk = rememberTypeOnOk()
	BasicTextField(
		value, change, readOnly = !typeOnOk.typing, modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
			.onFocusChanged { focused = it.isFocused }.semantics { contentDescription = label }
			// The keyboard opens on OK, not on D-pad focus
			.typeOnOk(typeOnOk)
			// A single-line field has nowhere to go up or down: hand those keys back to focus search
			.onPreviewKeyEvent { event ->
				val direction = when (event.key) {
					Key.DirectionUp -> FocusDirection.Up
					Key.DirectionDown -> FocusDirection.Down
					else -> null
				}
				if (direction == null) false
				else {
					if (event.type == KeyEventType.KeyDown) focusManager.moveFocus(direction)
					true
				}
			}
			.clip(shape).background(MarqueeColors.Glass)
			.border(if (focused) 2.dp else 1.dp, if (focused) MarqueeColors.Text else MarqueeColors.GlassEdge, shape)
			.padding(horizontal = 16.dp, vertical = 12.dp),
		singleLine = true, textStyle = JellyfinTheme.typography.default.copy(color = colors.onBackground, fontSize = 16.sp),
		cursorBrush = SolidColor(colors.onBackground),
		keyboardOptions = KeyboardOptions(keyboardType = when {
			password -> KeyboardType.Password
			number -> KeyboardType.Number
			else -> KeyboardType.Text
		}),
		visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
		decorationBox = { field -> if (value.isEmpty()) Text(label, color = colors.listCaption); field() },
	)
}
