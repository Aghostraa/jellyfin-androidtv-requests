package org.jellyfin.androidtv.ui.requests

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.RouteInfo
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jellyfin.androidtv.BuildConfig
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.SocketException
import java.util.UUID
import java.util.concurrent.TimeUnit

internal object ServerWake {
	private var attemptedAt = 0L
	val configured get() = BuildConfig.REQUESTS_WAKE_MAC.isNotBlank() && BuildConfig.REQUESTS_WAKE_BROADCAST.isNotBlank()
	fun automatic(context: Context) = context.getSharedPreferences("server-power", Context.MODE_PRIVATE).getBoolean("auto-wake", true)

	/** This public server-info endpoint needs neither a Jellyfin session nor a bridge key. */
	suspend fun isOnline(): Boolean = withContext(Dispatchers.IO) {
		if (BuildConfig.REQUESTS_JELLYFIN_URL.isBlank()) return@withContext false
		val request = Request.Builder().url(BuildConfig.REQUESTS_JELLYFIN_URL.trimEnd('/') + "/System/Info/Public").build()
		try {
			OkHttpClient.Builder().callTimeout(2, TimeUnit.SECONDS).build().newCall(request).execute().use { it.isSuccessful }
		} catch (e: kotlinx.coroutines.CancellationException) {
			throw e
		} catch (_: Exception) { false }
	}

	fun allowNextWake() = synchronized(this) { attemptedAt = 0L }

	fun magicPacket(mac: String): ByteArray {
		require(Regex("([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}").matches(mac)) { "Enter a valid Ethernet MAC address." }
		val address = mac.split(':').map { it.toInt(16).toByte() }.toByteArray()
		return ByteArray(6) { 0xff.toByte() } + ByteArray(16 * 6) { address[it % 6] }
	}

	suspend fun send(context: Context) = withContext(Dispatchers.IO) {
		val mac = BuildConfig.REQUESTS_WAKE_MAC
		val broadcast = BuildConfig.REQUESTS_WAKE_BROADCAST
		if (mac.isBlank() || broadcast.isBlank()) throw BridgeFailure("Wake-on-LAN has not been configured for this build.")
		val target = InetAddress.getByName(broadcast) as? Inet4Address
			?: throw BridgeFailure("Choose an IPv4 broadcast address.")
		val manager = context.getSystemService(ConnectivityManager::class.java)
		val network = manager.allNetworks.firstOrNull { candidate ->
			val capabilities = manager.getNetworkCapabilities(candidate) ?: return@firstOrNull false
			(capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || capabilities.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) &&
				!capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) &&
				manager.getLinkProperties(candidate)?.linkAddresses.orEmpty().any { link ->
					val local = link.address as? Inet4Address ?: return@any false
					val mask = -1 shl (32 - link.prefixLength)
					fun value(address: Inet4Address): Int = address.address.fold(0) { result, byte -> (result shl 8) or (byte.toInt() and 255) }
					link.prefixLength in 1..30 && (value(local) and mask) == (value(target) and mask) &&
						(value(target) or mask) == -1
				}
		} ?: throw BridgeFailure("Connect the TV to the server’s home network to wake it.")
		val vpns = manager.allNetworks.filter { manager.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
		val vpnCapturesWake = vpns.any { vpn ->
			val properties = manager.getLinkProperties(vpn) ?: return@any true
			WakeRouting.capturedByVpn(target, properties.routes.mapNotNull { route ->
				val address = route.destination.address as? Inet4Address ?: return@mapNotNull null
				WakeRoute(address, route.destination.prefixLength, route.type == RouteInfo.RTN_THROW)
			})
		}
		val bytes = magicPacket(mac)
		DatagramSocket().use { socket ->
			try {
				// Split-tunnel VPNs can deny explicit network binding while allowing normal LAN routing.
				// Leave the socket unbound only when the VPN routes exclude this LAN destination.
				if (vpns.isEmpty() || vpnCapturesWake) network.bindSocket(socket)
				socket.broadcast = true
				repeat(3) {
					socket.send(DatagramPacket(bytes, bytes.size, target, 9))
					delay(200)
				}
			} catch (_: SocketException) {
				throw BridgeFailure("Android blocked the local wake connection. Check that your VPN allows local network access, then try again.")
			}
		}
	}

