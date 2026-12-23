package org.jellyfin.androidtv.ui.navigation.page

import androidx.activity.ComponentActivity
import androidx.annotation.MainThread
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStore
import org.jellyfin.androidtv.ui.navigation.NavigationEntry

/** The view models of the pages on the back stack. As a view model of the activity they outlive a new activity. */
class PageStores : ViewModel() {
	private val stores = mutableMapOf<Long, ViewModelStore>()

	fun of(id: Long): ViewModelStore = stores.getOrPut(id) { ViewModelStore() }

	fun remove(id: Long) {
		stores.remove(id)?.clear()
	}

	/** Drops those of pages that went away while there was no activity. */
	fun keep(ids: Set<Long>) = (stores.keys - ids).forEach(::remove)

	override fun onCleared() = keep(emptySet())
}

/**
 * Opens, covers and ends the pages of one activity as the back stack changes, always in the same order: the page that was on show pauses
 * and stops before the next one is created. So a video player lets go of playback before its successor starts it.
 */
@MainThread
class PageStack(
	private val activity: ComponentActivity,
	private val stores: PageStores,
	private val newLifecycle: (LifecycleOwner) -> LifecycleRegistry = { LifecycleRegistry(it) },
) {
	/** The pages from the lowest to the one on show. */
	var pages by mutableStateOf(emptyList<StackedPage>())
		private set

	private var activityState = activity.lifecycle.currentState
	private var known = false

	/** Left, but still fading out. */
	private val leaving = mutableSetOf<StackedPage>()

	init {
		activity.lifecycle.addObserver(LifecycleEventObserver { _, event ->
			activityState = event.targetState
			if (activityState == Lifecycle.State.DESTROYED) {
				// The view models stay for the next activity; the activity clears them when it is finished
				(pages + leaving).forEach { it.end() }
				leaving.clear()
			} else {
				pages.lastOrNull()?.follow()
			}
		})
	}

	/** Takes over the back stack. Pages below the top that were not on show in this activity yet are created once they are. */
	fun update(entries: List<NavigationEntry>) {
		if (activityState == Lifecycle.State.DESTROYED || entries.isEmpty()) return
		if (!known) stores.keep(entries.mapTo(mutableSetOf()) { it.id })
		known = true

		val before = pages
		val next = entries.map { entry -> before.firstOrNull { it.id == entry.id } ?: StackedPage(entry) }
		val top = next.last()
		if (before.lastOrNull() === top && before.size == next.size) return

		pages = next
		before.asReversed().forEach { if (it !== top) it.follow() }
		(before - next.toSet()).forEach(::drop)
		if (before.lastOrNull() !== top) top.open()
		top.follow()
	}

	private fun drop(page: StackedPage) {
		if (page.composed) {
			// Its content still reads the view models until it is faded out
			leaving += page
		} else {
			page.end()
			stores.remove(page.id)
		}
	}

	/** One page on the stack. The composition tells with [onComposed] and [onDisposed] when it is there. */
	inner class StackedPage(private val entry: NavigationEntry) {
		val id get() = entry.id
		val isOnShow get() = pages.lastOrNull() === this

		val host = PageHost(activity, stores.of(id), newLifecycle)
		var page: Page? = null
			private set
		internal var composed = false
			private set
		private var state = Lifecycle.State.INITIALIZED

		internal fun open() {
			if (page == null) {
				val page = entry.destination.open(host).also { page = it }
				state = Lifecycle.State.CREATED
				host.registry.currentState = state
				page.onCreate()
			}
			page?.onShow()
		}

		fun onComposed() {
			if (composed || state == Lifecycle.State.DESTROYED) return
			composed = true
			follow()
		}

		fun onDisposed() {
			if (!composed) return
			composed = false
			follow()
			host.renewShown()
			if (state != Lifecycle.State.DESTROYED) page?.onHide()
			if (leaving.remove(this)) drop(this)
		}

		/** Only the composed page on show follows the activity. */
		private fun target() = when {
			!isOnShow || !composed -> Lifecycle.State.CREATED
			else -> maxOf(activityState, Lifecycle.State.CREATED)
		}

		/** Step by step, and looking again after each: a page may leave right in its [Page.onResume]. */
		internal fun follow() {
			val page = page ?: return
			if (state == Lifecycle.State.DESTROYED) return
			while (state != target()) {
				if (state < target()) stepUp(page) else stepDown(page)
			}
		}

		private fun stepUp(page: Page) {
			if (state == Lifecycle.State.CREATED) {
				state = Lifecycle.State.STARTED
				page.onStart()
			} else {
				state = Lifecycle.State.RESUMED
				page.onResume()
			}
			tell()
		}

		private fun stepDown(page: Page) {
			val resumed = state == Lifecycle.State.RESUMED
			state = if (resumed) Lifecycle.State.STARTED else Lifecycle.State.CREATED
			tell()
			if (resumed) page.onPause() else page.onStop()
		}

		private fun tell() {
			host.registry.currentState = state
			host.shownOwner.registry.currentState = state
		}

		internal fun end() {
			if (state == Lifecycle.State.DESTROYED) return
			val page = page
			if (page != null) {
				while (state > Lifecycle.State.CREATED) stepDown(page)
				if (composed) page.onHide()
			}
			state = Lifecycle.State.DESTROYED
			host.shownOwner.end()
			if (page != null) {
				host.registry.currentState = state
				page.onDestroy()
			}
		}
	}
}
