package org.jellyfin.preference.store

abstract class AsyncPreferenceStore<ME, MV> : PreferenceStore<ME, MV>() {
	abstract val shouldUpdate: Boolean

	/**
	 * Save values to store.
	 */
	abstract suspend fun commit(): Boolean

	/**
	 * Update values from store.
	 */
	abstract suspend fun update(): Boolean
}
