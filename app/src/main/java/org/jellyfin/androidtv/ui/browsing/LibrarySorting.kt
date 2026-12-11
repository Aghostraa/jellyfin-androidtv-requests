package org.jellyfin.androidtv.ui.browsing

import android.view.View
import android.widget.PopupMenu
import android.widget.Toast
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.preference.LibraryPreferences
import org.jellyfin.androidtv.preference.PreferencesRepository
import org.jellyfin.androidtv.ui.itemhandling.DirectorsLibraryRowItem
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import org.koin.android.ext.android.inject

object LibrarySorting {
	private val options = listOf(
		Triple("Title A–Z", ItemSortBy.SORT_NAME, SortOrder.ASCENDING),
		Triple("Recently added", ItemSortBy.DATE_CREATED, SortOrder.DESCENDING),
		Triple("Release date", ItemSortBy.PREMIERE_DATE, SortOrder.DESCENDING),
		Triple("Community rating", ItemSortBy.COMMUNITY_RATING, SortOrder.DESCENDING),
		Triple("Last played", ItemSortBy.DATE_PLAYED, SortOrder.DESCENDING),
	)

	@JvmStatic
	fun show(activity: FragmentActivity, anchor: View?, library: BaseItemDto?): Boolean {
		if (library == null || library.id == DirectorsLibraryRowItem.ID ||
			library.type !in setOf(BaseItemKind.USER_VIEW, BaseItemKind.COLLECTION_FOLDER) ||
			library.collectionType !in setOf(CollectionType.MOVIES, CollectionType.TVSHOWS)) return false
		val preferences by activity.inject<PreferencesRepository>()
		val navigation by activity.inject<NavigationRepository>()
		val display = preferences.getLibraryPreferences(library.displayPreferencesId ?: library.id.toString())
		val choices = options.map { (label, sort, order) ->
			Triple(label, if (library.collectionType == CollectionType.TVSHOWS && sort == ItemSortBy.DATE_PLAYED) ItemSortBy.SERIES_DATE_PLAYED else sort, order)
		}
		val menu = PopupMenu(activity, anchor ?: activity.window.decorView)
		choices.forEachIndexed { index, (label, sort, _) ->
			menu.menu.add(0, index, index, "Sort: $label").isChecked = display[LibraryPreferences.sortBy] == sort
		}
		menu.menu.setGroupCheckable(0, true, true)
		menu.setOnMenuItemClickListener { selected ->
			activity.lifecycleScope.launch {
				try {
					display.update()
					val (_, sort, order) = choices[selected.itemId]
					display[LibraryPreferences.sortBy] = sort
					display[LibraryPreferences.sortOrder] = order
					if (!display.commit()) throw IllegalStateException("Could not save sorting")
					navigation.navigate(Destinations.libraryBrowser(library))
				} catch (error: CancellationException) { throw error
				} catch (_: Exception) { Toast.makeText(activity, "Could not save library sorting. Try again.", Toast.LENGTH_LONG).show() }
			}
			true
		}
		menu.show()
		return true
	}
}
