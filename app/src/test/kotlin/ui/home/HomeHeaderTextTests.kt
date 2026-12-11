package org.jellyfin.androidtv.ui.home

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import java.util.UUID

class HomeHeaderTextTests : FunSpec({
	test("an episode shows its series as the title and its number and name in the facts") {
		val episode = BaseItemDto(
			id = UUID.randomUUID(), type = BaseItemKind.EPISODE, name = "The Pact", seriesName = "Fool Night",
			parentIndexNumber = 1, indexNumber = 12, productionYear = 2024, runTimeTicks = 45 * 600_000_000L, overview = "Night falls.",
		)
		homeHeaderText(episode, "card") shouldBe HomeHeaderText("Fool Night", "S1 E12  ·  The Pact  ·  2024  ·  45 min", "Night falls.")
	}

	test("a movie shows its name, year, rating and score") {
		val movie = BaseItemDto(
			id = UUID.randomUUID(), type = BaseItemKind.MOVIE, name = "Dark Matter", productionYear = 2021,
			officialRating = "PG-13", communityRating = 7.84f, overview = " ",
		)
		homeHeaderText(movie, "card") shouldBe HomeHeaderText("Dark Matter", "2021  ·  PG-13  ·  ★ 7.8", null)
	}

	test("a row item without a library item shows only its card name") {
		homeHeaderText(null, "Collections") shouldBe HomeHeaderText("Collections", "", null)
		homeHeaderText(null, null) shouldBe null
	}
})
