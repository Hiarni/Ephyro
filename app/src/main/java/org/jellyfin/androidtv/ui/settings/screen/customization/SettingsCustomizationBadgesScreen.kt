package org.jellyfin.androidtv.ui.settings.screen.customization

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.CardBadgeColor
import org.jellyfin.androidtv.preference.constant.CardBadgeCountFrom
import org.jellyfin.androidtv.preference.constant.CardBadgeOpacity
import org.jellyfin.androidtv.preference.constant.CardBadgePosition
import org.jellyfin.androidtv.preference.constant.CardBadgeShape
import org.jellyfin.androidtv.preference.constant.CardBadgeSize
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.badge.CardBadgeCategory
import org.jellyfin.androidtv.ui.base.badge.CardBadgeChoice
import org.jellyfin.androidtv.ui.base.badge.CardBadgeData
import org.jellyfin.androidtv.ui.base.badge.CardBadgeKind
import org.jellyfin.androidtv.ui.base.badge.CardBadgeLook
import org.jellyfin.androidtv.ui.base.badge.CardBadgeSettings
import org.jellyfin.androidtv.ui.base.badge.CardBadgeValue
import org.jellyfin.androidtv.ui.base.badge.cardBadgeArt
import org.jellyfin.androidtv.ui.base.badge.cardBadgeColor
import org.jellyfin.androidtv.ui.base.badge.cardBadges
import org.jellyfin.androidtv.ui.base.form.Checkbox
import org.jellyfin.androidtv.ui.base.form.ColorSwatch
import org.jellyfin.androidtv.ui.base.form.RadioButton
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.preference.PreferenceEnum
import org.koin.compose.koinInject

// Sample covers of the preview at the size of the cards in the rows (poster and square), so the badges show their size
private val PreviewPosterWidth = 100.dp
private val PreviewPosterHeight = 150.dp
private val PreviewSquare = 100.dp
private val PreviewPadding = 12.dp
private val PreviewGap = 12.dp
private val PlainCoverShape = RoundedCornerShape(0.dp)
private val NoProgress = CardBadgeValue { Float.NaN }
private val SomeProgress = CardBadgeValue { 0.35f }

// What the sample covers show: a series with many new episodes that is a favourite, a watched film still running,
// a favourite album
private val PreviewSeries = CardBadgeData(category = CardBadgeCategory.SERIES, unplayedCount = 12, favorite = true)
private val PreviewFilm = CardBadgeData(category = CardBadgeCategory.MOVIES, watched = true)
private val PreviewAlbum = CardBadgeData(category = CardBadgeCategory.MUSIC, favorite = true)

/** One sample cover of the preview. */
private data class PreviewCover(val data: CardBadgeData, val progress: Boolean = false, val square: Boolean = false)

private val PreviewCovers = listOf(PreviewCover(PreviewSeries), PreviewCover(PreviewFilm, progress = true), PreviewCover(PreviewAlbum, square = true))

/** Sample covers with everything a card of [category] can show: something new, something started, something watched. */
private fun previewCovers(category: CardBadgeCategory): List<PreviewCover> {
	val square = category == CardBadgeCategory.MUSIC || category == CardBadgeCategory.PHOTOS
	return listOf(
		PreviewCover(CardBadgeData(category = category, unplayedCount = 12, favorite = true), square = square),
		PreviewCover(CardBadgeData(category = category, watched = true), progress = true, square = square),
	)
}

/** The options of the badges with a page of their own, by the name in the route. */
enum class CardBadgeOption(val route: String) {
	SHAPE("shape"),
	SIZE("size"),
	POSITION("position"),
	OPACITY("opacity"),
	COUNT_FROM("count-from"),
}

/** Short summary of the badge settings for the entry that opens the page, e.g. "Glass · Top right". */
@Composable
fun cardBadgesLabel(choice: CardBadgeChoice): String {
	val anyBadge = choice.count.enabled || choice.watched.enabled || choice.favorite.enabled
	if (!anyBadge) {
		return stringResource(if (choice.progress.enabled) R.string.pref_card_badges_progress_only else R.string.pref_card_badges_off)
	}
	return stringResource(
		R.string.pref_card_badges_summary,
		stringResource(choice.shape.nameRes),
		stringResource(choice.position.nameRes),
	)
}

