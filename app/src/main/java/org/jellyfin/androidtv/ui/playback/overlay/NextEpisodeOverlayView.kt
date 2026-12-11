package org.jellyfin.androidtv.ui.playback.overlay

import android.content.Context
import android.util.AttributeSet
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.NEXTUP_TIMER_DISABLED
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.MarqueeColors
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.FocusGradient
import org.jellyfin.androidtv.ui.composable.AsyncImage
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.apiclient.itemImages
import org.jellyfin.androidtv.util.sdk.getDisplayName
import org.jellyfin.androidtv.util.sdk.start
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.MediaSegmentDto
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.koin.compose.koinInject
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/** Without a credits segment, the next-episode popup opens this long before the end. */
val NextEpisodeFallback: Duration = 30.seconds

/**
 * When the next-episode popup opens: where the server's credits (Outro segment) start, else [NextEpisodeFallback]
 * before the end. Null when neither is known, or the video is too short for the fallback.
 */
fun nextEpisodeTrigger(segments: List<MediaSegmentDto>, runtime: Duration?): Duration? =
	segments.filter { it.type == MediaSegmentType.OUTRO }.minOfOrNull { it.start }
		?: runtime?.takeIf { it > NextEpisodeFallback * 2 }?.minus(NextEpisodeFallback)

/**
 * The next-episode popup shown over the player when the credits start. It is driven by the player's key handler,
 * like [SkipOverlayView]: left/right choose between Play now and Dismiss, select runs the choice.
 */
class NextEpisodeOverlayView @JvmOverloads constructor(
	context: Context,
	attrs: AttributeSet? = null,
	defStyle: Int = 0,
) : AbstractComposeView(context, attrs, defStyle) {
	private val _item = MutableStateFlow<BaseItemDto?>(null)
	private val _playSelected = MutableStateFlow(true)

	/** Plays the next item of the queue. */
	var onPlayNow: Runnable? = null

	val visible: Boolean get() = _item.value != null

	fun show(item: BaseItemDto) {
		_playSelected.value = true
		_item.value = item
	}

	fun hide() {
		_item.value = null
	}

	fun selectPlayNow(play: Boolean) {
		_playSelected.value = play
	}

	fun activate() {
		val play = _playSelected.value
		hide()
		if (play) onPlayNow?.run()
	}

	@Composable
	override fun Content() {
		val item by _item.collectAsState()
		val playSelected by _playSelected.collectAsState()

		JellyfinTheme {
			NextEpisodePopup(
				item = item,
				playSelected = playSelected,
				onTimeout = {
					hide()
					onPlayNow?.run()
				},
			)
		}
	}
}

private val PopupEasing = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)

@Composable
private fun NextEpisodePopup(
	item: BaseItemDto?,
	playSelected: Boolean,
	onTimeout: () -> Unit,
) = Box(
	contentAlignment = Alignment.BottomEnd,
	modifier = Modifier
		.fillMaxSize()
		.padding(horizontal = 48.dp, vertical = 40.dp),
) {
	AnimatedVisibility(
		visible = item != null,
		enter = fadeIn(tween(220, easing = PopupEasing)) + slideInVertically(tween(220, easing = PopupEasing)) { it / 4 },
		exit = fadeOut(tween(160)) + slideOutVertically(tween(160)) { it / 4 },
	) {
		if (item != null) NextEpisodeCard(item, playSelected, onTimeout)
	}
}

@Composable
private fun NextEpisodeCard(
	item: BaseItemDto,
	playSelected: Boolean,
	onTimeout: () -> Unit,
) {
	val api = koinInject<ApiClient>()
	val userPreferences = koinInject<UserPreferences>()
	val context = LocalContext.current
	val timeout = remember { userPreferences[UserPreferences.nextUpTimeout] }
	var secondsLeft by remember(item) { mutableIntStateOf(timeout / 1000) }

	// The countdown runs while Play now is chosen, as upstream's next-up timer stops when focus leaves its button
	LaunchedEffect(item, playSelected) {
		if (timeout == NEXTUP_TIMER_DISABLED || !playSelected) return@LaunchedEffect
		secondsLeft = (timeout / 1000).coerceAtLeast(1)
		while (secondsLeft > 0) {
			delay(1.seconds)
			secondsLeft--
		}
		onTimeout()
	}

	val shape = RoundedCornerShape(18.dp)
	Row(
		modifier = Modifier
			.width(620.dp)
			.shadow(24.dp, shape)
			.clip(shape)
			.background(MarqueeColors.Surface.copy(alpha = 0.94f))
			.border(1.dp, MarqueeColors.GlassEdge, shape)
			.padding(14.dp),
		horizontalArrangement = Arrangement.spacedBy(18.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		val still = item.itemImages[ImageType.PRIMARY]
		Box(
			Modifier
				.width(220.dp)
				.aspectRatio(16f / 9f)
				.clip(RoundedCornerShape(10.dp))
				.background(MarqueeColors.Surface2)
		) {
			if (still != null) AsyncImage(
				modifier = Modifier.fillMaxSize(),
				url = still.getUrl(api),
				blurHash = still.blurHash,
				aspectRatio = 16f / 9f,
			)
		}

		Column(
			modifier = Modifier.weight(1f),
			verticalArrangement = Arrangement.spacedBy(6.dp),
		) {
			Text(
				text = if (timeout != NEXTUP_TIMER_DISABLED && playSelected) "Next episode in $secondsLeft s" else "Next episode",
				color = MarqueeColors.Muted,
				fontSize = 14.sp,
				fontWeight = FontWeight.SemiBold,
			)
			Text(
				text = item.getDisplayName(context),
				color = MarqueeColors.Text,
				fontSize = 20.sp,
				fontWeight = FontWeight.Bold,
				maxLines = 2,
				overflow = TextOverflow.Ellipsis,
			)
			Row(
				modifier = Modifier.padding(top = 8.dp),
				horizontalArrangement = Arrangement.spacedBy(10.dp),
			) {
				PopupButton("▶  Play now", selected = playSelected)
				PopupButton("Dismiss", selected = !playSelected)
			}
		}
	}
}

/** A pill drawn like the app's buttons: the focus gradient when chosen, frosted glass otherwise. */
@Composable
private fun PopupButton(label: String, selected: Boolean) = Box(
	modifier = Modifier
		.scale(if (selected) 1.04f else 1f)
		.then(
			if (selected) Modifier
				.shadow(12.dp, CircleShape, ambientColor = MarqueeColors.FocusGlow, spotColor = MarqueeColors.FocusGlow)
				.background(FocusGradient, CircleShape)
			else Modifier
				.background(MarqueeColors.Glass, CircleShape)
				.border(1.dp, MarqueeColors.GlassEdge, CircleShape)
		)
		.padding(horizontal = 20.dp, vertical = 10.dp),
) {
	Text(
		text = label,
		color = if (selected) MarqueeColors.OnFocus else MarqueeColors.Text,
		fontSize = 16.sp,
		fontWeight = FontWeight.Bold,
	)
}
