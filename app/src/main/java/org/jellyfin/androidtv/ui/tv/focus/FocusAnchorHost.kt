package org.jellyfin.androidtv.ui.tv.focus

import android.view.View
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEnterExitScope
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusProperties
import androidx.compose.ui.focus.FocusPropertiesModifierNode
import androidx.compose.ui.focus.FocusRequesterModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.focus.requestFocus
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.TraversableNode
import androidx.compose.ui.node.TraversableNode.Companion.TraverseDescendantsAction
import androidx.compose.ui.node.traverseAncestors
import androidx.compose.ui.node.traverseDescendants
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Longest time a restore waits for the list to be laid out and the item to be placed. */
private const val RESTORE_TIMEOUT_MS = 2000L

/** Frames a restore keeps asking for the focus while the screen is still on its way in. */
private const val FOCUS_ATTEMPTS = 20

internal object FocusAnchorTraverseKey

/**
 * An item that a [FocusAnchorHost] finds by key among its descendants and focuses: every TvCard is one, and
 * [focusAnchor] makes a whole row one. Nothing registers anywhere, so building a card costs nothing extra.
 */
interface FocusAnchorItem : TraversableNode {
	val anchorKey: Any
	val anchorHasFocus: Boolean
	fun requestAnchorFocus(): Boolean

	override val traverseKey: Any get() = FocusAnchorTraverseKey
}

/** What the anchors need of a lazy list or grid state. */
interface AnchorLayout {
	/** Items of the last layout pass, 0 before the first one. */
	val itemCount: Int

	fun isPlaced(key: Any): Boolean

	/** Key of the placed item whose index is nearest to [index], null when nothing is placed. */
	fun nearestPlacedKey(index: Int): Any?

	suspend fun scrollToItem(index: Int)
}

private class GridAnchorLayout(private val state: LazyGridState) : AnchorLayout {
	override val itemCount get() = state.layoutInfo.totalItemsCount

	override fun isPlaced(key: Any): Boolean {
		val items = state.layoutInfo.visibleItemsInfo
		for (i in items.indices) if (items[i].key == key) return true
		return false
	}

	override fun nearestPlacedKey(index: Int): Any? {
		val items = state.layoutInfo.visibleItemsInfo
		val nearest = FocusAnchors.nearest(index, items.size) { items[it].index }
		return if (nearest < 0) null else items[nearest].key
	}

	override suspend fun scrollToItem(index: Int) = state.scrollToItem(index)
}

private class ListAnchorLayout(private val state: LazyListState) : AnchorLayout {
	override val itemCount get() = state.layoutInfo.totalItemsCount

	override fun isPlaced(key: Any): Boolean {
		val items = state.layoutInfo.visibleItemsInfo
		for (i in items.indices) if (items[i].key == key) return true
		return false
	}

	override fun nearestPlacedKey(index: Int): Any? {
		val items = state.layoutInfo.visibleItemsInfo
		val nearest = FocusAnchors.nearest(index, items.size) { items[it].index }
		return if (nearest < 0) null else items[nearest].key
	}

	override suspend fun scrollToItem(index: Int) = state.scrollToItem(index)
}

/** A group that is no lazy list: everything in it is always there. */
private class FixedAnchorLayout : AnchorLayout {
	var keys: AnchorKeys = AnchorKeys.Empty

	override val itemCount get() = keys.size
	override fun isPlaced(key: Any) = FocusAnchors.indexOf(keys, key, 0) >= 0
	override fun nearestPlacedKey(index: Int): Any? = if (keys.size == 0) null else keys.keyAt(index.coerceIn(0, keys.size - 1))
	override suspend fun scrollToItem(index: Int) = Unit
}

/**
 * Focus by key for the items of one lazy list or grid, instead of a FocusRequester per item: the host finds the
 * composed item with a key among its descendants, only when it is asked to. Entering the list from outside (D-pad, or a
 * request on the list) goes to the remembered item ([FocusMemory.anchor]), or to the placed item nearest to its index.
 * [restoreFocus] also scrolls to the item first and waits until it is placed.
 *
 * Put it on the list with [focusAnchorHost]; the screen writes [FocusMemory.anchor] when a card gets the focus.
 */
