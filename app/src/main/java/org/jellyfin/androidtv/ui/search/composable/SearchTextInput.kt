package org.jellyfin.androidtv.ui.search.composable

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.LocalTextStyle
import org.jellyfin.androidtv.ui.base.MarqueeColors
import org.jellyfin.androidtv.ui.base.ProvideTextStyle
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.composable.rememberTypeOnOk
import org.jellyfin.androidtv.ui.composable.typeOnOk

@Composable
fun SearchTextInput(
	query: String,
	onQueryChange: (query: String) -> Unit,
	onQuerySubmit: () -> Unit,
	modifier: Modifier = Modifier,
	placeholder: String? = null,
	// Explore (S18): the keyboard opens on OK, not on D-pad focus
	keyboardOnOk: Boolean = false,
) {
	val typeOnOk = rememberTypeOnOk()
	val interactionSource = remember { MutableInteractionSource() }
	val focused by interactionSource.collectIsFocusedAsState()

	val color = when {
		focused -> JellyfinTheme.colorScheme.inputFocused to JellyfinTheme.colorScheme.onInputFocused
		else -> JellyfinTheme.colorScheme.input to JellyfinTheme.colorScheme.onInput
	}

	ProvideTextStyle(
		LocalTextStyle.current.copy(
			color = color.second,
			fontSize = 16.sp,
		)
	) {
		val focusManager = LocalFocusManager.current
		BasicTextField(
			// A single-line field has nowhere to go up or down: hand those keys back to focus search
			readOnly = keyboardOnOk && !typeOnOk.typing,
			modifier = modifier.then(if (keyboardOnOk) Modifier.typeOnOk(typeOnOk) else Modifier).onPreviewKeyEvent { event ->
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
			},
			value = query,
			singleLine = true,
			interactionSource = interactionSource,
			onValueChange = { onQueryChange(it) },
			keyboardActions = KeyboardActions { onQuerySubmit() },
			keyboardOptions = KeyboardOptions.Default.copy(
				keyboardType = KeyboardType.Text,
				imeAction = ImeAction.Search,
				autoCorrectEnabled = true,
				// Note: Compose does not support a press to open functionality (yet?) or programmatic keyboard activation so we can only
				// use the show on focus behavior. Unfortunately this does not work great with some vendors like Amazon.
				// In addition, this boolean cannot be unset with the (stateless) BasicTextField implementation we're using
				showKeyboardOnFocus = true,
			),
			textStyle = LocalTextStyle.current,
			cursorBrush = SolidColor(MarqueeColors.Text),
			decorationBox = { innerTextField ->
				// S18: a glass pill, white edge when focused
				Row(
					verticalAlignment = Alignment.CenterVertically,
					modifier = Modifier
						.background(MarqueeColors.Glass, CircleShape)
						.border(if (focused) 2.dp else 1.dp, if (focused) MarqueeColors.Text else MarqueeColors.GlassEdge, CircleShape)
						.padding(horizontal = 20.dp, vertical = 12.dp)
				) {
					Icon(ImageVector.vectorResource(R.drawable.ic_search), contentDescription = null)
					Spacer(Modifier.width(12.dp))
					Box(Modifier.weight(1f)) {
						if (query.isEmpty() && placeholder != null) Text(placeholder, color = MarqueeColors.Muted, maxLines = 1)
						innerTextField()
					}
				}
			}
		)
	}
}
