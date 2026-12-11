package org.jellyfin.androidtv.ui.update

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class AppUpdaterTest : FunSpec({
	test("version codes match the buildSrc scheme") {
		AppUpdater.versionCode("0.20.0-requests.10") shouldBe 200010
		AppUpdater.versionCode("0.20.0-requests.11") shouldBe 200011
		AppUpdater.versionCode("2.0.0") shouldBe 2000099
		AppUpdater.versionCode("2.0.0-rc.3") shouldBe 2000003
		AppUpdater.versionCode("garbage") shouldBe null
	}
})
