package org.jellyfin.androidtv.ui.startup.composable

import android.view.KeyEvent
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.popover.Popover
import org.jellyfin.androidtv.ui.tv.menu.ItemMenuContent
import org.jellyfin.androidtv.ui.tv.menu.ItemMenuHeader
import org.jellyfin.androidtv.ui.tv.menu.ItemMenuPositionProvider
import org.jellyfin.androidtv.ui.tv.menu.MenuGap
import org.jellyfin.androidtv.ui.tv.menu.MenuMargin
import org.jellyfin.androidtv.ui.tv.menu.TvMenuAnchor

class StartupMenuEntry(@StringRes val label: Int, @DrawableRes val icon: Int, val onClick: () -> Unit)

/** The menu of a server or a user, opened with MENU or by holding OK. It looks like the menu of the cards in the rest of the app. */
class StartupMenuState {
	private var coordinates: LayoutCoordinates? = null
	private var menuPressed = false
	internal var anchor by mutableStateOf<TvMenuAnchor?>(null)
		private set

	fun open(zoom: Float = 1f) {
		val bounds = coordinates?.takeIf { it.isAttached }?.boundsInWindow() ?: return
		anchor = TvMenuAnchor(bounds.left, bounds.top, bounds.right, bounds.bottom, zoom)
	}

	fun close() {
		anchor = null
	}

	/** Put it on what the menu belongs to; [zoom] is how much that grows with the focus. */
	fun Modifier.menuAnchor(zoom: Float = 1f): Modifier = this
		.onGloballyPositioned { coordinates = it }
		.onPreviewKeyEvent { event ->
			val native = event.nativeKeyEvent
			if (native.keyCode != KeyEvent.KEYCODE_MENU && native.keyCode != KeyEvent.KEYCODE_BUTTON_Y) return@onPreviewKeyEvent false
			if (native.action == KeyEvent.ACTION_DOWN) {
				menuPressed = true
			} else if (menuPressed) {
				menuPressed = false
				open(zoom)
			}
			true
		}
}

/** Shows the open menu of [state]; without [entries] there is none. */
@Composable
fun StartupMenu(state: StartupMenuState, title: String, subtitle: String?, entries: List<StartupMenuEntry>) {
	val anchor = state.anchor ?: return
	if (entries.isEmpty()) return

	val density = LocalDensity.current
	val positionProvider = remember(density, anchor) {
		ItemMenuPositionProvider(
			anchor = anchor,
			gap = with(density) { MenuGap.roundToPx() },
			margin = with(density) { MenuMargin.roundToPx() },
		)
	}
	Popover(
		expanded = true,
		onDismissRequest = state::close,
		shape = JellyfinTheme.shapes.medium,
		backgroundColor = JellyfinTheme.colorScheme.surface,
		positionProvider = positionProvider,
	) {
		ItemMenuContent(
			header = ItemMenuHeader(title, subtitle),
			lines = entries,
			label = { it.label },
			icon = { it.icon },
			onPick = { entry ->
				state.close()
				entry.onClick()
			},
			onClose = state::close,
		)
	}
}
