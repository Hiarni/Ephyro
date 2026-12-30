package org.jellyfin.androidtv.data.repository

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import timber.log.Timber
import java.time.Duration
import java.time.Instant
import java.util.UUID

/** How long the focus rests on a card before its title is loaded ahead: not for every card on the way. */
const val ITEM_AHEAD_DELAY_MS = 150L

/** Loaded this short ago an item needs no second look: what changes on other devices the server reports itself. */
private val FRESH = Duration.ofSeconds(10)

/** Older ones may be about something else by now, such as a file that was replaced. */
private val MAX_AGE = Duration.ofMinutes(5)

/** Whole items with cast and streams: only for the way there and back between a few cards. */
private const val MAX_ITEMS = 8

/** What opens a details page with OK; the rest has pages of its own or plays. */
private val AHEAD_TYPES = setOf(BaseItemKind.MOVIE, BaseItemKind.SERIES, BaseItemKind.EPISODE, BaseItemKind.VIDEO, BaseItemKind.MUSIC_VIDEO)

/** An item loaded ahead; not [fresh]: show it, but ask the server again. */
class ItemLoadedAhead(val item: BaseItemDto, val fresh: Boolean)

/**
 * Loads the title the focus rests on, so its details page is there at once with OK. Only one request at a time: a new card
 * ends the one before. Only touched on the main thread.
 */
class ItemAhead(
	private val scope: CoroutineScope,
	/** Names the server and user signed in: what one user sees is never shown to another. */
	private val owner: () -> String?,
	private val refresh: DataRefreshService,
	private val now: () -> Instant = Instant::now,
	private val load: suspend (UUID) -> BaseItemDto,
) {
	private class Loaded(val item: BaseItemDto, val at: Instant, val owner: String?)
	private class Running(val id: UUID, val request: Deferred<BaseItemDto?>) {
		var asked = false
	}

	private val items = object : LinkedHashMap<UUID, Loaded>(MAX_ITEMS, 1f, true) {
		override fun removeEldestEntry(eldest: MutableMap.MutableEntry<UUID, Loaded>?) = size > MAX_ITEMS
	}
	private var running: Running? = null

	/** The focus rests on [item]. */
	fun onRest(item: BaseItemDto) {
		if (item.type in AHEAD_TYPES && valid(item.id) == null && running?.id != item.id) start(item.id, ITEM_AHEAD_DELAY_MS)
	}

	/** The item [id], loaded now unless it is there already; null when the server did not answer. */
	suspend fun item(id: UUID): BaseItemDto? {
		valid(id)?.let { return it.item }
		val current = running?.takeIf { it.id == id && it.asked } ?: start(id, 0)
		return await(current)
	}

	/** The item [id] if it is there or on its way, null when the caller has to ask on its own. */
	suspend fun take(id: UUID): ItemLoadedAhead? {
		valid(id)?.let { return ItemLoadedAhead(it.item, fresh = Duration.between(it.at, now()) < FRESH) }
		val current = running?.takeIf { it.id == id && it.asked } ?: return null
		// Something may have changed while it was on its way
		return await(current)?.let { ItemLoadedAhead(it, fresh = valid(id) != null) }
	}

	private suspend fun await(current: Running): BaseItemDto? = try {
		current.request.await()
	} catch (_: CancellationException) {
		// The caller itself, or only the request because the focus went on
		currentCoroutineContext().ensureActive()
		null
	}

	private fun start(id: UUID, wait: Long): Running {
		running?.request?.cancel()
		lateinit var started: Running
		val request = scope.async(start = CoroutineStart.LAZY) {
			delay(wait)
			started.asked = true
			val at = now()
			val owner = owner()
			try {
				refresh.withOwnPosition(load(id), at, now()).also { items[id] = Loaded(it, at, owner) }
			} catch (error: CancellationException) {
				throw error
			} catch (@Suppress("TooGenericExceptionCaught") error: Exception) {
				Timber.w(error, "Unable to load a title ahead")
				null
			} finally {
				if (running === started) running = null
			}
		}
		started = Running(id, request)
		if (wait == 0L) started.asked = true
		running = started
		request.start()
		return started
	}

	/** The item as long as it still says what the server would: not after something was played or marked since. */
	private fun valid(id: UUID): Loaded? {
		val loaded = items[id] ?: return null
		val changes = with(refresh) {
			// Marking a title as watched only names what continues: movies and series
			listOf(lastPlayback, lastMoviePlayback, lastTvPlayback, lastFavoriteUpdate, lastUserDataUpdate, lastLibraryChange)
		}
		val outdated = loaded.owner != owner() || Duration.between(loaded.at, now()) > MAX_AGE ||
			changes.any { it != null && !it.isBefore(loaded.at) }
		if (outdated) items.remove(id)
		return loaded.takeIf { !outdated }
	}
}
