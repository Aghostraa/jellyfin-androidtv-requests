package org.jellyfin.androidtv.ui.shared.toolbar

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe

class MainToolbarFocusTests : FunSpec({
	test("Up from the page lands on the lit toolbar button") {
		MainToolbarActiveButton.entries
			.filter { it != MainToolbarActiveButton.None }
			.forEach { toolbarEntryButton(it) shouldBe it }
	}

	test("a page with no lit button restores the last focused toolbar button") {
		toolbarEntryButton(MainToolbarActiveButton.None) shouldBe null
	}
})
