package org.jellyfin.androidtv.preference

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient

/**
 * Repository to access special preference stores.
 */
class PreferencesRepository(
	private val api: ApiClient,
	private val liveTvPreferences: LiveTvPreferences,
	private val userSettingPreferences: UserSettingPreferences,
) {
	private val libraryPreferences = mutableMapOf<String, LibraryPreferences>()

	// One request at a time (the server can't deal with parallel ones) and a consistent map across threads
	private val libraryMutex = Mutex()

	// Prefetching runs on IO only: the blocking getter below waits on the mutex on the main thread, a
	// prefetch resuming on the main thread while holding it would never get there
	private val prefetchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
	private var prefetchJob: Job? = null

	// FIXME: Remove the blocking API when the remaining callers support suspension.
	// Cheap when the library was prefetched: then no request is made on the calling (main) thread.
	fun getLibraryPreferences(preferencesId: String): LibraryPreferences = runBlocking {
		loadLibraryPreferences(preferencesId)
	}

	// The mutex is only ever held on IO: a holder resuming on the main thread would wait forever while
	// the blocking getter above keeps the main thread waiting for the same mutex
	suspend fun loadLibraryPreferences(preferencesId: String): LibraryPreferences = loadLibraryPreferences(preferencesId, keepOnFailure = true)

	// keepOnFailure = false drops a store that couldn't be loaded, so opening the library retries instead of
	// working with empty defaults (which the next commit would write over the settings on the server)
	private suspend fun loadLibraryPreferences(preferencesId: String, keepOnFailure: Boolean): LibraryPreferences = withContext(Dispatchers.IO) {
		libraryMutex.withLock {
			val store = libraryPreferences.getOrPut(preferencesId) { LibraryPreferences(preferencesId, api) }
			if (store.shouldUpdate && !store.update() && !keepOnFailure) libraryPreferences.remove(preferencesId)
			store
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
			for (id in preferencesIds.distinct()) loadLibraryPreferences(id, keepOnFailure = false)
		}
	}

	suspend fun onSessionChanged() {
		prefetchJob?.cancel()

		// Note: Do not run parallel as the server can't deal with that
		// Relevant server issue: https://github.com/jellyfin/jellyfin/issues/5261
		liveTvPreferences.update()
		userSettingPreferences.update()

		libraryMutex.withLock { libraryPreferences.clear() }
	}
}
