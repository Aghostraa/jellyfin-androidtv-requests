package org.jellyfin.androidtv.ui.requests

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbarActiveButton

class RequestToolbarTests : FunSpec({
	test("each download page lights its own toolbar button") {
		toolbarButtonFor("explore") shouldBe MainToolbarActiveButton.Explore
		toolbarButtonFor("detail") shouldBe MainToolbarActiveButton.Explore
		toolbarButtonFor("downloads") shouldBe MainToolbarActiveButton.Downloads
		toolbarButtonFor("collections") shouldBe MainToolbarActiveButton.Library
		toolbarButtonFor("library-item") shouldBe MainToolbarActiveButton.Library
	}

	test("bridge settings and server, opened from the settings, light no toolbar button and say where you are") {
		toolbarButtonFor("settings") shouldBe MainToolbarActiveButton.None
		toolbarButtonFor("power") shouldBe MainToolbarActiveButton.None
		requestPageTitle("settings") shouldBe "Download bridge"
		requestPageTitle("power") shouldBe "Server"
	}

	test("only the toolbar's pages are top level") {
		RequestTopLevelPages shouldBe setOf("explore", "search", "downloads", "collections")
	}
})
