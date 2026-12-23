package org.jellyfin.androidtv.ui.settings.compat

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import org.jellyfin.androidtv.preference.PreferencesRepository
import org.jellyfin.preference.Preference
import org.jellyfin.preference.store.AsyncPreferenceStore
import org.jellyfin.preference.store.PreferenceStore
import org.koin.compose.koinInject

/**
 * Utility to wrap the [PreferenceStore] getter/setter as [MutableState] to recompose whne the value is changed. Uses a **local** state for
 * the preference, updates to the preference not done via this function won't trigger recomposition or update its value.
 *
 * A change is stored at once. Settings on the server are saved through [PreferencesRepository.commit], so also when the screen is left
 * right away.
 */
@Composable
fun <ME, MV, T : Any> rememberPreference(store: PreferenceStore<ME, MV>, preference: Preference<T>): MutableState<T> {
	val commit = rememberCommit(store)
	return remember { StoredState(mutableStateOf(store[preference])) { store[preference] = it; commit() } }
}

@Composable
@JvmName("rememberEnumPreference")
fun <ME, MV, T : Enum<T>> rememberPreference(
	store: PreferenceStore<ME, MV>,
	preference: Preference<T>
): MutableState<T> {
	val commit = rememberCommit(store)
	return remember { StoredState(mutableStateOf(store[preference])) { store[preference] = it; commit() } }
}

@Composable
private fun rememberCommit(store: PreferenceStore<*, *>): () -> Unit {
	val repository = koinInject<PreferencesRepository>()
	return remember { { if (store is AsyncPreferenceStore) repository.commit(store) } }
}

/** Hands every new value to [store] in the moment it is set, not with the next composition: that may never come. */
internal class StoredState<T>(private val state: MutableState<T>, private val store: (T) -> Unit) : MutableState<T> {
	override var value: T
		get() = state.value
		set(value) {
			if (state.value == value) return
			state.value = value
			store(value)
		}

	override fun component1() = value
	override fun component2(): (T) -> Unit = { value = it }
}
