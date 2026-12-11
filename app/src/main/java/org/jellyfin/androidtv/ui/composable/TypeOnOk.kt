package org.jellyfin.androidtv.ui.composable

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalSoftwareKeyboardController

/** What a key does on a text field whose keyboard opens on OK. */
enum class TypeOnOkKey { Pass, Consume, StartTyping }

fun typeOnOkKey(typing: Boolean, key: Key, type: KeyEventType): TypeOnOkKey = when {
	typing -> TypeOnOkKey.Pass
	key != Key.DirectionCenter && key != Key.Enter && key != Key.NumPadEnter -> TypeOnOkKey.Pass
	type == KeyEventType.KeyUp -> TypeOnOkKey.StartTyping
	else -> TypeOnOkKey.Consume
}

/**
 * A TV text field whose keyboard opens on OK, not when D-pad focus lands on it (S18). Until OK the field is read-only, so no
 * input session starts: TV keyboards such as T-IME show themselves on any input session, and then trap Up and Down.
 */
@Stable
class TypeOnOkState {
	var typing by mutableStateOf(false)
}

@Composable
fun rememberTypeOnOk(): TypeOnOkState {
	val state = remember { TypeOnOkState() }
	val keyboard = LocalSoftwareKeyboardController.current
	LaunchedEffect(state.typing) { if (state.typing) keyboard?.show() }
	return state
}

fun Modifier.typeOnOk(state: TypeOnOkState) = this
	.onFocusChanged { if (!it.isFocused) state.typing = false }
	.onPreviewKeyEvent { event ->
		when (typeOnOkKey(state.typing, event.key, event.type)) {
			TypeOnOkKey.Pass -> false
			TypeOnOkKey.Consume -> true
			TypeOnOkKey.StartTyping -> {
				state.typing = true
				true
			}
		}
	}
