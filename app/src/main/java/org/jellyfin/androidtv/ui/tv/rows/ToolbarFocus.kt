package org.jellyfin.androidtv.ui.tv.rows

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text

private const val FOCUS_ATTEMPTS = 20

/** The toolbar above a screen of rows: it has the focus while there are no rows, so the remote always works. */
@Stable
class ToolbarFocus {
	/** On the button of the open screen. */
	val activeButton = FocusRequester()

	/** The focus was put here or moved in here before the rows came: they leave it alone when they arrive. */
	var used by mutableStateOf(false)
		private set

	private var hasFocus = false

	/** Around the toolbar; [waiting]: there are no rows (yet). */
	fun modifier(waiting: () -> Boolean): Modifier = Modifier
		.onFocusChanged { hasFocus = it.hasFocus }
		.onPreviewKeyEvent {
			if (waiting()) used = true
			false
		}

	fun request(): Boolean = runCatching { activeButton.requestFocus() }.getOrDefault(false)

	/** The screen may still be on its way in: tries for a few frames until the focus is really there. */
	suspend fun take() {
		var requested = false
		repeat(FOCUS_ATTEMPTS) {
			withFrameNanos { }
			// Somebody already moves in here
			if (used) return
			if (requested && hasFocus) {
				used = true
				return
			}
			requested = request()
		}
	}
}

/** Says why there are no rows, once that is known. */
@Composable
fun RowsMessage(status: RowsStatus, toolbar: ToolbarFocus) = when (status) {
	RowsStatus.EMPTY -> RowsMessage(stringResource(R.string.lbl_no_items), toolbar)
	RowsStatus.UNREACHABLE -> RowsMessage(stringResource(R.string.server_connection_failed), toolbar)
	RowsStatus.LOADING,
	RowsStatus.READY -> Unit
}

/** Said in place of the rows when there are none. */
@Composable
fun RowsMessage(text: String, toolbar: ToolbarFocus) {
	LaunchedEffect(toolbar) { toolbar.take() }
	Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
		Text(
			text = text,
			style = JellyfinTheme.typography.default,
			color = EphyroColors.TextSecondary,
			textAlign = TextAlign.Center,
			modifier = Modifier.padding(horizontal = 96.dp),
		)
	}
}
