package org.jellyfin.androidtv.ui.settings.composable

import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import org.jellyfin.androidtv.ui.base.form.Checkbox
import org.jellyfin.androidtv.ui.base.list.ListButton

/**
 * An entry of a list the user puts in order: LEFT moves it up, RIGHT moves it down, OK shows or hides it. The focus and
 * the scroll position follow the entry; the list needs a stable key for it. [checked] null: it can not be hidden.
 */
@Composable
fun SortableListButton(
	index: Int,
	checked: Boolean?,
	onMove: (by: Int) -> Unit,
	onClick: () -> Unit,
	headingContent: @Composable () -> Unit,
	modifier: Modifier = Modifier,
	captionContent: (@Composable () -> Unit)? = null,
) {
	val intoView = remember { BringIntoViewRequester() }
	var focused by remember { mutableStateOf(false) }
	LaunchedEffect(index) { if (focused) intoView.bringIntoView() }

	ListButton(
		headingContent = headingContent,
		captionContent = captionContent,
		trailingContent = checked?.let { { Checkbox(checked = it) } },
		onClick = onClick,
		modifier = modifier
			.bringIntoViewRequester(intoView)
			.onFocusChanged { focused = it.hasFocus }
			.onKeyEvent { event ->
				val by = when (event.key) {
					Key.DirectionLeft -> -1
					Key.DirectionRight -> 1
					else -> return@onKeyEvent false
				}
				if (event.type == KeyEventType.KeyDown) onMove(by)
				true
			},
	)
}
