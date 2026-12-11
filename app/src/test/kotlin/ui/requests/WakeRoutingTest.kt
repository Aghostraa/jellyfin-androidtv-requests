package org.jellyfin.androidtv.ui.requests

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.net.Inet4Address
import java.net.InetAddress

class WakeRoutingTest : FunSpec({
	fun address(value: String) = InetAddress.getByName(value) as Inet4Address
	val broadcast = address("192.168.1.255")
	test("Tailscale peer routes leave home broadcast to normal local routing") {
		WakeRouting.capturedByVpn(broadcast, listOf(
			WakeRoute(address("100.64.10.20"), 32), WakeRoute(address("100.100.100.100"), 32),
		)) shouldBe false
	}
	test("an exit node or overlapping subnet cannot silently capture the wake packet") {
		WakeRouting.capturedByVpn(broadcast, listOf(WakeRoute(address("0.0.0.0"), 0))) shouldBe true
		WakeRouting.capturedByVpn(broadcast, listOf(WakeRoute(address("192.168.1.0"), 24))) shouldBe true
	}
	test("an explicit LAN exclusion takes precedence over the VPN default route") {
		WakeRouting.capturedByVpn(broadcast, listOf(
			WakeRoute(address("0.0.0.0"), 0), WakeRoute(address("192.168.1.0"), 24, excluded = true),
		)) shouldBe false
	}
})