@Composable
fun SettingsCustomizationBadgesScreen() {
	val router = LocalRouter.current
	val settings = koinInject<CardBadgeSettings>()
	val coverShape = rememberCoverShape()
	val choice by settings.choice
	val anyBadge = choice.count.enabled || choice.watched.enabled || choice.favorite.enabled

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.pref_libraries).uppercase()) },
				headingContent = { Text(stringResource(R.string.pref_card_badges)) },
				captionContent = { Text(stringResource(R.string.pref_card_badges_description)) },
			)
		}

		item { CardBadgePreview(settings.look, coverShape) }

		item { ListSection(headingContent = { Text(stringResource(R.string.pref_card_badges_kinds)) }) }

		items(CardBadgeKind.entries) { kind ->
			val enabled = choice.kind(kind).enabled
			ListButton(
				headingContent = { Text(stringResource(kind.nameRes)) },
				trailingContent = { Checkbox(checked = enabled) },
				onClick = { settings.setEnabled(kind, !enabled) },
				modifier = Modifier.focusKey("card_badges_${kind.name}"),
			)
		}

		item {
			ListSection(
				headingContent = { Text(stringResource(R.string.pref_card_badges_categories)) },
				captionContent = { Text(stringResource(R.string.pref_card_badges_categories_description)) },
			)
		}

		items(CardBadgeCategory.entries) { category ->
			ListButton(
				headingContent = { Text(stringResource(category.nameRes)) },
				captionContent = { Text(categoryLabel(choice, category)) },
				onClick = { router.push(Routes.CUSTOMIZATION_BADGES_CATEGORY, mapOf("category" to category.key)) },
				modifier = Modifier.focusKey("card_badges_category_${category.key}"),
			)
		}

		item { ListSection(headingContent = { Text(stringResource(R.string.pref_card_badges_look)) }) }

		val openOption = { option: CardBadgeOption ->
			router.push(Routes.CUSTOMIZATION_BADGES_OPTION, mapOf("option" to option.route))
		}
		optionEntry(CardBadgeOption.SHAPE, choice.shape.nameRes, anyBadge, openOption)
		optionEntry(CardBadgeOption.SIZE, choice.size.nameRes, anyBadge, openOption)
		optionEntry(CardBadgeOption.POSITION, choice.position.nameRes, anyBadge, openOption)
		optionEntry(CardBadgeOption.OPACITY, choice.opacity.nameRes, anyBadge, openOption)

		item { ListSection(headingContent = { Text(stringResource(R.string.pref_card_badges_number)) }) }

		optionEntry(CardBadgeOption.COUNT_FROM, choice.countFrom.nameRes, choice.count.enabled, openOption)

		item {
			ListButton(
				headingContent = { Text(stringResource(R.string.pref_card_badges_count_capped)) },
				captionContent = { Text(stringResource(R.string.pref_card_badges_count_capped_description)) },
				trailingContent = { Checkbox(checked = choice.countCapped) },
				enabled = choice.count.enabled,
				onClick = { settings.setCountCapped(!choice.countCapped) },
				modifier = Modifier.focusKey("card_badges_count_capped"),
			)
		}

		item { ListSection(headingContent = { Text(stringResource(R.string.pref_card_badges_colors)) }) }

		items(CardBadgeKind.entries) { kind ->
			val kindChoice = choice.kind(kind)
			ListButton(
				leadingContent = {
					ColorSwatch(color = cardBadgeColor(kindChoice.color, kindChoice.hue), modifier = Modifier.size(18.dp))
				},
				headingContent = { Text(stringResource(kind.nameRes)) },
				captionContent = { Text(stringResource(kindChoice.color.nameRes)) },
				enabled = kindChoice.enabled,
				onClick = { router.push(Routes.CUSTOMIZATION_BADGES_COLOR, mapOf("kind" to kind.name)) },
				modifier = Modifier.focusKey("card_badges_color_${kind.name}"),
			)
		}
	}
}

/** What the covers of [category] show, e.g. "Watched mark · Favorite heart". */
@Composable
private fun categoryLabel(choice: CardBadgeChoice, category: CardBadgeCategory): String {
	val shown = category.offered.filter { choice.kind(it).enabled && choice.hidden.shows(category, it) }
	if (shown.isEmpty()) return stringResource(R.string.pref_card_badges_off)
	return shown.map { stringResource(it.shortNameRes) }.joinToString(" · ")
}

