package org.jellyfin.androidtv.preference.store

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jellyfin.preference.Preference
import org.jellyfin.preference.PreferenceEnum
import org.jellyfin.preference.migration.MigrationContext
import org.jellyfin.preference.store.AsyncPreferenceStore
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.extensions.displayPreferencesApi
import org.jellyfin.sdk.model.api.DisplayPreferencesDto
import timber.log.Timber
import java.util.Collections

/**
 * The server side of a [DisplayPreferencesStore]: one display preferences document per id and client.
 */
internal interface DisplayPreferencesRemote {
	/** The session requests currently go out with; changes when another user signs in. */
	val session: Any?

	suspend fun get(displayPreferencesId: String, client: String): DisplayPreferencesDto
	suspend fun update(displayPreferencesId: String, client: String, data: DisplayPreferencesDto)
}

internal class ApiDisplayPreferencesRemote(private val api: ApiClient) : DisplayPreferencesRemote {
	override val session: Any?
		get() = api.baseUrl to api.accessToken

	override suspend fun get(displayPreferencesId: String, client: String) = withContext(Dispatchers.IO) {
		api.displayPreferencesApi.getDisplayPreferences(displayPreferencesId = displayPreferencesId, client = client).content
	}

	override suspend fun update(displayPreferencesId: String, client: String, data: DisplayPreferencesDto) {
		withContext(Dispatchers.IO) {
			api.displayPreferencesApi.updateDisplayPreferences(displayPreferencesId = displayPreferencesId, client = client, data = data)
		}
	}
}

