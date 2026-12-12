package org.jellyfin.androidtv.ui.requests

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class LibraryChipsTest : FunSpec({
	test("the active filter chip is the only selected one") {
		libraryChips("series").map { it.label to it.selected } shouldBe listOf("Movies" to false, "Series" to true)
		libraryChips("movie").map { it.label to it.selected } shouldBe listOf("Movies" to true, "Series" to false)
	}

	test("Back from a series returns focus to the active chip") {
		libraryFocusChip("series") shouldBe "series"
		libraryFocusChip("movie") shouldBe "movie"
	}
})
