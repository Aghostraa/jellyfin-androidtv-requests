package org.jellyfin.androidtv.ui.home

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.ui.base.MarqueeColors
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind

/** What the header says about a home item: a title, a line of facts and the summary. */
internal data class HomeHeaderText(val title: String, val facts: String, val overview: String?)

internal fun homeHeaderText(item: BaseItemDto?, fallbackTitle: String?): HomeHeaderText? {
	if (item == null) return fallbackTitle?.let { HomeHeaderText(it, "", null) }
	val episode = item.type == BaseItemKind.EPISODE
	val title = (if (episode) item.seriesName else null) ?: item.name ?: fallbackTitle ?: return null
	val facts = listOfNotNull(
		if (episode) listOfNotNull(
			item.parentIndexNumber?.let { "S$it" },
			item.indexNumber?.let { "E$it" },
		).joinToString(" ").takeIf { it.isNotBlank() } else null,
		if (episode) item.name else null,
		item.productionYear?.toString(),
		item.officialRating,
		item.communityRating?.let { "★ %.1f".format(it) },
		item.runTimeTicks?.let { ticks -> (ticks / 600_000_000L).takeIf { it > 0 }?.let { "$it min" } },
	).joinToString("  ·  ")
	return HomeHeaderText(title, facts, item.overview?.takeIf { it.isNotBlank() })
}

/** Pick A's scrim: the backdrop stays bright on the right, ink fades in from the left and from the bottom. */
fun Modifier.homeScrim(): Modifier = drawBehind {
	drawRect(
		Brush.horizontalGradient(
			0f to MarqueeColors.Background,
			0.28f to MarqueeColors.Background.copy(alpha = 0.88f),
			0.62f to MarqueeColors.Background.copy(alpha = 0.15f),
			1f to MarqueeColors.Background.copy(alpha = 0.3f),
		)
	)
	drawRect(
		Brush.verticalGradient(
			0.52f to Color.Transparent,
			0.97f to MarqueeColors.Background,
		)
	)
}

/** The focused item's row, title, facts and summary above the rows, over its artwork (S18 pick A). */
@Composable
fun HomeHeader(
	item: BaseRowItem?,
	rowName: String?,
	modifier: Modifier = Modifier,
) {
	val context = LocalContext.current
	val text = homeHeaderText(item?.baseItem, item?.getCardName(context))

	Box(
		modifier = modifier
			.fillMaxWidth()
			.height(176.dp),
	) {
		Crossfade(
			targetState = text to rowName,
			modifier = Modifier.fillMaxSize(),
			animationSpec = tween(180),
			label = "HomeHeader",
		) { (current, row) ->
			if (current != null) Column(
				modifier = Modifier
					.fillMaxHeight()
					.padding(start = 48.dp, bottom = 4.dp)
					.width(560.dp),
				verticalArrangement = Arrangement.spacedBy(6.dp, Alignment.Bottom),
				horizontalAlignment = Alignment.Start,
			) {
				if (!row.isNullOrBlank()) Text(
					text = row,
					color = MarqueeColors.Accent,
					fontSize = 11.sp,
					fontWeight = FontWeight.Bold,
					maxLines = 1,
				)
				Text(
					text = current.title,
					color = MarqueeColors.Text,
					fontSize = 44.sp,
					lineHeight = 46.sp,
					fontWeight = FontWeight.ExtraBold,
					letterSpacing = (-0.02).em,
					maxLines = 1,
					overflow = TextOverflow.Ellipsis,
				)
				if (current.facts.isNotBlank()) Text(
					text = current.facts,
					color = MarqueeColors.Text,
					fontSize = 14.sp,
					fontWeight = FontWeight.SemiBold,
					maxLines = 1,
					overflow = TextOverflow.Ellipsis,
				)
				current.overview?.let { overview ->
					Text(
						text = overview,
						color = MarqueeColors.Muted,
						fontSize = 13.sp,
						lineHeight = 19.sp,
						maxLines = 2,
						overflow = TextOverflow.Ellipsis,
					)
				}
			}
		}
	}
}
