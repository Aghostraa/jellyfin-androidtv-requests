package org.jellyfin.androidtv.ui.settings.screen

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class SettingsLeaveTests : FunSpec({
	test("a settings entry that opens a page closes the settings panel first") {
		val calls = mutableListOf<String>()
		leaveSettings(hideSettings = { calls += "hide" }, open = { calls += "open" })
		calls shouldBe listOf("hide", "open")
	}
})
