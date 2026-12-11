package org.jellyfin.androidtv.ui.requests

import android.text.format.Formatter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.ProvideTextStyle
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.base.button.ButtonBase
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import org.jellyfin.androidtv.ui.composable.item.ItemCard
import org.jellyfin.sdk.model.api.BaseItemDto

@Composable
internal fun RequestTheme(content: @Composable () -> Unit) {
	JellyfinTheme {
		ProvideTextStyle(JellyfinTheme.typography.default.copy(
			color = JellyfinTheme.colorScheme.onBackground, fontSize = 16.sp, lineHeight = 24.sp,
		), content)
	}
}

@Composable
internal fun RequestNavigation(page: String, first: FocusRequester, open: (String) -> Unit, back: () -> Unit) {
	val tabs = listOf("explore" to "Explore", "downloads" to "Downloads", "collections" to "My library", "settings" to "Settings", "power" to "Server")
	val topLevel = page in tabs.map { it.first }
	Row(
		Modifier.fillMaxWidth().padding(horizontal = 48.dp, vertical = 8.dp)
			.horizontalScroll(rememberScrollState()).focusGroup(),
		horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
	) {
		if (topLevel) {
			tabs.forEachIndexed { i, (route, title) ->
				Button(
					onClick = { open(route) },
					modifier = if (i == 0) Modifier.focusRequester(first) else Modifier,
					colors = ButtonDefaults.colors(
						containerColor = if (route == page) JellyfinTheme.colorScheme.buttonActive else Color.Transparent,
					),
				) { Text(title, fontWeight = if (route == page) FontWeight.SemiBold else FontWeight.Normal) }
			}
		} else {
			Action("‹ Back", Modifier.focusRequester(first), click = back)
			Text(
				if (page == "person") "Filmography" else if (page == "cleanup") "Movie cleanup" else if (page == "directors") "Directors" else if (page == "library-subtitles") "Subtitles" else "Explore",
				color = JellyfinTheme.colorScheme.listCaption, fontSize = 14.sp,
			)
		}
	}
}

@Composable
internal fun Heading(label: String) = Text(
	label, fontSize = 22.sp, fontWeight = FontWeight.SemiBold,
	color = JellyfinTheme.colorScheme.listHeader, modifier = Modifier.padding(bottom = 8.dp),
)

@Composable
internal fun Action(label: String, modifier: Modifier = Modifier, enabled: Boolean = true, click: () -> Unit) {
	Button(onClick = click, modifier = modifier.defaultMinSize(minHeight = 44.dp), enabled = enabled) {
		Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis)
	}
}

@Composable
internal fun PosterCard(title: String, metadata: String, image: String?, owned: Boolean, metadataLines: Int = 1, open: () -> Unit) {
	var focused by remember { mutableStateOf(false) }
	val scale by animateFloatAsState(if (focused) 1.04f else 1f, label = "posterFocus")
	val shape = RoundedCornerShape(10.dp)
	val colors = JellyfinTheme.colorScheme
	ButtonBase(
		onClick = open,
		modifier = Modifier.width(144.dp)
			.onFocusChanged { focused = it.isFocused }
			.graphicsLayer { scaleX = scale; scaleY = scale }
			.border(if (focused) 2.dp else 0.dp, if (focused) colors.onBackground else Color.Transparent, shape),
		shape = shape,
		colors = ButtonDefaults.colors(
			containerColor = Color.Transparent, focusedContainerColor = colors.surface,
			contentColor = colors.onBackground, focusedContentColor = colors.onBackground,
		),
	) {
		Column(Modifier.padding(4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
			ItemCard(Modifier.fillMaxWidth().aspectRatio(2f / 3f), image = {
				if (image == null) Text(title, Modifier.align(Alignment.Center).padding(12.dp), maxLines = 4)
				else AsyncImage(image, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
			}, overlay = if (owned) ({
				Text("In library", Modifier.align(Alignment.TopStart).padding(6.dp)
					.clip(RoundedCornerShape(4.dp)).background(colors.scrim).padding(horizontal = 6.dp, vertical = 2.dp),
					color = colors.onBackground, fontSize = 11.sp)
			}) else null)
			Text(title, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium, fontSize = 14.sp)
			Text(metadata, color = colors.listCaption, fontSize = 12.sp, maxLines = metadataLines, overflow = TextOverflow.Ellipsis)
		}
	}
}

@Composable
internal fun TitleShelf(label: String, titles: List<CatalogTitle>, index: List<BaseItemDto>, open: (CatalogTitle) -> Unit) {
	if (titles.isEmpty()) return
	Column {
		Heading(label)
		LazyRow(
			Modifier.focusRestorer().focusGroup(), contentPadding = PaddingValues(4.dp),
			horizontalArrangement = Arrangement.spacedBy(16.dp),
		) {
			items(titles.distinctBy { it.identity }, key = { it.identity }) { title ->
				val metadata = listOfNotNull(title.year?.toString(), if (title.kind == "series") "Series" else "Movie",
					if (title.voteCount > 0) "★ ${"%.1f".format(title.rating)}" else null).joinToString(" · ")
				PosterCard(title.title, metadata, title.posterUrl, index.owned(title) != null) { open(title) }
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
		Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(colors.surface).padding(20.dp).focusGroup(),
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
	val shape = RoundedCornerShape(8.dp)
	BasicTextField(
		value, change, modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
			.onFocusChanged { focused = it.isFocused }.semantics { contentDescription = label }
			.clip(shape).background(colors.surface).border(2.dp, if (focused) colors.onBackground else Color.Transparent, shape).padding(12.dp),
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