@Stable
class FocusAnchorHost internal constructor(
	val memory: FocusMemory,
	private val layout: AnchorLayout,
) {
	internal var node: FocusAnchorHostNode? = null
	internal var keys: AnchorKeys = AnchorKeys.Empty

	/** Whether an item of the list has the focus. */
	val hasFocus: Boolean get() = node?.hasFocus == true

	/** The item to focus now, see [FocusAnchors.resolve]. */
	fun target(keys: AnchorKeys = this.keys): AnchorTarget = FocusAnchors.resolve(memory.anchor, keys)

	/** Focuses the composed item with [key]; false if there is none or it did not take the focus. */
	fun requestFocus(key: Any): Boolean {
		val item = find(key) ?: return false
		val previous = requestedItem
		requestedItem = item
		try {
			return item.requestAnchorFocus()
		} finally {
			requestedItem = previous
		}
	}

	private fun isFocused(key: Any): Boolean = find(key)?.anchorHasFocus == true

	private fun find(key: Any): FocusAnchorItem? {
		val host = node?.takeIf { it.isAttached } ?: return null
		var found: FocusAnchorItem? = null
		host.traverseDescendants(FocusAnchorTraverseKey) { candidate ->
			if (candidate is FocusAnchorItem && candidate.anchorKey == key) {
				found = candidate
				TraverseDescendantsAction.CancelTraversal
			} else {
				// The items of a nested list belong to that list's host
				TraverseDescendantsAction.SkipSubtreeAndContinueTraversal
			}
		}
		return found?.takeIf { it.node.isAttached }
	}

	private fun isInside(item: FocusAnchorItem): Boolean {
		val host = node?.takeIf { it.isAttached } ?: return false
		var inside = false
		host.traverseAncestors(FocusAnchorTraverseKey) { candidate ->
			inside = candidate === item
			!inside
		}
		return inside
	}

	internal fun enter(scope: FocusEnterExitScope) {
		// A request for a certain item goes there. Only a list inside the requested item (a row asked for as a whole)
		// still picks its remembered item.
		val requested = requestedItem
		if (requested != null && !isInside(requested)) return
		val target = target() as? AnchorTarget.Item ?: return
		val key = if (layout.isPlaced(target.key)) target.key else layout.nearestPlacedKey(target.index)
		// Nothing laid out yet: the restore after the first layout puts the focus where it belongs
		if (key == null) scope.cancelFocusChange()
		else requestFocus(key)
	}

	/**
	 * Puts the focus on the remembered item (see [target]) once it is laid out: scrolls there first if it is not placed
	 * and waits until it is. An empty list calls [fallback] instead, which moves the focus to a fixed replacement and
	 * says whether it is there. Unless [force], a list that already has the focus keeps it where it is; [abort] stops
	 * early (a key was pressed). Gives up after a while; returns whether the focus landed.
	 */
	suspend fun restoreFocus(
		keys: AnchorKeys = this.keys,
		fallback: (() -> Boolean)? = null,
		force: Boolean = false,
		abort: () -> Boolean = { false },
	): Boolean = withTimeoutOrNull(RESTORE_TIMEOUT_MS) {
		val target = target(keys)
		if (target is AnchorTarget.Item) {
			snapshotFlow { layout.itemCount }.first { it > 0 }
			if (!layout.isPlaced(target.key)) layout.scrollToItem(target.index)
			snapshotFlow { layout.isPlaced(target.key) }.first { it }
		} else if (fallback == null) {
			return@withTimeoutOrNull false
		}

		// The screen may still be on its way in (fragment transaction, focus leaving the old screen): try for a few
		// frames until the focus is really there
		var landed = false
		for (attempt in 1..FOCUS_ATTEMPTS) {
			withFrameNanos { }
			if (abort()) break
			landed = when (target) {
				is AnchorTarget.Item -> if (force) isFocused(target.key) else hasFocus
				AnchorTarget.Fallback -> fallback?.invoke() == true
			}
			if (landed) break
			if (target is AnchorTarget.Item) requestFocus(target.key)
		}
		landed
	} ?: false

	private companion object {
		/** The item a host is asking to focus right now (focus requests run on the main thread, one inside another). */
		var requestedItem: FocusAnchorItem? = null
	}
}

