package org.jellyfin.androidtv.ui.browsing

import android.view.KeyEvent
import android.view.View
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.leanback.widget.BaseGridView
import kotlinx.coroutines.flow.MutableStateFlow
import org.jellyfin.androidtv.ui.navigation.ProvideRouter
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.composable.SettingsDialog
import org.jellyfin.androidtv.ui.settings.composable.SettingsRouterContent
import org.jellyfin.androidtv.ui.settings.routes
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.preference.LibraryPreferences
import org.jellyfin.androidtv.preference.PreferencesRepository
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.extensions.genresApi
import org.jellyfin.sdk.model.api.ItemSortBy
import timber.log.Timber
import java.util.UUID

fun BaseGridView.moveGridFocus(event: KeyEvent): Boolean {
	if (event.action != KeyEvent.ACTION_DOWN) return false

	val direction = when (event.keyCode) {
		KeyEvent.KEYCODE_DPAD_UP -> View.FOCUS_UP
		KeyEvent.KEYCODE_DPAD_DOWN -> View.FOCUS_DOWN
		KeyEvent.KEYCODE_DPAD_LEFT -> View.FOCUS_LEFT
		KeyEvent.KEYCODE_DPAD_RIGHT -> View.FOCUS_RIGHT

		else -> return false
	}

	val focused = findFocus()
		?.takeIf { it != this } ?: return false

	val next = focusSearch(focused, direction) ?: return false
	return next == focused || next.requestFocus(direction)
}

/**
 * Keep enough finished cards around for fast D-pad scrolling. RecyclerView keeps only 5 views per
 * type by default, so a grid with up to 15 cards per line had to build new Compose cards on every
 * step. Reusing them avoids that work and the stutter it causes.
 */
fun BaseGridView.tuneRecycling(cellsPerLine: Int) {
	val cells = cellsPerLine.coerceAtLeast(1)
	recycledViewPool.setMaxRecycledViews(0, (cells * 4).coerceAtLeast(24))
	setItemViewCacheSize((cells * 2).coerceAtLeast(4))
	setHasFixedSize(true)
}

fun BrowseGridFragment.createSettingsVisibility() = MutableStateFlow(false)

fun BrowseGridFragment.addSettings(
	view: ComposeView,
	itemId: UUID,
	displayPreferencesId: String,
	visible: MutableStateFlow<Boolean>,
) {
	view.setContent {
		val isVisible by visible.collectAsState(false)

		ProvideRouter(
			routes,
			Routes.LIBRARIES_DISPLAY,
			mapOf("itemId" to itemId.toString(), "displayPreferencesId" to displayPreferencesId)
		) {
			SettingsDialog(
				visible = isVisible,
				onDismissRequest = {
					visible.value = false
					onResume()
				}
			) {
				SettingsRouterContent()
			}
		}
	}
}

/** Genres used inside this library, sorted by name; empty when the server can't tell. */
fun BrowseGridFragment.loadLibraryGenres(
	api: ApiClient,
	parentId: UUID,
	callback: (List<String>) -> Unit,
) {
	viewLifecycleOwner.lifecycleScope.launch {
		val genres = try {
			withContext(Dispatchers.IO) {
				api.genresApi.getGenres(parentId = parentId, sortBy = setOf(ItemSortBy.SORT_NAME)).content.items
			}.mapNotNull { it.name }
		} catch (e: ApiClientException) {
			Timber.w(e, "Failed to load genres")
			emptyList()
		}
		callback(genres)
	}
}

/**
 * Loads the display preferences of this library without blocking the main thread and hands them to [callback] while
 * the view still exists. When they couldn't be loaded these are the defaults, which are never saved.
 */
fun BrowseGridFragment.loadLibraryPreferences(
	preferencesRepository: PreferencesRepository,
	preferencesId: String,
	callback: (LibraryPreferences) -> Unit,
) {
	viewLifecycleOwner.lifecycleScope.launch {
		callback(preferencesRepository.loadLibraryPreferences(preferencesId))
	}
}
