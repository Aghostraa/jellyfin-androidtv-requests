package org.jellyfin.androidtv.ui.requests

import java.net.Inet4Address

internal data class WakeRoute(val address: Inet4Address, val prefixLength: Int, val excluded: Boolean = false)

/** Match the most specific IPv4 route, including explicit VPN route exclusions. */
internal object WakeRouting {
	fun capturedByVpn(target: Inet4Address, routes: List<WakeRoute>): Boolean {
		fun value(address: Inet4Address) = address.address.fold(0) { result, byte -> (result shl 8) or (byte.toInt() and 255) }
		val route = routes.filter { route ->
			if (route.prefixLength !in 0..32) return@filter false
			val mask = if (route.prefixLength == 0) 0 else -1 shl (32 - route.prefixLength)
			(value(target) and mask) == (value(route.address) and mask)
		}.maxByOrNull { it.prefixLength }
		return route != null && !route.excluded
	}
}
