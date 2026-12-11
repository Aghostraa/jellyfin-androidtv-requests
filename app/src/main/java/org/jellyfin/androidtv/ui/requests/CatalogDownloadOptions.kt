package org.jellyfin.androidtv.ui.requests

import android.app.AlertDialog
import android.text.format.Formatter
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.koin.android.ext.android.inject
import java.util.UUID

/** A file click submits immediately; the native detail page remains the only title page. */
internal suspend fun Fragment.chooseCatalogFile(title: CatalogTitle, watch: Boolean, season: Int? = null, episode: Int? = null, single: Boolean = false, skipEpisodes: List<Int> = emptyList(), findAvailable: Boolean = false) {
	val sessions by inject<SessionRepository>()
	val navigation by inject<NavigationRepository>()
	val session = sessions.currentSession.value ?: throw BridgeFailure("Sign in to Jellyfin first.")
	val prefs = RequestPreferences(requireContext(), "${session.serverId}/${session.userId}")
	if (prefs.read("pending") != null) throw BridgeFailure("Recover the pending request in Downloads first.")
	val client = BridgeClient(prefs.connection() ?: throw BridgeFailure("Connect the download bridge in Requests settings."))
	val offer = client.post<Offer>("catalog/availability", buildJsonObject {
		for ((key, value) in title.body()) put(key, value)
		put("find_available", findAvailable); season?.let { put("season", it) }; episode?.let { put("episode", it) }; put("scope", if (single) "single" else "rest"); put("skip_episodes", JsonArray(skipEpisodes.map(::JsonPrimitive)))
	})
	if (offer.options.isEmpty()) throw BridgeFailure("No available files for this episode or movie.")
	val labels = offer.options.map { "${it.resolution}p · ${it.encoding} · ${Formatter.formatFileSize(requireContext(), it.sizeBytes)}" }.toTypedArray()
	val dialog = AlertDialog.Builder(requireContext()).setTitle("${title.title}${season?.let { " · S${offer.season} E${offer.episode}" }.orEmpty()}${if (single) " · this episode" else if (season != null) " · to season end" else ""}")
	if (offer.requiresMatchConfirmation) dialog.setMessage("The source release year differs. Choose a file only if this is the correct title.")
	dialog.setItems(labels) { _, index ->
		viewLifecycleOwner.lifecycleScope.launch {
			try {
				if (prefs.read("pending") != null) throw BridgeFailure("Recover the pending request in Downloads first.")
				val id = UUID.randomUUID().toString()
				val payload = buildJsonObject {
					put("request_id", id); put("offer_id", offer.offerId); put("quality_id", offer.options[index].id)
					put("intent", if (watch) "watch" else "later"); put("confirm_source_match", offer.requiresMatchConfirmation)
				}
				prefs.write("title/$id", bridgeJson.encodeToString(title.copy(people = emptyList(), recommendations = emptyList())))
				prefs.savePending(payload)
				submitSaved(client, prefs, payload)
				navigation.navigate(Destinations.requests("downloads", if (watch) "$id:watch" else id))
			} catch (error: CancellationException) { throw error
			} catch (error: Exception) { Toast.makeText(requireContext(), error.message ?: "Could not queue download", Toast.LENGTH_LONG).show() }
		}
	}.setNegativeButton("Cancel", null).show()
}