/** Which kinds of badges the covers of one [category] show. */
@Composable
fun SettingsCustomizationBadgeCategoryScreen(category: CardBadgeCategory) {
	val settings = koinInject<CardBadgeSettings>()
	val coverShape = rememberCoverShape()
	val choice by settings.choice

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.pref_card_badges).uppercase()) },
				headingContent = { Text(stringResource(category.nameRes)) },
				captionContent = if (category == CardBadgeCategory.RECORDINGS) {
					{ Text(stringResource(R.string.pref_card_badges_recordings_description)) }
				} else null,
			)
		}

		item { CardBadgePreview(settings.look, coverShape, remember(category) { previewCovers(category) }) }

		items(category.offered.toList()) { kind ->
			// Switched off for all covers on the page before: nothing to choose here
			val enabled = choice.kind(kind).enabled
			val shown = choice.hidden.shows(category, kind)
			ListButton(
				headingContent = { Text(stringResource(kind.nameRes)) },
				captionContent = if (enabled) null else {
					{ Text(stringResource(R.string.pref_card_badges_off_everywhere)) }
				},
				trailingContent = { Checkbox(checked = enabled && shown) },
				enabled = enabled,
				onClick = { settings.setShown(category, kind, !shown) },
				modifier = Modifier.focusKey("card_badges_category_kind_${kind.name}"),
			)
		}
	}
}

/** The entry of an option on the main page: its name, the current value, opens the option's page. */
private fun LazyListScope.optionEntry(
	option: CardBadgeOption,
	valueRes: Int,
	enabled: Boolean,
	open: (CardBadgeOption) -> Unit,
) {
	item {
		ListButton(
			headingContent = { Text(stringResource(option.headingRes)) },
			captionContent = { Text(stringResource(valueRes)) },
			enabled = enabled,
			onClick = { open(option) },
			modifier = Modifier.focusKey("card_badges_option_${option.route}"),
		)
	}
}

/** One option of the badges (shape, size, corner, opacity, number from) to pick, with the preview above it. */
@Composable
fun SettingsCustomizationBadgeOptionScreen(option: CardBadgeOption) {
	val settings = koinInject<CardBadgeSettings>()
	val coverShape = rememberCoverShape()
	val choice by settings.choice
	val default = CardBadgeChoice.Default

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.pref_card_badges).uppercase()) },
				headingContent = { Text(stringResource(option.headingRes)) },
				captionContent = option.descriptionRes?.let { res -> { Text(stringResource(res)) } },
			)
		}

		item { CardBadgePreview(settings.look, coverShape) }

		when (option) {
			CardBadgeOption.SHAPE -> items(CardBadgeShape.entries) { shape ->
				ListButton(
					headingContent = { Text(stringResource(shape.nameRes)) },
					captionContent = { Text(stringResource(shape.descriptionRes)) },
					trailingContent = { RadioButton(checked = choice.shape == shape) },
					onClick = { settings.setShape(shape) },
					modifier = Modifier.focusKey("card_badges_shape_${shape.name}", initialFocus = choice.shape == shape),
				)
			}

			CardBadgeOption.SIZE -> choices(CardBadgeSize.entries, choice.size, default.size, settings::setSize)
			CardBadgeOption.POSITION -> choices(CardBadgePosition.entries, choice.position, default.position, settings::setPosition)
			CardBadgeOption.OPACITY -> choices(CardBadgeOpacity.entries, choice.opacity, default.opacity, settings::setOpacity)
			CardBadgeOption.COUNT_FROM -> choices(CardBadgeCountFrom.entries, choice.countFrom, default.countFrom, settings::setCountFrom)
		}
	}
}

private val CardBadgeOption.headingRes: Int
	get() = when (this) {
		CardBadgeOption.SHAPE -> R.string.pref_card_badges_shape
		CardBadgeOption.SIZE -> R.string.pref_card_badges_size
		CardBadgeOption.POSITION -> R.string.pref_card_badges_position
		CardBadgeOption.OPACITY -> R.string.pref_card_badges_opacity
		CardBadgeOption.COUNT_FROM -> R.string.pref_card_badges_count_from
	}

