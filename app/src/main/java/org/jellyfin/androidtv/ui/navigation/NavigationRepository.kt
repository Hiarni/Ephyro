package org.jellyfin.androidtv.ui.navigation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.update
import timber.log.Timber
import java.util.concurrent.atomic.AtomicLong

/** A page on the back stack. The [id] tells two pages of the same title apart. */
data class NavigationEntry(val id: Long, val destination: Destination)

/** The pages of the app that lie above each other. The last one is on show, there is always at least one. */
interface NavigationRepository {
	val backStack: StateFlow<List<NavigationEntry>>

	/** Whether there is a page below the one on show. */
	val canGoBack: Boolean

	/** Opens [destination] on top, with [replace] in place of the page on show. */
	fun navigate(destination: Destination, replace: Boolean = false)

	/** Back to the page below; false when there is none. */
	fun goBack(): Boolean

	/** Leaves the page on show: to the one below, or home when there is none (opened from outside the app). */
	fun leave()

	/** Drops every page and starts over with [destination], by default the home screen. */
	fun reset(destination: Destination? = null)
}

class NavigationRepositoryImpl(
	private val defaultDestination: Destination,
) : NavigationRepository {
	private val ids = AtomicLong()
	private val _backStack = MutableStateFlow(listOf(entry(defaultDestination)))
	override val backStack = _backStack.asStateFlow()

	override val canGoBack get() = backStack.value.size > 1

	private fun entry(destination: Destination) = NavigationEntry(ids.incrementAndGet(), destination)

	override fun navigate(destination: Destination, replace: Boolean) {
		Timber.i("Navigating to $destination (replace=$replace)")
		val entry = entry(destination)
		_backStack.update { stack -> (if (replace) stack.dropLast(1) else stack) + entry }
	}

	override fun goBack(): Boolean {
		val before = _backStack.getAndUpdate { stack -> if (stack.size > 1) stack.dropLast(1) else stack }
		if (before.size > 1) Timber.i("Navigating back to ${before[before.lastIndex - 1].destination}")
		return before.size > 1
	}

	override fun leave() {
		if (!goBack()) reset()
	}

	override fun reset(destination: Destination?) {
		val entry = entry(destination ?: defaultDestination)
		Timber.i("Starting over with ${entry.destination}")
		_backStack.value = listOf(entry)
	}
}
