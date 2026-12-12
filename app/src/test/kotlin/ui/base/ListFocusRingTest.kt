package org.jellyfin.androidtv.ui.base

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.doubles.shouldBeGreaterThanOrEqual
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.jellyfin.androidtv.ui.base.list.listFocusRing

class ListFocusRingTest : FunSpec({
	fun contrast(a: Color, b: Color): Double {
		val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
		return (hi + 0.05) / (lo + 0.05)
	}

	test("a focused settings row gets the white ring, with contrast of at least 3:1 on the page") {
		val ring = listFocusRing(focused = true)
		ring shouldNotBe null
		contrast(ring!!, MarqueeColors.Background) shouldBeGreaterThanOrEqual 3.0
		contrast(ring, MarqueeColors.Surface3) shouldBeGreaterThanOrEqual 3.0
	}

	test("an unfocused or disabled row has no ring") {
		listFocusRing(focused = false) shouldBe null
		listFocusRing(focused = true, enabled = false) shouldBe null
	}
})
