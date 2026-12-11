package org.jellyfin.androidtv.ui.requests

import androidx.lifecycle.LifecycleOwner
import io.kotest.core.spec.style.FunSpec
import io.mockk.*
import org.jellyfin.androidtv.ui.itemhandling.DirectorsLibraryRowItem
import org.jellyfin.androidtv.ui.itemhandling.ItemRowAdapter
import org.jellyfin.androidtv.ui.itemhandling.refreshItem
import org.jellyfin.sdk.api.client.ApiClient

class DirectorsTileRefreshTest : FunSpec({
	test("returning Home does not request or remove the local Directors tile") {
		val adapter = mockk<ItemRowAdapter>()
		val api = mockk<ApiClient>()
		val owner = mockk<LifecycleOwner>()
		adapter.refreshItem(api, owner, DirectorsLibraryRowItem(emptyList()))
		verify { api wasNot Called; owner wasNot Called; adapter wasNot Called }
	}
})
