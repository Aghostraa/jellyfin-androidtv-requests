package org.jellyfin.androidtv.ui.requests

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.*
import org.jellyfin.androidtv.util.apiclient.JellyfinImage
import org.jellyfin.androidtv.util.apiclient.JellyfinImageSource
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import java.time.LocalDateTime
import java.util.UUID

class CatalogNativeDetailsTest : FunSpec({
	test("catalog metadata maps into the native detail model without making a missing movie playable") {
		val movie = CatalogTitle(101, "movie", "Example", 2001, overview = "Overview", genres = listOf("Drama"),
			rating = 8.1, voteCount = 100, runtimeMinutes = 123, releaseDate = "2001-05-12")
		val native = catalogItem(movie)
		native.type shouldBe BaseItemKind.MOVIE
		native.name shouldBe "Example"
		native.genres shouldBe listOf("Drama")
		native.runTimeTicks shouldBe 73_800_000_000L
		native.premiereDate shouldBe LocalDateTime.of(2001, 5, 12, 0, 0)
		native.isPlaceHolder shouldBe true
		native.id shouldBe catalogItem(movie.copy(overview = "Updated")).id
	}
	test("public catalog artwork does not call authenticated Jellyfin image APIs") {
		val api = mockk<ApiClient>()
		val image = JellyfinImage(UUID.randomUUID(), JellyfinImageSource.ITEM, ImageType.PRIMARY, "", null, null, null,
			externalUrl = "https://image.tmdb.org/t/p/w500/example.jpg")
		image.getUrl(api) shouldBe "https://image.tmdb.org/t/p/w500/example.jpg"
		verify { api wasNot Called }
	}
})
