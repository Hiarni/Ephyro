package org.jellyfin.androidtv.ui.tv.library

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.ButtonBase
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import org.jellyfin.androidtv.ui.base.popover.Popover
import org.jellyfin.androidtv.ui.tv.menu.TvMenuAnchorSource

/** The first entry of the letter bar: titles with any start, no filter. */
const val ALL_LETTERS = "#"

private const val SLIDE_MS = 150
private val LetterShape = RoundedCornerShape(8.dp)

/** The letters of [alphabet] (R.string.byletter_letters): some languages separate them by spaces or have one twice. */
fun alphabetLetters(alphabet: String): List<String> = alphabet.filterNot(Char::isWhitespace).toSet().map(Char::toString)

/** The entries of the letter bar: [ALL_LETTERS], then the letters of [alphabet]. */
fun letterPickerLetters(alphabet: String): List<String> = listOf(ALL_LETTERS) + alphabetLetters(alphabet)

/**
 * The start letter a pick of [letter] filters the grid by: null (no filter) for [ALL_LETTERS]. It does not know the
 * active filter, so keeping the active letter on a second pick is up to the caller (see [LetterPicker]).
 */
fun letterFilterFor(letter: String): String? = letter.takeUnless { it == ALL_LETTERS }

/**
 * The letter choice of the A–Z chip: a bar with [ALL_LETTERS] and A–Z that slides in below the chip row measured by
 * [anchor], above the grid, centred in the window. The focus starts on the first entry, as on the old popup; left and
 * right move and stop at the ends. OK calls [onLetter] with the start letter to filter by (null for [ALL_LETTERS]) and
 * then [onClose]; back, MENU or a click beside it only [onClose]. Show it while it is open and hide it in [onClose]; a
 * chip row that is gone closes it at once. [onLetter] must set the filter to the given letter and not toggle it: picking
 * the active letter again keeps the filter. The letter bar at the right of the grid does not filter, it only jumps.
 */
@Composable
fun LetterPicker(
	anchor: TvMenuAnchorSource,
	onLetter: (String?) -> Unit,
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
	val windowWidth = LocalWindowInfo.current.containerSize.width
	val maxWidth = with(density) { (windowWidth - 2 * margin).coerceAtLeast(0).toDp() }
	val positionProvider = remember(bounds, gap, margin) {
		ChoicePositionProvider { bar, window, _ -> LibraryChoicePlacement.bar(bounds, bar, window, gap, margin) }
	}
	val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
	val alphabet = stringResource(R.string.byletter_letters)
	val letters = remember(alphabet) { letterPickerLetters(alphabet) }

	// Slides down out of the top edge of its place, as the old popup slid in from the top
	val slide = remember { Animatable(0f) }
	LaunchedEffect(Unit) { slide.animateTo(1f, tween(SLIDE_MS, easing = FastOutSlowInEasing)) }

	Popover(
		expanded = true,
		onDismissRequest = onClose,
		modifier = Modifier.graphicsLayer { translationY = -(1f - slide.value) * size.height },
		shape = JellyfinTheme.shapes.medium,
		backgroundColor = JellyfinTheme.colorScheme.surface,
		positionProvider = positionProvider,
	) {
		val keys = remember(rtl) { LibraryChoiceKeys(horizontal = true, rtl = rtl) }
		val initialFocus = remember { FocusRequester() }
		val focused = remember { mutableIntStateOf(-1) }
		InitialFocus(keys, focused, 0, initialFocus)

		Row(
			modifier = Modifier
				.widthIn(max = maxWidth)
				.choiceKeys(keys, focused, letters.size, onClose)
				.focusProperties { onEnter = { runCatching { initialFocus.requestFocus() } } }
				.focusGroup()
				.horizontalScroll(rememberScrollState())
				.padding(10.dp),
			verticalAlignment = Alignment.CenterVertically,
		) {
			letters.forEachIndexed { index, letter ->
				LetterButton(
					letter = letter,
					modifier = Modifier
						.onFocusChanged { if (it.isFocused) focused.intValue = index }
						.then(if (index == 0) Modifier.focusRequester(initialFocus) else Modifier),
					onClick = {
						onLetter(letterFilterFor(letter))
						onClose()
					},
				)
			}
		}
	}
}

@Composable
private fun LetterButton(letter: String, modifier: Modifier, onClick: () -> Unit) {
	ButtonBase(
		onClick = onClick,
		modifier = modifier.defaultMinSize(minWidth = 30.dp, minHeight = 35.dp),
		shape = LetterShape,
		colors = ButtonDefaults.colors(
			containerColor = Color.Transparent,
			contentColor = JellyfinTheme.colorScheme.onButton,
			focusedContainerColor = JellyfinTheme.colorScheme.buttonFocused,
			focusedContentColor = JellyfinTheme.colorScheme.onButtonFocused,
		),
	) {
		Text(
			text = letter,
			fontSize = 15.sp,
			modifier = Modifier
				.align(Alignment.Center)
				.padding(horizontal = 8.dp),
		)
	}
}
