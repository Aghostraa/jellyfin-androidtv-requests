package org.jellyfin.androidtv.ui.requests

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonPrimitive

class BridgeContractTest : FunSpec({
	test("wake packet targets the Ethernet MAC in all sixteen repetitions") {
		val packet = ServerWake.magicPacket("02:00:5e:10:20:30")
		packet.size shouldBe 102
		packet.take(6).all { it == 0xff.toByte() } shouldBe true
		val expected = listOf(0x02, 0x00, 0x5e, 0x10, 0x20, 0x30).map { it.toByte() }
		packet.drop(6).chunked(6).all { it == expected } shouldBe true
		runCatching { ServerWake.magicPacket("invalid") }.isFailure shouldBe true
	}

	test("download snapshots accept the numeric job ID and keep the continuous buffer separate") {
		val queue = bridgeJson.decodeFromString<DownloadQueue>(
			"""{"items":[{"id":"m-abc","title":"Example","state":"downloading","episodes":[{"season":2,"episode":3,"status":"complete"}]}],"transfers":[{"id":19,"name":"file.mkv","status":"downloading","title":null,"downloaded_bytes":10000,"buffered_bytes":2000,"total_bytes":100000,"can_watch":false,"playback_id":null,"minimum_watch_percent":5}]}""",
		)
		queue.transfers.single().id shouldBe 19
		queue.transfers.single().bufferedBytes shouldBe 2000L
		queue.transfers.single().canWatch shouldBe false
		queue.items.single().episodes.single().episode shouldBe 3
	}

	test("availability preserves source confirmation and exact quality identity") {
		val offer = bridgeJson.decodeFromString<Offer>(
			"""{"offer_id":"preview","item":{"id":"m-abc","title":"Example","year":2020},"season":1,"episode":2,"requires_match_confirmation":true,"options":[{"id":"file-1","label":"1080p","resolution":1080,"encoding":"x265","size_bytes":5000000000}]}""",
		)
		offer.requiresMatchConfirmation shouldBe true
		offer.options.single().id shouldBe "file-1"
		offer.options.single().sizeBytes shouldBe 5000000000L
	}

	test("subtitle queries preserve the series provider and exact episode") {
		val source = WatchSource("growing", "Example", "series", imdbId = "tt0123456", season = 2, episode = 4)
		val body = source.subtitleQuery("FA")
		body["imdb_id"]?.jsonPrimitive?.content shouldBe "tt0123456"
		body["language"]?.jsonPrimitive?.content shouldBe "fa"
		body["season"]?.jsonPrimitive?.int shouldBe 2
		body["episode"]?.jsonPrimitive?.int shouldBe 4
		(source.checkpoint == source.copy(episode = 5).checkpoint) shouldBe false
	}

	test("bridge requires HTTPS") {
		BridgeConnection.parse("https://server.example.ts.net:10000", "test").url.host shouldBe "server.example.ts.net"
		runCatching { BridgeConnection.parse("http://100.64.10.20:8791", "test") }.isFailure shouldBe true
		runCatching { BridgeConnection.parse("http://100.128.0.1:8791", "test") }.isFailure shouldBe true
		runCatching { BridgeConnection.parse("https://example.test?secret=1", "test") }.isFailure shouldBe true
	}

	test("saved key is reused only for the same address or the tailnet HTTPS migration") {
		val legacy = "http://100.64.10.20:8791/"
		BridgeConnection.isLegacyTailnetAddress(legacy) shouldBe true
		BridgeConnection.isLegacyTailnetAddress("https://100.64.10.20:8791/") shouldBe false
		val dns = mapOf("server.example.ts.net" to listOf("100.64.10.20"), "funnel.other.ts.net" to listOf("203.0.113.7"))
		val resolve = { host: String -> dns[host] ?: error("unknown host") }
		BridgeConnection.canReuseKey(legacy, "https://server.example.ts.net:10000", resolve) shouldBe true
		BridgeConnection.canReuseKey(legacy, "https://funnel.other.ts.net", resolve) shouldBe false
		BridgeConnection.canReuseKey(legacy, "https://missing.example.ts.net", resolve) shouldBe false
		BridgeConnection.canReuseKey(legacy, "https://attacker.example.com", resolve) shouldBe false
		BridgeConnection.canReuseKey("https://server.example.ts.net:10000/", "https://server.example.ts.net:10000") shouldBe true
		BridgeConnection.canReuseKey("https://server.example.ts.net:10000/", "https://other.example.ts.net") shouldBe false
		BridgeConnection.canReuseKey(null, "https://server.example.ts.net:10000") shouldBe false
	}
})
