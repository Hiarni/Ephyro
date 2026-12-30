package org.jellyfin.androidtv.ui.tv.menu

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.PopupPositionProvider
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.ButtonBase
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import org.jellyfin.androidtv.ui.base.popover.Popover
import org.jellyfin.androidtv.ui.tv.playlist.PlaylistPicker

internal val MenuGap = 12.dp
internal val MenuMargin = 24.dp
private val MenuMinWidth = 220.dp
private val MenuMaxWidth = 360.dp
private val EntryShape = RoundedCornerShape(8.dp)

/**
 * The open card menu of [menus] as a popover beside the card that asked for it (see [ItemMenuPlacement]): a title line
 * with the item's name, then the entries with their symbols. The first entry has the focus at once; up and down move,
 * OK runs an entry, back, MENU or a click beside it close the menu. [onClosed] follows every close, for the screen to
 * make sure its card still has the focus. Put it once into a screen, next to its lists.
 */
@Composable
fun TvItemMenu(menus: TvItemMenus, onClosed: () -> Unit = {}) {
	// The menu belongs to this composition: a screen that is gone and comes back shows none
	DisposableEffect(menus) {
		onDispose { menus.dismiss() }
	}

	menus.picker?.let { picker ->
		key(picker) {
			PlaylistPicker(picker.item, picker.source, menus.scope, onClose = {
				menus.dismiss()
				onClosed()
			})
		}
	}

	val menu = menus.open ?: return
	key(menu) {
		var anchor by remember { mutableStateOf(menu.anchor) }
		// MENU right after the focus moved: the list may still scroll the card into place, the menu goes along with it
		LaunchedEffect(Unit) {
			val follow = ItemMenuFollow(menu.anchor)
			while (follow.onFrame(withFrameNanos { menu.source.measure() })) anchor = follow.anchor
			anchor = follow.anchor
		}

		val density = LocalDensity.current
		// A new provider places the popup again
		val positionProvider = remember(density, anchor) {
			ItemMenuPositionProvider(
				anchor = anchor,
				gap = with(density) { MenuGap.roundToPx() },
				margin = with(density) { MenuMargin.roundToPx() },
			)
		}
		val close = {
			menus.dismiss()
			onClosed()
		}

		Popover(
			expanded = true,
			onDismissRequest = close,
			shape = JellyfinTheme.shapes.medium,
			backgroundColor = JellyfinTheme.colorScheme.surface,
			positionProvider = positionProvider,
		) {
			ItemMenuContent(
				header = menu.header,
				lines = menu.entries,
				label = { it.label },
				icon = { it.action.icon() },
				onPick = { entry ->
					menus.pick(entry)
					onClosed()
				},
				onClose = close,
			)
		}
	}
}

/** Drops the keys of a screen while one of its card menus is open (see [TvItemMenus.onScreenKey]): put it around the lists. */
fun Modifier.itemMenuKeyGuard(menus: TvItemMenus): Modifier = onPreviewKeyEvent { event ->
	menus.onScreenKey(event.nativeKeyEvent.keyCode, event.nativeKeyEvent.action)
}

internal class ItemMenuPositionProvider(
	private val anchor: TvMenuAnchor,
	private val gap: Int,
	private val margin: Int,
) : PopupPositionProvider {
	// The popover is placed at the card, not at the layout it is composed in: the anchor bounds are not used
	override fun calculatePosition(
		anchorBounds: IntRect,
		windowSize: IntSize,
		layoutDirection: LayoutDirection,
		popupContentSize: IntSize,
	) = ItemMenuPlacement.position(anchor, popupContentSize, windowSize, gap, margin)
}

/** Title and [lines] of a card menu, each with its [label] and [icon]. */
@Composable
internal fun <T> ItemMenuContent(
	header: ItemMenuHeader,
	lines: List<T>,
	label: (T) -> Int,
	icon: (T) -> Int,
	onPick: (T) -> Unit,
	onClose: () -> Unit,
) {
	val keys = remember { ItemMenuKeys() }
	Column(
		modifier = Modifier
			.widthIn(min = MenuMinWidth, max = MenuMaxWidth)
			.width(IntrinsicSize.Max)
			.onPreviewKeyEvent { event ->
				val native = event.nativeKeyEvent
				when (keys.filter(native.keyCode, native.action, native.repeatCount)) {
					ItemMenuKey.Pass -> false
					ItemMenuKey.Drop -> true
					ItemMenuKey.Close -> {
						onClose()
						true
					}
				}
			}
			.padding(8.dp),
	) {
		ItemMenuTitle(header)
		Spacer(Modifier.height(4.dp))
		lines.forEach { line -> ItemMenuEntryRow(label(line), icon(line), onClick = { onPick(line) }) }
	}
}

@Composable
private fun ItemMenuTitle(header: ItemMenuHeader) {
	Column(
		modifier = Modifier
			.fillMaxWidth()
			.padding(horizontal = 12.dp, vertical = 6.dp),
	) {
		Text(
			text = header.title,
			fontSize = 16.sp,
			fontWeight = FontWeight.Bold,
			color = JellyfinTheme.colorScheme.listHeadline,
			maxLines = 1,
			overflow = TextOverflow.Ellipsis,
		)
		header.subtitle?.let { subtitle ->
			Text(
				text = subtitle,
				fontSize = 12.sp,
				color = JellyfinTheme.colorScheme.listCaption,
				maxLines = 1,
				overflow = TextOverflow.Ellipsis,
			)
		}
	}
}

@Composable
private fun ItemMenuEntryRow(@StringRes label: Int, @DrawableRes icon: Int, onClick: () -> Unit) {
	ButtonBase(
		onClick = onClick,
		modifier = Modifier.fillMaxWidth(),
		shape = EntryShape,
		colors = ButtonDefaults.colors(
			containerColor = Color.Transparent,
			contentColor = JellyfinTheme.colorScheme.onButton,
			focusedContainerColor = JellyfinTheme.colorScheme.buttonFocused,
			focusedContentColor = JellyfinTheme.colorScheme.onButtonFocused,
		),
	) {
		Row(
			modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
			horizontalArrangement = Arrangement.spacedBy(12.dp),
			verticalAlignment = Alignment.CenterVertically,
		) {
			Icon(
				imageVector = ImageVector.vectorResource(icon),
				contentDescription = null,
				modifier = Modifier.size(20.dp),
			)
			Text(
				text = stringResource(label),
				fontSize = 15.sp,
				maxLines = 1,
				overflow = TextOverflow.Ellipsis,
			)
		}
	}
}
