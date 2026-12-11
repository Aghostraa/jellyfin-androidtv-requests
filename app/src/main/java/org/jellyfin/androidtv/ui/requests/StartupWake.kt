package org.jellyfin.androidtv.ui.requests

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import org.jellyfin.androidtv.BuildConfig
import org.jellyfin.androidtv.ui.base.CircularProgressIndicator
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text

/** Wake and public health probes must finish before resuming authentication. */
internal suspend fun wakeBeforeSignIn(
	sendWake: suspend () -> Unit,
	serverAvailable: suspend () -> Boolean,
	onWaiting: (Int) -> Unit,
	onConnected: suspend () -> Unit,
	attempts: Int = 30,
	pause: suspend () -> Unit = { delay(2_000) },
): Boolean {
	sendWake()
	repeat(attempts) { attempt ->
		onWaiting(attempts - attempt)
		if (serverAvailable()) {
			onConnected()
			return true
		}
		if (attempt < attempts - 1) pause()
	}
	return false
}

internal data class StartupWakeStatus(val message: String, val busy: Boolean)

/** Available from StartupActivity, including a TV with no saved user or session. */
@Composable
internal fun StartupWakeDialog(
	status: StartupWakeStatus,
	onWake: () -> Unit,
	onRetry: () -> Unit,
	onDismiss: () -> Unit,
) {
	Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
		RequestTheme {
			val first = remember(status.busy) { FocusRequester() }
			Column(
				Modifier.width(560.dp).background(JellyfinTheme.colorScheme.surface, JellyfinTheme.shapes.medium)
					.padding(32.dp).focusGroup(), verticalArrangement = Arrangement.spacedBy(20.dp),
			) {
				Heading("Wake your media server")
				Text(BuildConfig.REQUESTS_JELLYFIN_NAME.ifBlank { "Configured Jellyfin server" })
				Text(status.message)
				Text("Wake works on your home network before signing in. Your saved account stays on this TV.")
				if (status.busy) CircularProgressIndicator(Modifier.size(32.dp))
				Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
					if (!status.busy) {
						Action("Wake server", Modifier.focusRequester(first), click = onWake)
						Action("Check connection", click = onRetry)
					}
					Action("Back to sign-in", if (status.busy) Modifier.focusRequester(first) else Modifier, click = onDismiss)
				}
				LaunchedEffect(status.busy) { first.requestFocus() }
			}
		}
	}
}
