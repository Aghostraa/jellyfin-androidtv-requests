package org.jellyfin.androidtv.ui.itemhandling

import org.jellyfin.androidtv.constant.ImageType
import org.jellyfin.androidtv.util.apiclient.JellyfinImage
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import java.util.UUID

/** A landscape library tile using director portraits and the native library-card layout. */
class DirectorsLibraryRowItem(people: List<BaseItemDto>) : BaseItemDtoBaseRowItem(
	BaseItemDto(id = ID, type = BaseItemKind.USER_VIEW, name = "Directors"), staticHeight = true,
) {
	val portraits: List<JellyfinImage> = people.mapNotNull { BaseItemDtoBaseRowItem(it).getImage(ImageType.POSTER) }.take(3)

	companion object {
		@JvmField val ID: UUID = UUID.fromString("1c3ac710-e1a9-4711-a000-000000000001")
	}
}
