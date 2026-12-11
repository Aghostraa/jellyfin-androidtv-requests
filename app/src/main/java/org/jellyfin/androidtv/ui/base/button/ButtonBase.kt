package org.jellyfin.androidtv.ui.base.button

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.MarqueeColors
import org.jellyfin.androidtv.ui.base.ProvideTextStyle

private val FocusEasing = CubicBezierEasing(0.2f, 0.8f, 0.2f, 1f)
private const val FOCUS_SCALE = 1.04f
private const val PRESSED_SCALE = 0.98f
private const val FOCUS_MILLIS = 180

/** The focused button fill: iris to lagoon, at 135 degrees. */
val FocusGradient: Brush = Brush.linearGradient(listOf(MarqueeColors.FocusIris, MarqueeColors.FocusLagoon))

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ButtonBase(
	onClick: () -> Unit,
	modifier: Modifier = Modifier,
	onLongClick: (() -> Unit)? = null,
	enabled: Boolean = true,
	shape: Shape = ButtonDefaults.Shape,
	colors: ButtonColors = ButtonDefaults.colors(),
	interactionSource: MutableInteractionSource? = null,
	content: @Composable BoxScope.() -> Unit
) {
	@Suppress("NAME_SHADOWING")
	val interactionSource = interactionSource ?: remember { MutableInteractionSource() }
	val focused by interactionSource.collectIsFocusedAsState()
	val pressed by interactionSource.collectIsPressedAsState()

	val themeColors = JellyfinTheme.colorScheme
	// Buttons that keep the theme's focus colour get the gradient pill; custom styled ones keep their own look
	val themedFocus = colors.focusedContainerColor == themeColors.buttonFocused
	val active = enabled && (focused || pressed)
	val gradient = active && themedFocus
	val glass = !active && enabled && colors.containerColor == themeColors.button && colors.containerColor.alpha > 0f

	val colors = when {
		!enabled -> colors.disabledContainerColor to colors.disabledContentColor
		pressed -> colors.focusedContainerColor to colors.focusedContentColor
		focused -> colors.focusedContainerColor to colors.focusedContentColor
		else -> colors.containerColor to colors.contentColor
	}

	val scale by animateFloatAsState(
		targetValue = when {
			pressed && themedFocus -> PRESSED_SCALE
			gradient -> FOCUS_SCALE
			else -> 1f
		},
		animationSpec = tween(FOCUS_MILLIS, easing = FocusEasing),
		label = "ButtonFocusScale",
	)

	ProvideTextStyle(value = JellyfinTheme.typography.default.copy(fontSize = 14.sp, color = colors.second)) {
		Box(
			modifier = modifier
				.combinedClickable(
					interactionSource = interactionSource,
					indication = null,
					enabled = enabled,
					role = Role.Button,
					onClick = onClick,
					onLongClick = onLongClick,
				)
				.graphicsLayer {
					scaleX = scale
					scaleY = scale
				}
				.then(
					if (gradient) Modifier
						.shadow(12.dp, shape, ambientColor = MarqueeColors.FocusGlow, spotColor = MarqueeColors.FocusGlow)
						.background(FocusGradient, shape)
					else Modifier.background(colors.first, shape)
				)
				.then(if (glass) Modifier.border(1.dp, MarqueeColors.GlassEdge, shape) else Modifier)
				.clip(shape),
			content = content,
		)
	}
}
