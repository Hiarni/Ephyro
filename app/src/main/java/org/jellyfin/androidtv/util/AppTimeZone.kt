package org.jellyfin.androidtv.util

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.icu.text.TimeZoneNames
import androidx.core.content.ContextCompat
import androidx.preference.PreferenceManager
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.startup.StartupActivity
import java.text.Collator
import java.time.Instant
import java.util.Locale
import java.util.TimeZone

/**
 * The time zone chosen in the settings, for devices that are set to the wrong one. It becomes the default of the whole
 * process, so the clock, end times and the TV guide always agree. The Jellyfin SDK keeps the default zone it saw first,
 * so a choice only takes effect with a new process: [choose] restarts the app.
 */
object AppTimeZone {
	/** Stored for "as the device". */
	const val AUTOMATIC = ""
	const val UTC = "UTC"

	/** The zone the device is set to, also while another one is chosen. */
	@Volatile
	var system: TimeZone = TimeZone.getDefault()
		private set

	/** The chosen zone, or [AUTOMATIC]; one this device does not know counts as not chosen. */
	fun chosen(context: Context): String = PreferenceManager.getDefaultSharedPreferences(context)
		.getString(UserPreferences.timeZone.key, AUTOMATIC).orEmpty()
		.let { if (isKnown(it)) it else AUTOMATIC }

	fun isKnown(id: String): Boolean = id in TimeZone.getAvailableIDs()

	/** Called first thing in the process, before anything reads the time zone. */
	fun install(application: Application) = apply(chosen(application))

	/**
	 * Android puts its own zone back as the default when the one of the device changes: apply the chosen one again. Only
	 * from [Application.onCreate] on, registering needs the application context.
	 */
	fun keep(application: Application) {
		val receiver = object : BroadcastReceiver() {
			override fun onReceive(context: Context, intent: Intent) = apply(chosen(application))
		}
		ContextCompat.registerReceiver(
			application,
			receiver,
			IntentFilter(Intent.ACTION_TIMEZONE_CHANGED),
			ContextCompat.RECEIVER_NOT_EXPORTED,
		)
	}

	internal fun apply(id: String) {
		// Without a default the device's zone is read again
		TimeZone.setDefault(null)
		system = TimeZone.getDefault()
		if (id != AUTOMATIC) TimeZone.setDefault(TimeZone.getTimeZone(id))
	}

	/** Stores [id] and starts the app again with it. */
	fun choose(context: Context, id: String) {
		// Written at once: the process ends right after
		PreferenceManager.getDefaultSharedPreferences(context).edit().putString(UserPreferences.timeZone.key, id).commit()
		context.startActivity(Intent(context, StartupActivity::class.java).apply {
			addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
		})
		Runtime.getRuntime().exit(0)
	}
}

/** The parts of the world the zones are listed under; [prefixes] are the first part of their ids. */
enum class TimeZoneRegion(vararg val prefixes: String) {
	EUROPE("Europe", "Arctic"),
	AMERICA("America"),
	ASIA("Asia"),
	AFRICA("Africa"),
	AUSTRALIA("Australia"),
	ATLANTIC("Atlantic"),
	INDIAN_OCEAN("Indian"),
	PACIFIC("Pacific"),
	ANTARCTICA("Antarctica");

	companion object {
		fun of(id: String): TimeZoneRegion? = id.substringBefore('/', "").let { prefix -> entries.firstOrNull { prefix in it.prefixes } }
	}
}

object TimeZoneCities {
	/** The zones of [region] with the names of their cities, by name. */
	fun of(region: TimeZoneRegion, locale: Locale): List<Pair<String, String>> {
		val collator = Collator.getInstance(locale)
		return available()
			.filter { TimeZoneRegion.of(it) == region }
			.map { it to name(it, locale) }
			.sortedWith { a, b -> collator.compare(a.second, b.second) }
	}

	/** One zone for each place, without the old and doubled names; a device before Android 7 lists those too. */
	private fun available(): Collection<String> = when {
		AndroidVersion.isAtLeastN -> android.icu.util.TimeZone.getAvailableIDs(
			android.icu.util.TimeZone.SystemTimeZoneType.CANONICAL_LOCATION,
			null,
			null,
		)

		else -> TimeZone.getAvailableIDs().toSet()
	}

	/** The city of the zone [id] in the language of the app ("Wien"). */
	fun name(id: String, locale: Locale): String = when {
		id == AppTimeZone.UTC -> id
		AndroidVersion.isAtLeastN -> TimeZoneNames.getInstance(locale).getExemplarLocationName(id)
		else -> null
	} ?: cityFromId(id)

	internal fun cityFromId(id: String): String = id.substringAfterLast('/').replace('_', ' ')

	/** How far the zone [id] is from UTC [now], with summer time ("UTC+02:00"). */
	fun offset(id: String, now: Instant = Instant.now()): String {
		val offset = TimeZone.getTimeZone(id).toZoneId().rules.getOffset(now)
		return if (offset.totalSeconds == 0) "UTC" else "UTC$offset"
	}
}
