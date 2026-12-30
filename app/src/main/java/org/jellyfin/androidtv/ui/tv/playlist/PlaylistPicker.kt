package org.jellyfin.androidtv.ui.tv.playlist

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.repository.PlaylistChoice
import org.jellyfin.androidtv.data.repository.PlaylistRepository
import org.jellyfin.androidtv.ui.base.dialog.TextInputDialog
import org.jellyfin.androidtv.ui.tv.library.LibraryChoice
import org.jellyfin.androidtv.ui.tv.library.LibraryChoiceMenu
import org.jellyfin.androidtv.ui.tv.menu.TvMenuAnchorSource
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.model.api.BaseItemDto
import org.koin.compose.koinInject
import timber.log.Timber

/**
 * Asks for the playlist [item] goes on, or for the name of a new one, and puts it there. The menu opens at [anchor] once the lists are
 * there. The request runs in [scope]: it goes on when the screen is left.
 */
@Composable
fun PlaylistPicker(item: BaseItemDto, anchor: TvMenuAnchorSource, scope: CoroutineScope, onClose: () -> Unit) {
	val context = LocalContext.current
	val playlists = koinInject<PlaylistRepository>()
	val close by rememberUpdatedState(onClose)
	var lists by remember { mutableStateOf<List<PlaylistChoice>?>(null) }
	var naming by remember { mutableStateOf(false) }

	LaunchedEffect(Unit) {
		try {
			lists = playlists.editable()
		} catch (error: ApiClientException) {
			Timber.w(error, "Unable to load the playlists")
			Toast.makeText(context, R.string.server_connection_failed, Toast.LENGTH_SHORT).show()
			close()
		}
	}

	if (naming) {
		TextInputDialog(
			title = stringResource(R.string.playlist_new_title),
			label = stringResource(R.string.lbl_name),
			confirm = stringResource(R.string.playlist_create),
			onText = { name ->
				name.isNotEmpty().also { if (it) scope.change(context, name) { playlists.create(name, item.id) } }
			},
			onClose = onClose,
		)
		return
	}

	val shown = lists ?: return
	val new = LibraryChoice(stringResource(R.string.playlist_new), checked = false, title = stringResource(R.string.playlist_add), icon = R.drawable.ic_add)
	LibraryChoiceMenu(
		entries = listOf(new) + shown.mapIndexed { index, list ->
			val titles = list.titles?.let { pluralStringResource(R.plurals.playlist_titles, it, it) }
			LibraryChoice(list.name, checked = false, detail = titles, divided = index == 0)
		},
		anchor = anchor,
		onPick = { index ->
			val list = shown.getOrNull(index - 1)
			if (list == null) naming = true
			else scope.change(context, list.name) { playlists.add(list.id, item.id) }
		},
		onClose = { if (!naming) onClose() },
		hint = stringResource(R.string.playlist_editable_only),
		// Who has lists mostly means one of them
		start = if (shown.isEmpty()) 0 else 1,
	)
}

/** A failed server call must not end the app. */
private fun CoroutineScope.change(context: Context, name: String, request: suspend () -> Unit) {
	launch {
		val message = try {
			request()
			context.getString(R.string.playlist_added, name)
		} catch (error: ApiClientException) {
			Timber.w(error, "Unable to change a playlist")
			context.getString(R.string.playlist_change_failed)
		}
		Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
	}
}
