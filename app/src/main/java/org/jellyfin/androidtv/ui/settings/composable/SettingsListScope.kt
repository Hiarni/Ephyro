package org.jellyfin.androidtv.ui.settings.composable

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyScopeMarker
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.list.ListSection

/**
 * The content of a settings page. Beside filling the [list] it takes down what the page consists of, which is where the
 * depth gauge and "n more" come from: a lazy list only knows about the items it shows. Without a [list] it only does
 * the latter. [onFocus] gets the index of the item with the focus.
 */
@LazyScopeMarker
class SettingsListScope internal constructor(
	private val list: LazyListScope? = null,
	private val onFocus: (index: Int) -> Unit = {},
) {
	private val items = mutableListOf<SettingsOutline.Item>()
	private val titles = mutableMapOf<Int, SettingsOutline.Title>()

	internal val outline get() = SettingsOutline(items.toList(), titles.toMap())

	/** The heading of the entries that follow. */
	fun group(@StringRes title: Int, @StringRes caption: Int? = null) = group(SettingsOutline.Title(res = title), caption)

	/** The same with a [name] that is not a text of the app, like the one of a server. */
	fun group(name: String) = group(SettingsOutline.Title(name = name), null)

	private fun group(title: SettingsOutline.Title, @StringRes caption: Int?) {
		titles[items.size] = title
		items += SettingsOutline.Item.GROUP
		list?.item {
			ListSection(
				headingContent = { Text(title.text()) },
				captionContent = caption?.let { { Text(stringResource(it)) } },
			)
		}
	}

	/** Something to read or look at between the entries. */
	fun note(content: @Composable () -> Unit) {
		items += SettingsOutline.Item.NOTE
		list?.item { content() }
	}

	fun item(key: Any? = null, content: @Composable () -> Unit) {
		val index = items.size
		val onFocus = onFocus
		items += SettingsOutline.Item.ENTRY
		list?.item(key) { Entry(index, onFocus, content) }
	}

	fun <T> items(items: List<T>, key: ((T) -> Any)? = null, content: @Composable (T) -> Unit) =
		itemsIndexed(items, key?.let { { _, item -> it(item) } }) { _, item -> content(item) }

	fun <T> itemsIndexed(items: List<T>, key: ((Int, T) -> Any)? = null, content: @Composable (Int, T) -> Unit) {
		val first = this.items.size
		val onFocus = onFocus
		repeat(items.size) { this.items += SettingsOutline.Item.ENTRY }
		list?.items(items.size, key?.let { { index -> it(index, items[index]) } }) { index ->
			Entry(first + index, onFocus) { content(index, items[index]) }
		}
	}
}

@Composable
internal fun SettingsOutline.Title.text(): String = if (res != 0) stringResource(res) else name

/** Tells [onFocus] when the focus gets here, and when the entry is moved while it has the focus. */
@Composable
private fun Entry(index: Int, onFocus: (Int) -> Unit, content: @Composable () -> Unit) {
	var focused by remember { mutableStateOf(false) }
	if (focused) LaunchedEffect(index) { onFocus(index) }
	Box(Modifier.onFocusChanged { focused = it.hasFocus }) { content() }
}