	suspend fun onForeground(context: Context) {
		if (!configured || !automatic(context)) return
		val now = android.os.SystemClock.elapsedRealtime()
		synchronized(this) {
			if (now - attemptedAt < 60_000 && attemptedAt != 0L) return
			attemptedAt = now
		}
		try {
			val online = isOnline()
			if (!online) {
				send(context)
				Toast.makeText(context, "Waking your media server…", Toast.LENGTH_LONG).show()
			} else allowNextWake()
		} catch (e: kotlinx.coroutines.CancellationException) {
			throw e
		} catch (_: Exception) {
			// Manual Wake server provides an actionable error if the home LAN is unavailable.
		}
	}
}

@Serializable
internal data class PowerStatus(
	val available: Boolean,
	val busy: Boolean,
	val deadline: Double? = null,
	val message: String = "",
	val requestId: String? = null,
)

@Composable
internal fun ServerPowerScreen(context: Context, client: BridgeClient?, lifecycle: LifecycleOwner) {
	val preferences = remember { context.getSharedPreferences("server-power", Context.MODE_PRIVATE) }
	var autoWake by remember { mutableStateOf(preferences.getBoolean("auto-wake", true)) }
	var status by remember { mutableStateOf<PowerStatus?>(null) }
	var remaining by remember { mutableStateOf(0) }
	var confirm by remember { mutableStateOf(false) }
	val actions = rememberAction()
	val refresh = rememberAction()
	LaunchedEffect(client) {
		lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
			while (true) {
				if (client != null) refresh.execute { status = client.get("power/status") }
				remaining = status?.deadline?.let { ((it * 1000 - System.currentTimeMillis()) / 1000).toInt().coerceAtLeast(0) } ?: 0
				delay(2_000)
			}
		}
	}
	LazyColumn(contentPadding = PaddingValues(horizontal = 48.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
		item {
			Heading("Media server")
			Text("Wake your server when you open Jellyfin Requests, and put it to sleep when you are finished.")
		}
		item {
			Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
				Action("Wake server", enabled = !actions.busy) {
					actions.run { ServerWake.send(context); actions.message = "Wake packet sent. Allow up to a minute for the server to reconnect." }
				}
				Action(if (autoWake) "✓ Wake automatically" else "Wake automatically") {
					autoWake = !autoWake
					preferences.edit().putBoolean("auto-wake", autoWake).apply()
				}
			}
			actions.Status()
		}
		item {
			Column(Modifier.fillMaxWidth().background(JellyfinTheme.colorScheme.surface).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
				Heading("Sleep server")
				val current = status
				if (remaining > 0) {
					Text("Sleeping in $remaining seconds.")
					Action("Cancel sleep", enabled = !actions.busy) {
						val bridge = client ?: return@Action
						actions.run {
							status = bridge.post("power", buildJsonObject { put("action", "cancel"); put("request_id", UUID.randomUUID().toString()) })
						}
					}
				} else {
					Text(when {
						current?.busy == true -> "Finish or cancel active downloads before sleeping."
						current?.available == true -> "Sleep stops playback and server services. Opening the app will send a wake request."
						else -> "Connect to the server to use its sleep controls."
					})
					Action("Sleep server…", enabled = current?.available == true && !current.busy && !actions.busy) { confirm = true }
				}
				refresh.message?.let { Text(it) }
			}
		}
	}
	if (confirm) {
		Dialog(onDismissRequest = { confirm = false }) {
			RequestTheme {
				Column(Modifier.width(480.dp).background(JellyfinTheme.colorScheme.surface).padding(32.dp).focusGroup(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
					Heading("Put the server to sleep?")
					Text("Playback on all devices will stop. The server will sleep in 30 seconds, with time to cancel.")
					Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
						Action("Keep awake") { confirm = false }
						Action("Sleep in 30 seconds", enabled = !actions.busy) {
							val bridge = client ?: return@Action
							actions.run {
								status = bridge.post("power", buildJsonObject {
									put("action", "schedule")
									put("seconds", 30)
									put("request_id", UUID.randomUUID().toString())
								})
								ServerWake.allowNextWake()
								confirm = false
							}
						}
					}
					actions.Status()
				}
			}
		}
	}
}