@Composable
fun rememberFocusAnchorHost(memory: FocusMemory, state: LazyGridState): FocusAnchorHost =
	remember(memory, state) { FocusAnchorHost(memory, GridAnchorLayout(state)) }

@Composable
fun rememberFocusAnchorHost(memory: FocusMemory, state: LazyListState): FocusAnchorHost =
	remember(memory, state) { FocusAnchorHost(memory, ListAnchorLayout(state)) }

/** For a plain group (a row of buttons) with the items [keys], all of them composed. */
@Composable
fun rememberFocusAnchorHost(memory: FocusMemory, keys: AnchorKeys): FocusAnchorHost {
	val layout = remember(memory) { FixedAnchorLayout() }
	layout.keys = keys
	return remember(memory, layout) { FocusAnchorHost(memory, layout) }
}

/**
 * Makes [host] work on this lazy list or grid: put it on the list's own modifier, [keys] being the keys of the list's
 * current items.
 */
fun Modifier.focusAnchorHost(host: FocusAnchorHost, keys: AnchorKeys): Modifier =
	this then FocusAnchorHostElement(host, keys)

private data class FocusAnchorHostElement(
	val host: FocusAnchorHost,
	val keys: AnchorKeys,
) : ModifierNodeElement<FocusAnchorHostNode>() {
	override fun create() = FocusAnchorHostNode(host, keys)
	override fun update(node: FocusAnchorHostNode) = node.update(host, keys)

	override fun InspectorInfo.inspectableProperties() {
		name = "focusAnchorHost"
	}
}

internal class FocusAnchorHostNode(
	private var host: FocusAnchorHost,
	private var keys: AnchorKeys,
) : Modifier.Node(), FocusPropertiesModifierNode, FocusEventModifierNode {
	var hasFocus = false
		private set

	private val onEnter: FocusEnterExitScope.() -> Unit = { host.enter(this) }

	fun update(host: FocusAnchorHost, keys: AnchorKeys) {
		if (host !== this.host) {
			releaseHost()
			this.host = host
		}
		this.keys = keys
		if (isAttached) claimHost()
	}

	override fun onAttach() = claimHost()

	override fun onDetach() {
		releaseHost()
		hasFocus = false
	}

	private fun claimHost() {
		host.node = this
		host.keys = keys
	}

	private fun releaseHost() {
		if (host.node === this) host.node = null
	}

	override fun applyFocusProperties(focusProperties: FocusProperties) {
		focusProperties.onEnter = onEnter
	}

	override fun onFocusEvent(focusState: FocusState) {
		hasFocus = focusState.hasFocus
	}
}

/** Makes a whole lazy row findable by [key] for the host of the column around it; focusing it enters the row. */
fun Modifier.focusAnchor(key: Any): Modifier = this then FocusAnchorElement(key)

private data class FocusAnchorElement(val key: Any) : ModifierNodeElement<FocusAnchorNode>() {
	override fun create() = FocusAnchorNode(key)
	override fun update(node: FocusAnchorNode) {
		node.anchorKey = key
	}

	override fun InspectorInfo.inspectableProperties() {
		name = "focusAnchor"
		properties["key"] = key
	}
}

private class FocusAnchorNode(override var anchorKey: Any) : Modifier.Node(), FocusAnchorItem,
	FocusRequesterModifierNode, FocusEventModifierNode {
	override var anchorHasFocus = false
		private set

	override fun requestAnchorFocus() = requestFocus()

	override fun onFocusEvent(focusState: FocusState) {
		anchorHasFocus = focusState.hasFocus
	}

	override fun onDetach() {
		anchorHasFocus = false
	}
}

