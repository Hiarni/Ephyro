package org.jellyfin.androidtv.ui.tv.library

import android.view.KeyEvent
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.PopupPositionProvider
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.ButtonBase
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import org.jellyfin.androidtv.ui.base.popover.Popover
import org.jellyfin.androidtv.ui.browsing.SortOption
import org.jellyfin.androidtv.ui.tv.menu.ItemMenuKey
import org.jellyfin.androidtv.ui.tv.menu.ItemMenuKeys
import org.jellyfin.androidtv.ui.tv.menu.TvMenuAnchor
import org.jellyfin.androidtv.ui.tv.menu.TvMenuAnchorSource
import org.jellyfin.sdk.model.api.ItemSortBy
import kotlin.math.max
import kotlin.math.roundToInt

internal val ChoiceGap = 8.dp
internal val ChoiceMargin = 24.dp
private val MenuMinWidth = 220.dp
private val MenuMaxWidth = 360.dp
private val EntryShape = RoundedCornerShape(8.dp)

/** One line of a single choice menu of the library chips: its label and whether it is the active choice. */
@Immutable
data class LibraryChoice(val label: String, val checked: Boolean)

/**
 * The entries of the sort menu in the order of [choices], named by [label]. The option sorting by [active] is checked; a
 * field the menu does not offer checks Name, which the grid sorts by then.
 */
fun sortMenuEntries(choices: List<SortOption>, active: ItemSortBy?, label: (SortOption) -> String): List<LibraryChoice> {
	val checked = choices.indexOfFirst { it.value == active }
		.takeIf { it >= 0 }
		?: choices.indexOfFirst { it.value == ItemSortBy.SORT_NAME }
	return choices.mapIndexed { index, option -> LibraryChoice(label(option), index == checked) }
}

/**
 * The entries of the genre menu: [allLabel] ("All genres") first, checked while no genre is set, then [genres] in their
 * order with [active] checked. A genre that is no longer in the library checks nothing.
 */
fun genreMenuEntries(genres: List<String>, active: String?, allLabel: String): List<LibraryChoice> = buildList {
	add(LibraryChoice(allLabel, active == null))
	genres.forEach { genre -> add(LibraryChoice(genre, genre == active)) }
}

/** The genre picked at [index] of [genreMenuEntries] for [genres]: null for "All genres". */
fun genreAt(genres: List<String>, index: Int): String? = if (index <= 0) null else genres.getOrNull(index - 1)

/** The entry that has the focus when a menu opens: the checked one, else the first. */
fun initialChoiceIndex(entries: List<LibraryChoice>): Int = entries.indexOfFirst { it.checked }.coerceAtLeast(0)

/**
 * Key filter of the chip menus and the letter bar, before their entries see a key. OK and MENU work as on the card menu
 * ([ItemMenuKeys]): only a press that starts in the menu picks, a new MENU or Y closes. Back closes without a pick (the
 * popup window does that itself; should a back still reach the entries, it closes the same way). Moving stops at the
 * first and at the last entry, keys across the list do nothing. [horizontal] for a row, [rtl] when it runs right to left.
 */
class LibraryChoiceKeys(private val horizontal: Boolean = false, private val rtl: Boolean = false) {
	private val menuKeys = ItemMenuKeys()
	private var backPressed = false

	/** Whether a key reached the menu since it opened. */
	var touched = false
		private set

	/** What to do with a key while the entry at [focused] of [count] has the focus (-1 when none has it yet). */
	fun filter(keyCode: Int, action: Int, repeatCount: Int, focused: Int, count: Int): ItemMenuKey {
		touched = true
		return when (keyCode) {
			KeyEvent.KEYCODE_BACK -> back(action, repeatCount)
			KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT ->
				move(keyCode, action, focused, count)

			else -> menuKeys.filter(keyCode, action, repeatCount)
		}
	}

	private fun back(action: Int, repeatCount: Int): ItemMenuKey = when (action) {
		KeyEvent.ACTION_DOWN -> {
			if (repeatCount == 0) backPressed = true
			ItemMenuKey.Drop
		}

		KeyEvent.ACTION_UP -> {
			val pressed = backPressed
			backPressed = false
			if (pressed) ItemMenuKey.Close else ItemMenuKey.Drop
		}

		else -> ItemMenuKey.Drop
	}