@Suppress("TooManyFunctions")
abstract class DisplayPreferencesStore(
	protected var displayPreferencesId: String,
	// Kept on purpose: library views share their sort and filter settings with the official app
	protected var app: String = "jellyfin-androidtv",
	api: ApiClient,
) : AsyncPreferenceStore<Unit, Unit>() {
	// Replaced in tests only
	internal var remote: DisplayPreferencesRemote = ApiDisplayPreferencesRemote(api)

	// Only set after a successful load: the server document the values were read from
	@Volatile
	private var displayPreferencesDto: DisplayPreferencesDto? = null

	// The session the values were loaded with. After a user switch the values belong to the previous user, and the
	// session is swapped before the stores are loaded again, so a save in between would land in the next account.
	@Volatile
	private var loadedSession: Any? = null

	// One save of this document at a time, also for callers that don't go through a queue of their own, so an older
	// snapshot can't arrive after a newer one
	private val commitMutex = Mutex()

	// Read on the main thread while a commit may copy it on IO
	@Volatile
	private var cachedPreferences: MutableMap<String, String?> = Collections.synchronizedMap(mutableMapOf())

	// What was set here and is not saved yet, null for a value that was removed. Only this is sent: other devices and the
	// web client change the same document, and the rest of the values may be days old
	private val changes: MutableMap<String, String?> = Collections.synchronizedMap(mutableMapOf())

	/**
	 * Whether the values were loaded from the server. Until then the store holds the defaults and
	 * [commit] sends nothing, so settings that couldn't be loaded are never overwritten.
	 */
	val isLoaded: Boolean
		get() = displayPreferencesDto != null

	override val shouldUpdate: Boolean
		get() = !isLoaded

	override suspend fun commit(): Boolean = commitMutex.withLock {
		if (!isLoaded) return@withLock false
		if (remote.session != loadedSession) {
			Timber.w("Not saving displaypreferences of another session. (displayPreferencesId=$displayPreferencesId, app=$app)")
			return@withLock false
		}

		val pending = synchronized(changes) { changes.toMap() }
		if (pending.isEmpty()) return@withLock true

		try {
			val current = remote.get(displayPreferencesId, app)
			val removed = pending.filterValues { it == null }.keys
			// The user may have changed while the request was on its way
			if (remote.session != loadedSession) return@withLock false
			remote.update(displayPreferencesId, app, current.copy(customPrefs = current.customPrefs - removed + (pending - removed)))
			// A value that was set again meanwhile stays for the next save
			synchronized(changes) { pending.forEach { (key, value) -> if (changes[key] == value) changes.remove(key) } }
		} catch (err: ApiClientException) {
			Timber.e(err, "Unable to save displaypreferences. (displayPreferencesId=$displayPreferencesId, app=$app)")
			return@withLock false
		}

		true
	}

	/**
	 * Takes over the values [source] loaded, so everyone already holding this store sees them and it can save again.
	 * Does nothing while [source] isn't loaded.
	 */
	internal fun takeLoadedValues(source: DisplayPreferencesStore) {
		val dto = source.displayPreferencesDto ?: return
		val values = source.cachedPreferences
		cachedPreferences = Collections.synchronizedMap(synchronized(values) { values.toMutableMap() })
		changes.clear()
		loadedSession = source.loadedSession
		// Last: isLoaded turns true only once the values are in place
		displayPreferencesDto = dto
	}

	private fun set(key: String, value: String?) {
		changes[key] = value
		if (value == null) cachedPreferences.remove(key) else cachedPreferences[key] = value
	}

	override suspend fun update(): Boolean {
		// Taken before the request: values that arrive after a user switch still count as the previous user's
		val session = remote.session
		try {
			val result = remote.get(displayPreferencesId, app)
			cachedPreferences = Collections.synchronizedMap(result.customPrefs.toMutableMap())
			changes.clear()
			loadedSession = session
			displayPreferencesDto = result

			return true
		} catch (err: ApiClientException) {
			Timber.e(err, "Unable to retrieve displaypreferences. (displayPreferencesId=$displayPreferencesId, app=$app)")

			// Never keep values that weren't loaded now: after a session change they belong to the previous user,
			// and a commit would write them (or empty defaults) over the settings on the server
			displayPreferencesDto = null
			loadedSession = null
			cachedPreferences = Collections.synchronizedMap(mutableMapOf())
			changes.clear()

			return false
		}
	}

	override fun getInt(key: String, defaultValue: Int) =
		cachedPreferences[key]?.toIntOrNull() ?: defaultValue

	override fun getLong(key: String, defaultValue: Long) =
		cachedPreferences[key]?.toLongOrNull() ?: defaultValue

	override fun getFloat(key: String, defaultValue: Float) =
		cachedPreferences[key]?.toFloatOrNull() ?: defaultValue

	override fun getBool(key: String, defaultValue: Boolean) =
		cachedPreferences[key]?.toBooleanStrictOrNull() ?: defaultValue

	override fun getString(key: String, defaultValue: String) =
		cachedPreferences[key] ?: defaultValue

	override fun setInt(key: String, value: Int) = set(key, value.toString())

	override fun setLong(key: String, value: Long) = set(key, value.toString())

	override fun setFloat(key: String, value: Float) = set(key, value.toString())

	override fun setBool(key: String, value: Boolean) = set(key, value.toString())

	override fun setString(key: String, value: String) = set(key, value)

	override fun <T : Any> delete(preference: Preference<T>) {
		set(preference.key, null)
	}

	override fun <T : Enum<T>> getEnum(preference: Preference<T>): T {
		val stringValue = cachedPreferences[preference.key]
		return if (stringValue.isNullOrBlank()) preference.defaultValue
		else preference.type.java.enumConstants?.find {
			(it is PreferenceEnum && it.serializedName == stringValue) || it.name == stringValue
		} ?: preference.defaultValue
	}

	override fun <V : Enum<V>> setEnum(preference: Preference<*>, value: Enum<V>) =
		setString(
			preference.key, when (value) {
				is PreferenceEnum -> value.serializedName ?: value.name
				else -> value.name
			}
		)

	override fun runMigrations(body: MigrationContext<Unit, Unit>.() -> Unit) {
		TODO("The DisplayPreferencesStore does not support migrations")
	}
}
