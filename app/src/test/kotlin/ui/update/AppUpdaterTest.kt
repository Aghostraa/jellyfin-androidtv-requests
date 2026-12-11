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

	test("a newer requests build ranks above an older one by number, not by text") {
		val code = { name: String -> AppUpdater.versionCode("0.20.0-requests.$name")!! }
		(code("12") > code("11")) shouldBe true
		(code("10") > code("9")) shouldBe true
	}

	test("every requests build up to 99 has a higher version code than the one before") {
		val codes = (1..99).map { AppUpdater.versionCode("0.20.0-requests.$it")!! }
		codes.zipWithNext().all { (older, newer) -> newer > older } shouldBe true
		codes.last() shouldBe 200099
	}
})