/**
 * Saves the scroll position of [state] into this memory when the list leaves the composition, see
 * [FocusMemory.savePosition]; [keys] are the keys of the list's current items.
 */
@Composable
fun FocusMemory.KeepScrollPosition(state: LazyGridState, keys: AnchorKeys) {
	// Keyed on the items too: the position saved when they change still belongs to the keys of that moment
	DisposableEffect(this, state, keys) {
		onDispose { savePosition(ScrollPosition(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset), keys) }
	}
}

/**
 * Saves the scroll position of [state] into this memory when the list leaves the composition, see
 * [FocusMemory.savePosition]; [keys] are the keys of the list's current items.
 */
@Composable
fun FocusMemory.KeepScrollPosition(state: LazyListState, keys: AnchorKeys) {
	// Keyed on the items too: the position saved when they change still belongs to the keys of that moment
	DisposableEffect(this, state, keys) {
		onDispose { savePosition(ScrollPosition(state.firstVisibleItemIndex, state.firstVisibleItemScrollOffset), keys) }
	}
}

/**
 * When the item with the focus leaves the list (filtered out, removed, gone from a refreshed row) while the list has
 * the focus, the item now at its index takes the focus over, so it neither drops out of the screen nor jumps to the
 * start; an empty list hands it to [fallback]. Lists that only grow or change items in place keep their focus anyway.
 */
@Composable
fun FocusAnchorHost.FollowFocusOnRemoval(keys: AnchorKeys, fallback: (() -> Boolean)? = null) {
	// Read while composing on purpose, without observing: whether the list had the focus right before its items changed
	val hadFocus = hasFocus
	// A handover cut short by the next change of the items goes on with them: the list has no focus by then
	val handover = remember(this) { Handover() }
	LaunchedEffect(this, keys) {
		val anchor = memory.anchor
		if (anchor == null || !(hadFocus || handover.pending) || FocusAnchors.indexOf(keys, anchor.key, anchor.index) >= 0) {
			handover.pending = false
			return@LaunchedEffect
		}
		handover.pending = true
		restoreFocus(keys, fallback)
		handover.pending = false
	}
}

/**
 * Puts the focus back on the remembered item when the screen is resumed with its views kept: a details page laid over
 * it closes, and the view that had the focus leaves with that page, so the focus would be nowhere. A screen that never
 * left the window (settings or another app over it) keeps a focus in the toolbar or the chips; one that did comes back
 * on the remembered item like one built anew, as it is not up to the screen which of the two happens. The first resume
 * is the screen's own start, its first focus comes from the screen.
 */
@Composable
fun FocusAnchorHost.RestoreFocusOnResume(keys: AnchorKeys, fallback: (() -> Boolean)? = null) {
	val currentKeys = rememberUpdatedState(keys)
	val currentFallback = rememberUpdatedState(fallback)
	val scope = rememberCoroutineScope()
	val state = remember(this) { ResumeState() }
	val view = LocalView.current
	DisposableEffect(view, state) {
		val listener = object : View.OnAttachStateChangeListener {
			override fun onViewAttachedToWindow(v: View) = Unit
			override fun onViewDetachedFromWindow(v: View) {
				state.leftWindow = true
			}
		}
		view.addOnAttachStateChangeListener(listener)
		onDispose { view.removeOnAttachStateChangeListener(listener) }
	}
	LifecycleResumeEffect(this) {
		val job = if (state.started && (state.hadFocus || state.leftWindow)) {
			scope.launch { restoreFocus(currentKeys.value, currentFallback.value) }
		} else {
			null
		}
		state.started = true
		state.leftWindow = false
		onPauseOrDispose {
			job?.cancel()
			state.hadFocus = hasFocus
		}
	}
}

/** What [RestoreFocusOnResume] knows from the last pause. Plain fields, only touched by its effect. */
private class ResumeState {
	var started = false
	var hadFocus = false
	var leftWindow = false
}

/** Whether a focus handover of [FollowFocusOnRemoval] is under way. Plain field, only touched by its effect. */
private class Handover {
	var pending = false
}
