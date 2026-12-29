package org.jellyfin.androidtv.data.repository

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.userViewsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.CollectionType
import timber.log.Timber
import kotlin.coroutines.cancellation.CancellationException

/** The name of the libraries in the [ItemListStore]. */
const val VIEWS_LIST = "views"

interface UserViewsRepository {
	/**
	 * The libraries of the user signed in, shared by all screens: the last known ones at once (also from the last start),
	 * then those of the server when they differ. It never fails: without the server it keeps asking while somebody listens.
	 */
	val views: Flow<Collection<BaseItemDto>>

	/** What [views] would give at once, empty when nothing is known yet. */
	val knownViews: Collection<BaseItemDto>

	/** Asks the server again, also when the libraries were loaded a moment ago. */
	fun refresh()

	fun isSupported(collectionType: CollectionType?): Boolean
	fun allowViewSelection(collectionType: CollectionType?): Boolean
	fun allowGridView(collectionType: CollectionType?): Boolean
}

/** Loads the libraries of the user signed in from the server. */
fun interface UserViewsLoader {
	suspend fun load(): List<BaseItemDto>
}

fun apiUserViewsLoader(api: ApiClient) = UserViewsLoader {
	withContext(Dispatchers.IO) { api.userViewsApi.getUserViews().content.items }
}

/**
 * [owner] names the server and user signed in (null: nobody), as in the [store]. All state is touched on [scope]'s
 * dispatcher only, which must run one thing at a time.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class UserViewsRepositoryImpl(
	private val loader: UserViewsLoader,
	private val store: ItemListStore,
	private val owner: Flow<String?>,
	/** The value of [owner] right now. */
	private val currentOwner: () -> String?,
	private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
	private val now: () -> Long = System::currentTimeMillis,
) : UserViewsRepository {
	private class Loaded(val owner: String, val views: List<BaseItemDto>)

	private val loaded = MutableStateFlow<Loaded?>(null)
	private var job: Job? = null
	private var jobOwner: String? = null
	private var answeredAt = 0L

	override val views: Flow<Collection<BaseItemDto>> = owner.distinctUntilChanged().flatMapLatest { current ->
		if (current == null) emptyFlow()
		else loaded
			// Never the libraries of the user before
			.mapNotNull { it?.takeIf { loaded -> loaded.owner == current }?.views }
			.onStart { scope.launch { load(current, force = false) } }
	}.distinctUntilChanged()

	override val knownViews: Collection<BaseItemDto>
		get() = loaded.value?.takeIf { it.owner == currentOwner() }?.views.orEmpty()

	override fun refresh() {
		scope.launch { owner.first()?.let { load(it, force = true) } }
	}

	private fun load(current: String, force: Boolean) {
		val sameOwner = jobOwner == current
		if (sameOwner && job?.isActive == true) return
		// Every screen with the toolbar listens anew: a moment later the answer would be the same
		if (sameOwner && !force && now() - answeredAt < FRESH_MS) return

		job?.cancel()
		jobOwner = current
		job = scope.launch {
			val key = store.key(VIEWS_LIST)
			if (loaded.value?.owner != current) key?.let { store.read(it) }?.let { loaded.value = Loaded(current, it) }

			var failures = 0
			while (true) {
				val views = request()
				if (views != null) {
					loaded.value = Loaded(current, views)
					answeredAt = now()
					key?.let { store.write(it, views) }
					return@launch
				}
				delay(RETRY_DELAYS_MS[failures.coerceAtMost(RETRY_DELAYS_MS.lastIndex)])
				failures++
				loaded.subscriptionCount.map { it > 0 }.first { it }
			}
		}
	}

	private suspend fun request(): List<BaseItemDto>? = try {
		loader.load().filter { isSupported(it.collectionType) }
	} catch (error: CancellationException) {
		throw error
	} catch (@Suppress("TooGenericExceptionCaught") error: Exception) {
		Timber.w(error, "Unable to load the libraries")
		null
	}

	override fun isSupported(collectionType: CollectionType?) = collectionType !in unsupportedCollectionTypes
	override fun allowViewSelection(collectionType: CollectionType?) = collectionType !in disallowViewSelectionCollectionTypes
	override fun allowGridView(collectionType: CollectionType?) = collectionType !in disallowGridViewCollectionTypes

	companion object {
		const val FRESH_MS = 30_000L
		val RETRY_DELAYS_MS = listOf(2_000L, 5_000L, 10_000L, 30_000L)

		private val unsupportedCollectionTypes = arrayOf(
			CollectionType.BOOKS,
			CollectionType.FOLDERS
		)

		private val disallowViewSelectionCollectionTypes = arrayOf(
			CollectionType.LIVETV,
			CollectionType.MUSIC,
			CollectionType.PHOTOS,
		)

		private val disallowGridViewCollectionTypes = arrayOf(
			CollectionType.LIVETV,
			CollectionType.MUSIC
		)
	}
}
