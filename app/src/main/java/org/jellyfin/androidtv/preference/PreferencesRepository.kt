package org.jellyfin.androidtv.preference

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jellyfin.preference.store.AsyncPreferenceStore
import org.jellyfin.sdk.api.client.ApiClient
import timber.log.Timber
import kotlin.coroutines.ContinuationInterceptor
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/**
 * Repository to access special preference stores.
 */
class PreferencesRepository internal constructor(
	private val liveTvPreferences: LiveTvPreferences,
	private val userSettingPreferences: UserSettingPreferences,
	private val ioDispatcher: CoroutineDispatcher,
	private val createLibraryPreferences: (preferencesId: String) -> LibraryPreferences,
) {
	constructor(
		api: ApiClient,
		liveTvPreferences: LiveTvPreferences,
		userSettingPreferences: UserSettingPreferences,
	) : this(liveTvPreferences, userSettingPreferences, Dispatchers.IO, { LibraryPreferences(it, api) })

	// Only stores that were loaded successfully: a failed one is dropped, so the next use loads again
	private val libraryPreferences = mutableMapOf<String, LibraryPreferences>()

	// Per library the store with defaults handed out while loading fails: every caller shares it, so a change in the
	// settings dialog of a grid shows up in that grid (locally only). A later successful load fills this very store.
	private val fallbackStores = mutableMapOf<String, LibraryPreferences>()

	// One request at a time (the server can't deal with parallel ones) and a consistent map across threads.
	// Only ever held on IO, never on the main thread.
	private val libraryMutex = Mutex()

	private val prefetchScope = CoroutineScope(SupervisorJob() + ioDispatcher)
	private var prefetchJob: Job? = null

	// Loads the live TV and user settings again after a failed load at sign in: until then they show the defaults and
	// can't save, so without a retry every change there would be lost until the next sign in
	private var sessionStoresRetryJob: Job? = null

	// Saving outlives the screen that changed a value; a session change cancels what is still pending
	private val commitScope = CoroutineScope(SupervisorJob() + ioDispatcher)

	// Per store: a commit is running, and whether another one has to follow with the newer values
	private class CommitState(var again: Boolean = false)

	private val commitStates = mutableMapOf<AsyncPreferenceStore<*, *>, CommitState>()

	private val _sessionStoresArrived = MutableStateFlow(0)

	/** Counts how often settings of the account came only after the sign in: screens read them again. */
	val sessionStoresArrived: StateFlow<Int> = _sessionStoresArrived.asStateFlow()

	private val _libraryPreferencesRevision = MutableStateFlow(0)

	/**
	 * Counts local changes saved through [commitLibraryPreferences] and [saveLibraryPreferences], so screens can
	 * read library preferences again when another screen changed them.
	 */
	val libraryPreferencesRevision: StateFlow<Int> = _libraryPreferencesRevision.asStateFlow()

	/**
	 * The display preferences of a library, or null when they couldn't be loaded. A failed load is not kept, the
	 * next call asks the server again.
	 */
	suspend fun loadLibraryPreferencesOrNull(preferencesId: String): LibraryPreferences? = load(preferencesId, fallback = false)

	/**
	 * The display preferences of a library. When they couldn't be loaded this is a store with the default values that
	 * never saves ([LibraryPreferences.isLoaded] is false), so the settings on the server stay as they are. Until a load
	 * succeeds every call returns the same such store, and a later successful load fills it with the loaded values.
	 */
	suspend fun loadLibraryPreferences(preferencesId: String): LibraryPreferences = requireNotNull(load(preferencesId, fallback = true))

	private suspend fun load(preferencesId: String, fallback: Boolean): LibraryPreferences? = withContext(ioDispatcher) {
		libraryMutex.withLock {
			val cached = libraryPreferences[preferencesId]
			if (cached != null && cached.isLoaded) return@withLock cached

			// A fresh store, so a failed load never touches the values of the shared fallback store
			val store = cached ?: createLibraryPreferences(preferencesId)
			if (store.update()) {
				val shared = fallbackStores.remove(preferencesId)?.apply { takeLoadedValues(store) } ?: store
				libraryPreferences[preferencesId] = shared
				shared
			} else {
				libraryPreferences.remove(preferencesId)
				if (fallback) fallbackStores.getOrPut(preferencesId) { createLibraryPreferences(preferencesId) } else null
			}
		}
	}

	/**
	 * Loads the display preferences of the given libraries in the background, one after another, so
	 * opening a library doesn't wait for the server.
	 */
	fun prefetchLibraryPreferences(preferencesIds: Collection<String>) {
		if (preferencesIds.isEmpty()) return
		prefetchJob?.cancel()
		prefetchJob = prefetchScope.launch {
			for (id in preferencesIds.distinct()) loadLibraryPreferencesOrNull(id)
		}
	}

	/** [commit] for the settings of a library. */
	fun commitLibraryPreferences(preferences: LibraryPreferences) {
		_libraryPreferencesRevision.update { it + 1 }
		commit(preferences)
	}

	/**
	 * Saves the current values of [preferences] in the background, independent of the calling screen. While a save
	 * of the same store runs, further calls are combined into exactly one more save with the newest values.
	 */
	fun commit(preferences: AsyncPreferenceStore<*, *>) {
		val state = synchronized(commitStates) {
			commitStates[preferences]?.let { running ->
				running.again = true
				return
			}
			CommitState().also { commitStates[preferences] = it }
		}

		commitScope.launch {
			try {
				do {
					commitNow(preferences)
				} while (repeatCommit(preferences, state))
			} finally {
				synchronized(commitStates) { if (commitStates[preferences] === state) commitStates.remove(preferences) }
			}
		}
	}

	// Decides under the same lock that new calls take, so a change arriving now is either picked up or starts anew
	private fun repeatCommit(preferences: AsyncPreferenceStore<*, *>, state: CommitState): Boolean = synchronized(commitStates) {
		if (state.again) {
			state.again = false
			true
		} else {
			if (commitStates[preferences] === state) commitStates.remove(preferences)
			false
		}
	}

	/**
	 * Saves the current values of [preferences] now and returns whether the server took them. The save itself
	 * continues when the caller is cancelled.
	 */
	suspend fun saveLibraryPreferences(preferences: LibraryPreferences): Boolean {
		_libraryPreferencesRevision.update { it + 1 }
		return commitScope.async { commitNow(preferences) }.await()
	}

	/** Runs [change], several saves in a row, to its end also when the screen that asked for it closes. */
	suspend fun <T> finish(change: suspend () -> T): T {
		val dispatcher = currentCoroutineContext()[ContinuationInterceptor] ?: ioDispatcher
		return commitScope.async(dispatcher) { change() }.await()
	}

	@Suppress("TooGenericExceptionCaught")
	private suspend fun commitNow(preferences: AsyncPreferenceStore<*, *>): Boolean = withContext(ioDispatcher) {
		libraryMutex.withLock {
			try {
				preferences.commit()
			} catch (err: CancellationException) {
				throw err
			} catch (err: Exception) {
				Timber.e(err, "Unable to save preferences")
				false
			}
		}
	}

	suspend fun onSessionChanged() {
		prefetchJob?.cancel()
		// Finished before loading for the new user, so a late answer for the previous one can't overwrite those values
		sessionStoresRetryJob?.cancelAndJoin()
		// Values of the previous user must not end up in the account of the next one
		commitScope.coroutineContext.cancelChildren()
		synchronized(commitStates) { commitStates.clear() }

		// Note: Do not run parallel as the server can't deal with that
		// Relevant server issue: https://github.com/jellyfin/jellyfin/issues/5261
		val liveTvLoaded = liveTvPreferences.update()
		val userSettingsLoaded = userSettingPreferences.update()

		withContext(ioDispatcher) {
			libraryMutex.withLock {
				libraryPreferences.clear()
				fallbackStores.clear()
			}
		}

		if (!liveTvLoaded || !userSettingsLoaded) retrySessionStores()
	}

	private fun retrySessionStores() {
		sessionStoresRetryJob = prefetchScope.launch {
			for (wait in SESSION_STORES_RETRY_DELAYS) {
				delay(wait)
				val pending = listOf(liveTvPreferences, userSettingPreferences).filter { !it.isLoaded }
				if (pending.isEmpty()) return@launch

				// One request at a time, also next to the loads and saves of library preferences
				val arrived = libraryMutex.withLock { pending.count { it.update() } }
				if (arrived > 0) _sessionStoresArrived.update { it + 1 }
			}
		}
	}

	private companion object {
		val SESSION_STORES_RETRY_DELAYS = listOf(10.seconds, 30.seconds, 1.minutes, 2.minutes, 5.minutes)
	}
}
