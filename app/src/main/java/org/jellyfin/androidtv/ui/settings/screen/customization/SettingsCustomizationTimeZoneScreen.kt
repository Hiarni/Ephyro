package org.jellyfin.androidtv.ui.settings.screen.customization

import android.text.format.DateFormat
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.RadioButton
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.composable.rememberCurrentTime
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.androidtv.util.AppTimeZone
import org.jellyfin.androidtv.util.TimeZoneCities
import org.jellyfin.androidtv.util.TimeZoneRegion
import org.jellyfin.androidtv.util.locale
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.TimeZone

private val TimeZoneRegion.nameRes: Int
	get() = when (this) {
		TimeZoneRegion.EUROPE -> R.string.time_zone_europe
		TimeZoneRegion.AMERICA -> R.string.time_zone_america
		TimeZoneRegion.ASIA -> R.string.time_zone_asia
		TimeZoneRegion.AFRICA -> R.string.time_zone_africa
		TimeZoneRegion.AUSTRALIA -> R.string.time_zone_australia
		TimeZoneRegion.ATLANTIC -> R.string.time_zone_atlantic
		TimeZoneRegion.INDIAN_OCEAN -> R.string.time_zone_indian_ocean
		TimeZoneRegion.PACIFIC -> R.string.time_zone_pacific
		TimeZoneRegion.ANTARCTICA -> R.string.time_zone_antarctica
	}

/** "Wien", or "Automatisch" while the device decides. */
@Composable
fun timeZoneLabel(): String {
	val context = LocalContext.current
	val id = AppTimeZone.chosen(context)
	return if (id == AppTimeZone.AUTOMATIC) stringResource(R.string.time_zone_automatic) else TimeZoneCities.name(id, context.locale)
}

/** The time in the zone [id] right now and its distance from UTC, so the right one is found by looking at a watch. */
@Composable
private fun zoneTime(id: String): String {
	val context = LocalContext.current
	// Read only to be composed again every minute
	val minute = rememberCurrentTime().value
	return remember(id, minute) {
		val pattern = if (DateFormat.is24HourFormat(context)) "H:mm" else "h:mm a"
		val time = DateTimeFormatter.ofPattern(pattern, context.locale)
			.format(Instant.now().atZone(TimeZone.getTimeZone(id).toZoneId()))
		"$time · ${TimeZoneCities.offset(id)}"
	}
}

@Composable
private fun ZoneButton(id: String, heading: String, caption: String, chosen: String) {
	val context = LocalContext.current
	val router = LocalRouter.current

	ListButton(
		headingContent = { Text(heading) },
		captionContent = { Text(caption) },
		trailingContent = { RadioButton(checked = chosen == id) },
		onClick = { if (chosen == id) router.back() else AppTimeZone.choose(context, id) },
		modifier = Modifier.focusKey("time_zone_$id", initialFocus = chosen == id)
	)
}

/** The zone of the device, the parts of the world and UTC. */
@Composable
fun SettingsCustomizationTimeZoneScreen() {
	val router = LocalRouter.current
	val context = LocalContext.current
	val chosen = remember { AppTimeZone.chosen(context) }
	val chosenRegion = TimeZoneRegion.of(chosen)

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.pref_clock).uppercase()) },
				headingContent = { Text(stringResource(R.string.pref_time_zone)) },
				captionContent = { Text(stringResource(R.string.pref_time_zone_description)) },
			)
		}

		item {
			val system = AppTimeZone.system.id
			ZoneButton(
				id = AppTimeZone.AUTOMATIC,
				heading = stringResource(R.string.time_zone_automatic),
				caption = stringResource(R.string.time_zone_device, TimeZoneCities.name(system, context.locale), zoneTime(system)),
				chosen = chosen,
			)
		}

		items(TimeZoneRegion.entries) { region ->
			ListButton(
				headingContent = { Text(stringResource(region.nameRes)) },
				captionContent = if (region == chosenRegion) {
					{ Text("${TimeZoneCities.name(chosen, context.locale)} · ${zoneTime(chosen)}") }
				} else null,
				onClick = { router.push(Routes.CUSTOMIZATION_TIME_ZONE_REGION, mapOf("region" to region.name)) },
				modifier = Modifier.focusKey("time_zone_region_${region.name}", initialFocus = region == chosenRegion)
			)
		}

		item {
			ZoneButton(id = AppTimeZone.UTC, heading = AppTimeZone.UTC, caption = zoneTime(AppTimeZone.UTC), chosen = chosen)
		}
	}
}

@Composable
fun SettingsCustomizationTimeZoneRegionScreen(region: TimeZoneRegion) {
	val context = LocalContext.current
	val chosen = remember { AppTimeZone.chosen(context) }
	val cities = remember(region) { TimeZoneCities.of(region, context.locale) }

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.pref_time_zone).uppercase()) },
				headingContent = { Text(stringResource(region.nameRes)) },
				captionContent = { Text(stringResource(R.string.pref_time_zone_description)) },
			)
		}

		items(cities, key = { (id, _) -> id }) { (id, city) ->
			ZoneButton(id = id, heading = city, caption = zoneTime(id), chosen = chosen)
		}
	}
}