	private fun move(keyCode: Int, action: Int, focused: Int, count: Int): ItemMenuKey {
		val previous = when {
			!horizontal -> KeyEvent.KEYCODE_DPAD_UP
			rtl -> KeyEvent.KEYCODE_DPAD_RIGHT
			else -> KeyEvent.KEYCODE_DPAD_LEFT
		}
		val next = when {
			!horizontal -> KeyEvent.KEYCODE_DPAD_DOWN
			rtl -> KeyEvent.KEYCODE_DPAD_LEFT
			else -> KeyEvent.KEYCODE_DPAD_RIGHT
		}
		return when {
			keyCode != previous && keyCode != next -> ItemMenuKey.Drop
			action != KeyEvent.ACTION_DOWN -> ItemMenuKey.Pass
			keyCode == previous && focused <= 0 -> ItemMenuKey.Drop
			keyCode == next && focused >= count - 1 -> ItemMenuKey.Drop
			else -> ItemMenuKey.Pass
		}
	}
}

/** Where the chip menus and the letter bar go: below the chip row, inside the window. */
object LibraryChoicePlacement {
	/**
	 * Top left corner of a menu of [menu] size below the chip row at [anchor], [gap] away from it, with its end edge at
	 * the end of the row (as the old popup menu with Gravity.END): the right end, in [direction] Rtl the left end. Moved
	 * into a window of [window] size with [margin] to every edge.
	 */
	fun menu(
		anchor: TvMenuAnchor,
		menu: IntSize,
		window: IntSize,
		gap: Int,
		margin: Int,
		direction: LayoutDirection = LayoutDirection.Ltr,
	): IntOffset {
		val bounds = anchor.zoomed()
		val end = if (direction == LayoutDirection.Rtl) bounds.left else bounds.right - menu.width
		val x = end.coerceIn(margin, max(margin, window.width - margin - menu.width))
		return IntOffset(x, below(bounds, menu.height, window, gap, margin))
	}

	/** Top left corner of the letter bar of [bar] size: below the chip row at [anchor], centred in the window. */
	fun bar(anchor: TvMenuAnchor, bar: IntSize, window: IntSize, gap: Int, margin: Int): IntOffset {
		val x = ((window.width - bar.width) / 2).coerceIn(margin, max(margin, window.width - margin - bar.width))
		return IntOffset(x, below(anchor.zoomed(), bar.height, window, gap, margin))
	}

	/**
	 * Tallest menu that fits below the chip row at [anchor] in a window [windowHeight] high; at least half the window, a
	 * longer list scrolls inside the menu.
	 */
	fun maxMenuHeight(anchor: TvMenuAnchor, windowHeight: Int, gap: Int, margin: Int): Int =
		max(windowHeight - anchor.zoomed().bottom - gap - margin, windowHeight / 2 - margin)

	private fun below(bounds: IntRect, height: Int, window: IntSize, gap: Int, margin: Int): Int =
		(bounds.bottom + gap).coerceIn(margin, max(margin, window.height - margin - height))

	private fun TvMenuAnchor.zoomed(): IntRect {
		val centerX = (left + right) / 2
		val centerY = (top + bottom) / 2
		val halfWidth = (right - left) * zoom / 2
		val halfHeight = (bottom - top) * zoom / 2
		return IntRect(
			left = (centerX - halfWidth).roundToInt(),
			top = (centerY - halfHeight).roundToInt(),
			right = (centerX + halfWidth).roundToInt(),
			bottom = (centerY + halfHeight).roundToInt(),
		)
	}
}

/**
 * Places a popover by [place] from its own size, the window size and the layout direction; the bounds of the layout it
 * is composed in are not used.
 */
internal class ChoicePositionProvider(
	private val place: (IntSize, IntSize, LayoutDirection) -> IntOffset,
) : PopupPositionProvider {
	override fun calculatePosition(
		anchorBounds: IntRect,
		windowSize: IntSize,
		layoutDirection: LayoutDirection,
		popupContentSize: IntSize,
	) = place(popupContentSize, windowSize, layoutDirection)
}

/**
 * A single choice menu of the library chips (sort order, genre) as a popover in the style of the card menu: below the
 * chip row measured by [anchor], aligned with its end (the right end, right to left the left end), the [entries] with a
 * check at the active one. The checked entry has the focus when it opens; up and down move and stop at the ends, OK
 * calls [onPick] with the index and then [onClose], back, MENU or a click beside it only [onClose]. A long list
 * scrolls. Show it while the menu is open and hide it in [onClose]; it measures the chip row once, a row that is gone
 * closes it at once.
 */
