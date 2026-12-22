package org.jellyfin.androidtv.ui.tv.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import org.jellyfin.androidtv.ui.navigation.ProvideRouter
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.composable.SettingsDialog
import org.jellyfin.androidtv.ui.settings.composable.SettingsRouterContent
import org.jellyfin.androidtv.ui.settings.routes
import java.util.UUID

/**
 * The display settings of the library [itemId] (image size, image type, grid direction) as the settings dialog over the
 * grid, as the gear chip opened it on the old grid. [displayPreferencesId] is the library's display preferences id, for
 * albums and artists the derived id+"AL" or id+"AR". [onDismiss] reports the close; the screen builds the grid again
 * from the changed preferences, the dialog does not. Keep it in the screen while the library is open: its back stack
 * stays between two openings, as on the old grid.
 */
@Composable
fun LibrarySettingsOverlay(
	visible: Boolean,
	itemId: UUID,
	displayPreferencesId: String,
	onDismiss: () -> Unit,
) {
	key(itemId, displayPreferencesId) {
		ProvideRouter(
			routes,
			Routes.LIBRARIES_DISPLAY,
			mapOf("itemId" to itemId.toString(), "displayPreferencesId" to displayPreferencesId),
		) {
			SettingsDialog(
				visible = visible,
				onDismissRequest = onDismiss,
			) {
				SettingsRouterContent()
			}
		}
	}
}