private val CardBadgeOption.descriptionRes: Int?
	get() = when (this) {
		CardBadgeOption.SIZE -> R.string.pref_card_badges_size_description
		CardBadgeOption.POSITION -> R.string.pref_card_badges_position_description
		else -> null
	}

/** Radio buttons for the entries of an option, the default marked; picking one keeps the page open for the preview. */
private fun <T> LazyListScope.choices(
	entries: List<T>,
	selected: T,
	default: T,
	onSelect: (T) -> Unit,
) where T : Enum<T>, T : PreferenceEnum {
	items(entries) { entry ->
		ListButton(
			headingContent = { Text(stringResource(entry.nameRes)) },
			captionContent = if (entry == default) {
				{ Text(stringResource(R.string.pref_focus_frame_default)) }
			} else null,
			trailingContent = { RadioButton(checked = selected == entry) },
			onClick = { onSelect(entry) },
			modifier = Modifier.focusKey("card_badges_choice_${entry.name}", initialFocus = selected == entry),
		)
	}
}

/** The colour of one kind of badge (or the progress bar): presets and the custom colour with its hue. */
@Composable
fun SettingsCustomizationBadgeColorScreen(kind: CardBadgeKind) {
	val settings = koinInject<CardBadgeSettings>()
	val coverShape = rememberCoverShape()
	val choice by settings.choice
	val kindChoice = choice.kind(kind)
	val default = CardBadgeChoice.Default.kind(kind).color

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.pref_card_badges).uppercase()) },
				headingContent = { Text(stringResource(R.string.pref_card_badges_color_title, stringResource(kind.nameRes))) },
			)
		}

		item { CardBadgePreview(settings.look, coverShape) }

		items(CardBadgeColor.entries) { color ->
			ListButton(
				leadingContent = { ColorSwatch(color = cardBadgeColor(color, kindChoice.hue), modifier = Modifier.size(18.dp)) },
				headingContent = { Text(stringResource(color.nameRes)) },
				captionContent = if (color == default) {
					{ Text(stringResource(R.string.pref_focus_frame_default)) }
				} else null,
				trailingContent = { RadioButton(checked = kindChoice.color == color) },
				enabled = kindChoice.enabled,
				onClick = { settings.setColor(kind, color) },
				modifier = Modifier.focusKey("card_badges_color_${color.name}", initialFocus = kindChoice.color == color),
			)
		}

		item {
			CustomHueControl(
				hue = kindChoice.hue,
				enabled = kindChoice.enabled,
				focusKey = "card_badges_hue",
				onHueChange = { settings.setHue(kind, it) },
			)
		}
	}
}

@Composable
private fun rememberCoverShape(): CornerBasedShape {
	val userPreferences = koinInject<UserPreferences>()
	val rounded = remember { userPreferences[UserPreferences.coverRoundedCorners] }
	return if (rounded) JellyfinTheme.shapes.medium else PlainCoverShape
}

/**
 * Sample covers in the current cover shape with the badges as the cards draw them, through the same drawing as every
 * card: by default a series with new episodes that is a favourite, a watched film with progress, a favourite album. Not
 * focusable.
 */
@Composable
private fun CardBadgePreview(look: State<CardBadgeLook>, shape: CornerBasedShape, covers: List<PreviewCover> = PreviewCovers) {
	val art = cardBadgeArt(LocalContext.current, LocalDensity.current)
	val track = JellyfinTheme.colorScheme.rangeControlBackground
	val cover = Brush.verticalGradient(listOf(EphyroColors.SurfaceHigh, EphyroColors.Surface))
	Row(
		horizontalArrangement = Arrangement.spacedBy(PreviewGap, Alignment.CenterHorizontally),
		verticalAlignment = Alignment.CenterVertically,
		modifier = Modifier
			.fillMaxWidth()
			.padding(vertical = PreviewPadding),
	) {
		for (sample in covers) {
			Box(
				modifier = Modifier
					.then(if (sample.square) Modifier.size(PreviewSquare) else Modifier.size(PreviewPosterWidth, PreviewPosterHeight))
					.background(cover, shape)
					.cardBadges(shape, look, art, sample.data, track, if (sample.progress) SomeProgress else NoProgress),
			)
		}
	}
}
