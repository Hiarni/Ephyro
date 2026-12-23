package org.jellyfin.androidtv.ui.settings.screen.customization

import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.FocusFrameColor
import org.jellyfin.androidtv.preference.constant.FocusFrameStyle
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.focus.FOCUS_FRAME_HUE_MAX
import org.jellyfin.androidtv.ui.base.focus.FocusFrameChoice
import org.jellyfin.androidtv.ui.base.focus.FocusFrameLook
import org.jellyfin.androidtv.ui.base.focus.FocusFrameSettings
import org.jellyfin.androidtv.ui.base.focus.customFocusFrameColor
import org.jellyfin.androidtv.ui.base.focus.focusFrame
import org.jellyfin.androidtv.ui.base.focus.focusFrameColor
import org.jellyfin.androidtv.ui.base.form.ColorSwatch
import org.jellyfin.androidtv.ui.base.form.RadioButton
import org.jellyfin.androidtv.ui.base.form.RangeControl
import org.jellyfin.androidtv.ui.base.form.RangeControlDefaults
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListControl
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.design.Tokens
import org.koin.compose.koinInject

private const val HUE_STEP = 5
private const val HUE_GRADIENT_STOPS = 12

// Sample covers of the preview: a poster and a wide picture, with room around them for the widest glow
private val PreviewPosterWidth = 60.dp
private val PreviewPosterHeight = 90.dp
private val PreviewThumbWidth = 160.dp
private val PreviewPadding = 22.dp
private val PreviewGap = 40.dp
private val PlainCoverShape = RoundedCornerShape(0.dp)

/** Short summary of the frame settings for the entry that opens the page, e.g. "Moonglow · Moon white". */
@Composable
fun focusFrameLabel(choice: FocusFrameChoice): String {
	val style = stringResource(choice.style.nameRes)
	if (choice.style == FocusFrameStyle.OFF) return style
	return stringResource(R.string.pref_focus_frame_summary, style, stringResource(choice.color.nameRes))
}

@Composable
fun SettingsCustomizationFocusFrameScreen() {
	val settings = koinInject<FocusFrameSettings>()
	val userPreferences = koinInject<UserPreferences>()
	val rounded = remember { userPreferences[UserPreferences.coverRoundedCorners] }
	val coverShape = if (rounded) JellyfinTheme.shapes.medium else PlainCoverShape
	val choice by settings.choice
	val frameOn = choice.style != FocusFrameStyle.OFF

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.pref_libraries).uppercase()) },
				headingContent = { Text(stringResource(R.string.pref_focus_frame)) },
				captionContent = { Text(stringResource(R.string.pref_focus_frame_description)) },
			)
		}

		item { FocusFramePreview(settings.look, coverShape) }

		items(FocusFrameStyle.entries) { style ->
			ListButton(
				headingContent = { Text(stringResource(style.nameRes)) },
				captionContent = { Text(stringResource(style.descriptionRes)) },
				trailingContent = { RadioButton(checked = choice.style == style) },
				onClick = { settings.setStyle(style) },
				modifier = Modifier.focusKey("focus_frame_${style.name}", initialFocus = choice.style == style),
			)
		}

		item { ListSection(headingContent = { Text(stringResource(R.string.pref_focus_frame_color)) }) }

		items(FocusFrameColor.entries) { color ->
			ListButton(
				leadingContent = { ColorSwatch(color = focusFrameColor(color, choice.hue), modifier = Modifier.size(18.dp)) },
				headingContent = { Text(stringResource(color.nameRes)) },
				captionContent = if (color == UserPreferences.focusFrameColor.defaultValue) {
					{ Text(stringResource(R.string.pref_focus_frame_default)) }
				} else null,
				trailingContent = { RadioButton(checked = choice.color == color) },
				enabled = frameOn,
				onClick = { settings.setColor(color) },
				modifier = Modifier.focusKey("focus_frame_color_${color.name}"),
			)
		}

		item {
			CustomHueControl(
				hue = choice.hue,
				enabled = frameOn,
				focusKey = "focus_frame_hue",
				onHueChange = settings::setHue,
			)
		}
	}
}

/**
 * Two sample covers in the current cover shape with the chosen frame, as the focused card shows it. Not focusable;
 * room on every side, so the widest glow shows in full.
 */
@Composable
private fun FocusFramePreview(look: State<FocusFrameLook>, shape: CornerBasedShape) {
	val cover = Brush.verticalGradient(listOf(EphyroColors.SurfaceHigh, EphyroColors.Surface))
	Row(
		horizontalArrangement = Arrangement.spacedBy(PreviewGap, Alignment.CenterHorizontally),
		verticalAlignment = Alignment.CenterVertically,
		modifier = Modifier
			.fillMaxWidth()
			.padding(vertical = PreviewPadding),
	) {
		Box(
			modifier = Modifier
				.size(PreviewPosterWidth, PreviewPosterHeight)
				.focusFrame(shape, look)
				.background(cover, shape),
		)
		Box(
			modifier = Modifier
				.size(PreviewThumbWidth, PreviewPosterHeight)
				.focusFrame(shape, look)
				.background(cover, shape),
		)
	}
}

/**
 * The hue of a custom colour (focus frame, badges): left and right on the remote turn it, the dot shows the colour it
 * gives.
 */
@Composable
internal fun CustomHueControl(hue: Int, enabled: Boolean, focusKey: String, onHueChange: (Int) -> Unit) {
	val interactionSource = remember { MutableInteractionSource() }
	val hues = remember {
		Brush.horizontalGradient(
			List(HUE_GRADIENT_STOPS + 1) { customFocusFrameColor(it * (FOCUS_FRAME_HUE_MAX + 1) / HUE_GRADIENT_STOPS) },
		)
	}

	ListControl(
		headingContent = { Text(stringResource(R.string.pref_focus_frame_hue)) },
		captionContent = { Text(stringResource(R.string.pref_focus_frame_hue_description)) },
		interactionSource = interactionSource,
		enabled = enabled,
		modifier = Modifier.focusKey(focusKey),
	) {
		Row(verticalAlignment = Alignment.CenterVertically) {
			RangeControl(
				modifier = Modifier
					.height(4.dp)
					.weight(1f)
					.background(hues, RoundedCornerShape(2.dp)),
				interactionSource = interactionSource,
				min = 0f,
				max = FOCUS_FRAME_HUE_MAX.toFloat(),
				stepForward = HUE_STEP.toFloat(),
				value = hue.toFloat(),
				enabled = enabled,
				onValueChange = { onHueChange(it.toInt()) },
				colors = RangeControlDefaults.colors(
					backgroundColor = Color.Transparent,
					fillColor = Color.Transparent,
				),
			)

			Spacer(Modifier.width(Tokens.Space.spaceSm))

			ColorSwatch(color = customFocusFrameColor(hue), modifier = Modifier.size(18.dp))

			Spacer(Modifier.width(Tokens.Space.spaceSm))

			Box(
				modifier = Modifier.sizeIn(minWidth = 40.dp),
				contentAlignment = Alignment.CenterEnd,
			) {
				Text(stringResource(R.string.pref_focus_frame_hue_value, hue))
			}
		}
	}
}
