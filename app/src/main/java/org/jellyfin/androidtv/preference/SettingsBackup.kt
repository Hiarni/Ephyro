package org.jellyfin.androidtv.preference

import android.annotation.SuppressLint
import android.content.SharedPreferences
import org.jellyfin.androidtv.preference.store.DisplayPreferencesRemote
import org.jellyfin.preference.store.SharedPreferenceStore
import org.jellyfin.sdk.api.client.exception.ApiClientException
import timber.log.Timber
import java.time.Instant

/**
 * A copy of the settings of this device in the account of the user on their server, for another device to take over.
 * Settings the server keeps anyway (libraries, home sections, guide) are not in it, nor are those that depend on what
 * the device and what is connected to it can do ([DEVICE_KEYS]).
 */
class SettingsBackup internal constructor(
	private val preferences: SharedPreferences,
	private val remote: DisplayPreferencesRemote,
	private val now: () -> Instant = Instant::now,
) {
	/** What is known about the copy on the server. */
	data class Info(val saved: Instant, val device: String)

	sealed interface Result {
		data class Done(val info: Info) : Result

		/** There is no copy yet. */
		data object None : Result

		/** The copy comes from a newer version of the app, whose settings this one can not read. */
		data object Newer : Result
		data object Failed : Result
	}

	suspend fun info(): Result = request {
		info(remote.get(DOCUMENT, CLIENT).customPrefs)?.let(Result::Done) ?: Result.None
	}

	suspend fun save(device: String): Result = request {
		val info = Info(now(), device)
		val values = preferences.all.filterKeys(::isShared).mapNotNull { (key, value) -> encode(value)?.let { PREFIX + key to it } }
		val document = remote.get(DOCUMENT, CLIENT)
		remote.update(
			DOCUMENT, CLIENT,
			document.copy(
				customPrefs = values.toMap() + mapOf(
					KEY_SAVED to info.saved.toEpochMilli().toString(),
					KEY_DEVICE to device,
					KEY_VERSION to preferences.getInt(VERSION, -1).toString(),
				)
			)
		)
		Result.Done(info)
	}

	/**
	 * Replaces the settings of this device by the copy. They are read when the app starts, so it has to start anew
	 * right after; then the migrations bring those of an older version up to date.
	 */
	@SuppressLint("ApplySharedPref")
	suspend fun restore(): Result = request {
		val stored = remote.get(DOCUMENT, CLIENT).customPrefs
		val info = info(stored) ?: return@request Result.None
		val version = stored[KEY_VERSION]?.toIntOrNull() ?: return@request Result.None
		if (version > preferences.getInt(VERSION, -1)) return@request Result.Newer

		val editor = preferences.edit()
		// What the other device never changed goes back to its default here, too
		preferences.all.keys.filter(::isShared).forEach(editor::remove)
		for ((name, value) in stored) {
			val key = name.removePrefix(PREFIX)
			if (name.startsWith(PREFIX) && isShared(key) && value != null) editor.decode(key, value)
		}
		editor.putInt(VERSION, version)
		// Written before the app ends
		if (editor.commit()) Result.Done(info) else Result.Failed
	}

	private suspend fun request(block: suspend () -> Result): Result = try {
		block()
	} catch (error: ApiClientException) {
		Timber.w(error, "Unable to reach the copy of the settings")
		Result.Failed
	}

	private fun info(stored: Map<String, String?>): Info? {
		val saved = stored[KEY_SAVED]?.toLongOrNull() ?: return null
		return Info(Instant.ofEpochMilli(saved), stored[KEY_DEVICE].orEmpty())
	}

	private fun isShared(key: String) = key != VERSION && key !in DEVICE_KEYS

	private fun encode(value: Any?): String? = when (value) {
		is Boolean -> "b$value"
		is Int -> "i$value"
		is Long -> "l$value"
		is Float -> "f$value"
		is String -> "s$value"
		else -> null
	}

	private fun SharedPreferences.Editor.decode(key: String, stored: String) {
		val value = stored.drop(1)
		when (stored.firstOrNull()) {
			'b' -> value.toBooleanStrictOrNull()?.let { putBoolean(key, it) }
			'i' -> value.toIntOrNull()?.let { putInt(key, it) }
			'l' -> value.toLongOrNull()?.let { putLong(key, it) }
			'f' -> value.toFloatOrNull()?.let { putFloat(key, it) }
			's' -> putString(key, value)
		}
	}

	companion object {
		private const val DOCUMENT = "ephyro-settings"
		private const val CLIENT = "ephyro"
		private const val PREFIX = "pref."
		private const val KEY_SAVED = "saved"
		private const val KEY_DEVICE = "device"
		private const val KEY_VERSION = "version"
		private val VERSION = SharedPreferenceStore.VERSION.key

		/** Decoders, sound output, screen, installed apps and strength of a device. */
		internal val DEVICE_KEYS: Set<String> = setOf(
			UserPreferences.lightModeEnabled,
			UserPreferences.maxBitrate,
			UserPreferences.useExternalPlayer,
			UserPreferences.externalPlayerComponentName,
			UserPreferences.refreshRateSwitchingBehavior,
			UserPreferences.preferExoPlayerFfmpeg,
			UserPreferences.userAVCLevel,
			UserPreferences.userHEVCLevel,
			UserPreferences.bufferLength,
			UserPreferences.tunnelingEnabled,
			UserPreferences.transcodeBehavior,
			UserPreferences.audioBehaviour,
			UserPreferences.audioDelay,
			UserPreferences.bitstreamAc3,
			UserPreferences.bitstreamEac3,
			UserPreferences.bitstreamDts,
			UserPreferences.bitstreamTrueHd,
			UserPreferences.hdr10Override,
			UserPreferences.hdr10PlusOverride,
			UserPreferences.doviProfile5Override,
			UserPreferences.doviProfile7Override,
			UserPreferences.doviProfile8Override,
			UserPreferences.liveTvDirectPlayEnabled,
			UserPreferences.debuggingEnabled,
			UserPreferences.videoStartDelay,
			UserPreferences.softwareCodecsEnabled,
			UserPreferences.fmp4TranscodingEnabled,
			UserPreferences.trailerPlayer,
		).mapTo(mutableSetOf()) { it.key }
	}
}
