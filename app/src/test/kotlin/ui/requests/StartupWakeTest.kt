package org.jellyfin.androidtv.ui.requests

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import kotlinx.coroutines.CancellationException

class StartupWakeTest : FunSpec({
	test("wake works with no session and waits for public health before resuming sign-in") {
		val events = mutableListOf<String>()
		var probes = 0
		val connected = wakeBeforeSignIn(
			sendWake = { events += "wake-without-session" },
			serverAvailable = { events += "public-probe"; ++probes == 3 },
			onWaiting = {},
			onConnected = { events += "resume-sign-in" },
			pause = {},
		)
		connected shouldBe true
		events shouldBe listOf("wake-without-session", "public-probe", "public-probe", "public-probe", "resume-sign-in")
	}

	test("an offline server times out without trying to sign in") {
		var signIn = false
		var probes = 0
		wakeBeforeSignIn({}, { probes++; false }, {}, { signIn = true }, attempts = 3, pause = {}) shouldBe false
		probes shouldBe 3
		signIn shouldBe false
	}

	test("connection retry can resume sign-in without another wake packet") {
		var resumed = false
		wakeBeforeSignIn({}, { true }, {}, { resumed = true }, pause = { error("No delay when already online") }) shouldBe true
		resumed shouldBe true
	}

	test("cancelling waiting never resumes sign-in") {
		var resumed = false
		var cancelled = false
		try {
			wakeBeforeSignIn({}, { false }, {}, { resumed = true }, pause = { throw CancellationException() })
		} catch (_: CancellationException) { cancelled = true }
		cancelled shouldBe true
		resumed shouldBe false
	}

	test("a failed LAN wake does not attempt authentication") {
		var probed = false
		var resumed = false
		var failed = false
		try {
			wakeBeforeSignIn({ error("Home LAN unavailable") }, { probed = true; false }, {}, { resumed = true })
		} catch (_: IllegalStateException) { failed = true }
		failed shouldBe true
		probed shouldBe false
		resumed shouldBe false
	}
})
