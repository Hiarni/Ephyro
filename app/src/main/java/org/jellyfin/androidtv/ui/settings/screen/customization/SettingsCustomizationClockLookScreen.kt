package org.jellyfin.androidtv.ui.settings.screen.customization

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.ClockHours
import org.jellyfin.androidtv.preference.constant.ClockStyle
import org.jellyfin.androidtv.preference.constant.FocusFrameColor
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.clock.CLOCK_SIZE_STEP
import org.jellyfin.androidtv.ui.base.clock.Clock
import org.jellyfin.androidtv.ui.base.clock.ClockLook
import org.jellyfin.androidtv.ui.base.clock.ClockPlace
import org.jellyfin.androidtv.ui.base.clock.ClockSettings
import org.jellyfin.androidtv.ui.base.focus.focusFrameColor
import org.jellyfin.androidtv.ui.base.form.Checkbox
import org.jellyfin.androidtv.ui.base.form.ColorSwatch
import org.jellyfin.androidtv.ui.base.form.RadioButton
import org.jellyfin.androidtv.ui.base.form.RangeControl
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListControl
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.koin.compose.koinInject

// Room for the largest clock of a header; the screensaver's is shown as large as fits
private val PreviewHeight = 104.dp
private val PreviewMaxClock = 80.dp

/** Short summary of a clock for the entry that opens its page, e.g. "Minute ring · Lavender". */
@Composable
fun clockLookLabel(look: ClockLook): String =
	stringResource(R.string.pref_focus_frame_summary, stringResource(look.style.nameRes), stringResource(look.color.nameRes))

/** How the clock at [place] looks: style, what it shows, size and colour, with the running clock above. */
@Composable
fun SettingsCustomizationClockLookScreen(place: ClockPlace) {
	val router = LocalRouter.current
	val settings = koinInject<ClockSettings>()
	val look by settings.look(place)

	SettingsColumn {
		item { ClockHeading(place, R.string.pref_clock_look) }
		item { ClockPreview(look) }

		items(ClockStyle.entries) { style ->
			ListButton(
				headingContent = { Text(stringResource(style.nameRes)) },
				trailingContent = { RadioButton(checked = look.style == style) },
				onClick = { settings.change(place) { it.copy(style = style) } },
				modifier = Modifier.focusKey("clock_style_${style.name}", initialFocus = look.style == style),
			)
		}

		item { ListSection(headingContent = { Text(stringResource(R.string.pref_clock_options)) }) }

		item {
			ClockSizeControl(
				size = look.size,
				sizes = place.sizes,
				onSizeChange = { size -> settings.change(place) { it.copy(size = size) } },
			)
		}

		item {
			ListButton(
				leadingContent = { ColorSwatch(color = look.drawColor, modifier = Modifier.size(18.dp)) },
				headingContent = { Text(stringResource(R.string.pref_focus_frame_color)) },
				captionContent = { Text(stringResource(look.color.nameRes)) },
				onClick = { router.push(Routes.CUSTOMIZATION_CLOCK_COLOR, mapOf("place" to place.name)) },
				modifier = Modifier.focusKey("clock_color"),
			)
		}

		item {
			ListButton(
				headingContent = { Text(stringResource(R.string.pref_clock_date)) },
				trailingContent = { Checkbox(checked = look.date) },
				onClick = { settings.change(place) { it.copy(date = !it.date) } },
				modifier = Modifier.focusKey("clock_date"),
			)
		}

		item {
			ListButton(
				headingContent = { Text(stringResource(R.string.pref_clock_seconds)) },
				trailingContent = { Checkbox(checked = look.seconds) },
				onClick = { settings.change(place) { it.copy(seconds = !it.seconds) } },
				modifier = Modifier.focusKey("clock_seconds"),
			)
		}

		item { ListSection(headingContent = { Text(stringResource(R.string.pref_clock_hours)) }) }

		items(ClockHours.entries) { hours ->
			ListButton(
				headingContent = { Text(stringResource(hours.nameRes)) },
				trailingContent = { RadioButton(checked = look.hours == hours) },
				// A dial has no other hours
				enabled = look.style != ClockStyle.ANALOG,
				onClick = { settings.change(place) { it.copy(hours = hours) } },
				modifier = Modifier.focusKey("clock_hours_${hours.name}"),
			)
		}
	}
}

/** The colour of the clock at [place]: presets and the custom colour with its hue. */
@Composable
fun SettingsCustomizationClockColorScreen(place: ClockPlace) {
	val settings = koinInject<ClockSettings>()
	val look by settings.look(place)
	val defaults = if (place == ClockPlace.APP) UserPreferences.clockLook else UserPreferences.screensaverClockLook
	val defaultColor = defaults.color.defaultValue

	SettingsColumn {
		item { ClockHeading(place, R.string.pref_focus_frame_color) }
		item { ClockPreview(look) }

		items(FocusFrameColor.entries) { color ->
			ListButton(
				leadingContent = { ColorSwatch(color = focusFrameColor(color, look.hue), modifier = Modifier.size(18.dp)) },
				headingContent = { Text(stringResource(color.nameRes)) },
				captionContent = if (color == defaultColor) {
					{ Text(stringResource(R.string.pref_focus_frame_default)) }
				} else null,
				trailingContent = { RadioButton(checked = look.color == color) },
				onClick = { settings.change(place) { it.copy(color = color) } },
				modifier = Modifier.focusKey("clock_color_${color.name}", initialFocus = look.color == color),
			)
		}

		item {
			CustomHueControl(
				hue = look.hue,
				enabled = true,
				focusKey = "clock_hue",
				onHueChange = { hue -> settings.change(place) { it.copy(color = FocusFrameColor.CUSTOM, hue = hue) } },
			)
		}
	}
}

@Composable
private fun ClockHeading(place: ClockPlace, headingRes: Int) = ListSection(
	overlineContent = {
		Text(stringResource(if (place == ClockPlace.APP) R.string.pref_clock else R.string.pref_clock_screensaver).uppercase())
	},
	headingContent = { Text(stringResource(headingRes)) },
)

/** The running clock as chosen. Not focusable. */
@Composable
private fun ClockPreview(look: ClockLook) = Box(
	contentAlignment = Alignment.Center,
	modifier = Modifier
		.padding(vertical = 8.dp)
		.fillMaxWidth()
		.height(PreviewHeight)
		.background(EphyroColors.Background, JellyfinTheme.shapes.medium),
) {
	Clock(look = look, maxHeight = PreviewMaxClock)
}

@Composable
private fun ClockSizeControl(size: Int, sizes: IntRange, onSizeChange: (Int) -> Unit) {
	val interactionSource = remember { MutableInteractionSource() }
	ListControl(
		headingContent = { Text(stringResource(R.string.pref_clock_size)) },
		interactionSource = interactionSource,
		modifier = Modifier.focusKey("clock_size"),
	) {
		Row(verticalAlignment = Alignment.CenterVertically) {
			RangeControl(
				modifier = Modifier
					.height(4.dp)
					.weight(1f),
				interactionSource = interactionSource,
				min = sizes.first.toFloat(),
				max = sizes.last.toFloat(),
				stepForward = CLOCK_SIZE_STEP.toFloat(),
				value = size.toFloat(),
				onValueChange = { onSizeChange(it.toInt()) },
			)
			Spacer(Modifier.width(8.dp))
			Box(modifier = Modifier.sizeIn(minWidth = 48.dp), contentAlignment = Alignment.CenterEnd) {
				Text(stringResource(R.string.pref_ui_scale_value, size))
			}
		}
	}
}