@Composable
fun LibraryChoiceMenu(
	entries: List<LibraryChoice>,
	anchor: TvMenuAnchorSource,
	onPick: (Int) -> Unit,
	onClose: () -> Unit,
) {
	val bounds = remember(anchor) { anchor.measure() }
	val close by rememberUpdatedState(onClose)
	if (bounds == null) {
		LaunchedEffect(Unit) { close() }
		return
	}

	val density = LocalDensity.current
	val gap = with(density) { ChoiceGap.roundToPx() }
	val margin = with(density) { ChoiceMargin.roundToPx() }
	// Read here, in the screen's window: inside the popup it would be the popup's own size
	val windowHeight = LocalWindowInfo.current.containerSize.height
	val maxHeight = with(density) { LibraryChoicePlacement.maxMenuHeight(bounds, windowHeight, gap, margin).toDp() }
	val positionProvider = remember(bounds, gap, margin) {
		ChoicePositionProvider { menu, window, direction -> LibraryChoicePlacement.menu(bounds, menu, window, gap, margin, direction) }
	}

	Popover(
		expanded = true,
		onDismissRequest = onClose,
		shape = JellyfinTheme.shapes.medium,
		backgroundColor = JellyfinTheme.colorScheme.surface,
		positionProvider = positionProvider,
	) {
		val keys = remember { LibraryChoiceKeys() }
		val initial = remember { initialChoiceIndex(entries) }
		val initialFocus = remember { FocusRequester() }
		val focused = remember { mutableIntStateOf(-1) }
		InitialFocus(keys, focused, initial, initialFocus)

		Column(
			modifier = Modifier
				.widthIn(min = MenuMinWidth, max = MenuMaxWidth)
				.width(IntrinsicSize.Max)
				.heightIn(max = maxHeight)
				.choiceKeys(keys, focused, entries.size, onClose)
				.focusProperties { onEnter = { runCatching { initialFocus.requestFocus() } } }
				.focusGroup()
				.verticalScroll(rememberScrollState())
				.padding(8.dp),
		) {
			entries.forEachIndexed { index, entry ->
				ChoiceRow(
					entry = entry,
					modifier = Modifier
						.onFocusChanged { if (it.isFocused) focused.intValue = index }
						.then(if (index == initial) Modifier.focusRequester(initialFocus) else Modifier),
					onClick = {
						onPick(index)
						onClose()
					},
				)
			}
		}
	}
}

/**
 * The popover asks for the focus on its whole content, which enters at [initial] by the content's focus properties. Should
 * that land elsewhere, the first frame moves it there, unless a key came first.
 */
@Composable
internal fun InitialFocus(keys: LibraryChoiceKeys, focused: MutableIntState, initial: Int, initialFocus: FocusRequester) {
	LaunchedEffect(Unit) {
		withFrameNanos { }
		if (focused.intValue != initial && !keys.touched) runCatching { initialFocus.requestFocus() }
	}
}

/** Puts [keys] before the entries of a chip menu or the letter bar, [onClose] for a key that closes. */
internal fun Modifier.choiceKeys(keys: LibraryChoiceKeys, focused: MutableIntState, count: Int, onClose: () -> Unit): Modifier =
	onPreviewKeyEvent { event ->
		val native = event.nativeKeyEvent
		when (keys.filter(native.keyCode, native.action, native.repeatCount, focused.intValue, count)) {
			ItemMenuKey.Pass -> false
			ItemMenuKey.Drop -> true
			ItemMenuKey.Close -> {
				onClose()
				true
			}
		}
	}

@Composable
private fun ChoiceRow(entry: LibraryChoice, modifier: Modifier, onClick: () -> Unit) {
	val interactionSource = remember { MutableInteractionSource() }
	val focused by interactionSource.collectIsFocusedAsState()
	ButtonBase(
		onClick = onClick,
		modifier = modifier
			.fillMaxWidth()
			.semantics { selected = entry.checked },
		shape = EntryShape,
		colors = ButtonDefaults.colors(
			containerColor = Color.Transparent,
			contentColor = JellyfinTheme.colorScheme.onButton,
			focusedContainerColor = JellyfinTheme.colorScheme.buttonFocused,
			focusedContentColor = JellyfinTheme.colorScheme.onButtonFocused,
		),
		interactionSource = interactionSource,
	) {
		Row(
			modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
			horizontalArrangement = Arrangement.spacedBy(12.dp),
			verticalAlignment = Alignment.CenterVertically,
		) {
			// The slot stays empty on the other entries, so all labels start at the same place
			Box(modifier = Modifier.size(20.dp)) {
				if (entry.checked) {
					Icon(
						imageVector = ImageVector.vectorResource(R.drawable.ic_check),
						contentDescription = null,
						tint = if (focused) {
							JellyfinTheme.colorScheme.onButtonFocused
						} else {
							JellyfinTheme.colorScheme.selectionControlActive
						},
						modifier = Modifier.size(20.dp),
					)
				}
			}
			Text(
				text = entry.label,
				fontSize = 15.sp,
				maxLines = 1,
				overflow = TextOverflow.Ellipsis,
			)
		}
	}
}
