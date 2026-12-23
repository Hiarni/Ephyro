package org.jellyfin.androidtv.ui.base.badge

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.CardBadgeColor
import org.jellyfin.androidtv.preference.constant.CardBadgeCountFrom
import org.jellyfin.androidtv.preference.constant.CardBadgeOpacity
import org.jellyfin.androidtv.preference.constant.CardBadgePosition
import org.jellyfin.androidtv.preference.constant.CardBadgeShape
import org.jellyfin.androidtv.preference.constant.CardBadgeSize
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.focus.FOCUS_FRAME_HUE_MAX
import org.jellyfin.androidtv.ui.base.focus.customFocusFrameColor
import org.jellyfin.preference.Preference
import kotlin.math.roundToInt

/** Ground of the glass badges: the deep sea of the theme, see-through. */
val CardBadgeGlassGround = Color(0xFF0B1226)
const val CARD_BADGE_GLASS_GROUND_ALPHA = 0.55f
const val CARD_BADGE_GLASS_EDGE_ALPHA = 0.7f

/** How far the sign of a glass badge is lightened towards white: a light tone of the badge colour. */
const val CARD_BADGE_GLASS_TINT = 0.45f

/** Filled badges brighter than this get a dark sign; the violet of earlier versions keeps its light one. */
const val CARD_BADGE_DARK_SIGN_LUMINANCE = 0.35f

/** Light sign on dark filled badges, as on the violet badges of earlier versions. */
val CardBadgeLightSign = Color(0xFFE8EAED)

/** The number shown on a badge of a fixed count above nine when "9+" is chosen. */
const val CARD_BADGE_CAPPED_LABEL = "9+"
private const val CARD_BADGE_CAP = 10

/** The kinds of badges and the progress bar, each shown or hidden and coloured on its own. */
enum class CardBadgeKind(
	/** Name in the stored list of what a category hides. */
	internal val key: String,
	@StringRes val nameRes: Int,
	/** In lists of several kinds. */
	@StringRes val shortNameRes: Int,
	internal val enabledPreference: Preference<Boolean>,
	internal val colorPreference: Preference<CardBadgeColor>,
	internal val huePreference: Preference<Int>,
) {
	COUNT(
		"count",
		R.string.pref_card_badges_count,
		R.string.pref_card_badges_count_short,
		UserPreferences.cardBadgeCount,
		UserPreferences.cardBadgeCountColor,
		UserPreferences.cardBadgeCountHue,
	),
	WATCHED(
		"watched",
		R.string.pref_card_badges_watched,
		R.string.pref_card_badges_watched_short,
		UserPreferences.cardBadgeWatched,
		UserPreferences.cardBadgeWatchedColor,
		UserPreferences.cardBadgeWatchedHue,
	),
	FAVORITE(
		"favorite",
		R.string.pref_card_badges_favorite,
		R.string.pref_card_badges_favorite_short,
		UserPreferences.cardBadgeFavorite,
		UserPreferences.cardBadgeFavoriteColor,
		UserPreferences.cardBadgeFavoriteHue,
	),
	PROGRESS(
		"progress",
		R.string.pref_card_badges_progress,
		R.string.pref_card_badges_progress_short,
		UserPreferences.cardProgress,
		UserPreferences.cardProgressColor,
		UserPreferences.cardProgressHue,
	),
}

/** One kind of badge as stored: shown or not, its colour and the hue of the custom colour. */
@Immutable
data class CardBadgeKindChoice(val enabled: Boolean, val color: CardBadgeColor, val hue: Int) {
	/** The colour it is drawn in, null while hidden. */
	val drawColor: Color? get() = if (enabled) cardBadgeColor(color, hue) else null
}

/** All badge settings as the settings page shows them. */
@Immutable
data class CardBadgeChoice(
	val shape: CardBadgeShape,
	val size: CardBadgeSize,
	val position: CardBadgePosition,
	val opacity: CardBadgeOpacity,
	val countFrom: CardBadgeCountFrom,
	val countCapped: Boolean,
	val count: CardBadgeKindChoice,
	val watched: CardBadgeKindChoice,
	val favorite: CardBadgeKindChoice,
	val progress: CardBadgeKindChoice,
	val hidden: CardBadgeHidden = CardBadgeHidden.Default,
) {
	fun kind(kind: CardBadgeKind): CardBadgeKindChoice = when (kind) {
		CardBadgeKind.COUNT -> count
		CardBadgeKind.WATCHED -> watched
		CardBadgeKind.FAVORITE -> favorite
		CardBadgeKind.PROGRESS -> progress
	}

	fun withKind(kind: CardBadgeKind, value: CardBadgeKindChoice): CardBadgeChoice = when (kind) {
		CardBadgeKind.COUNT -> copy(count = value)
		CardBadgeKind.WATCHED -> copy(watched = value)
		CardBadgeKind.FAVORITE -> copy(favorite = value)
		CardBadgeKind.PROGRESS -> copy(progress = value)
	}

	val look: CardBadgeLook
		get() = CardBadgeLook(
			shape = shape,
			size = size,
			position = position,
			alpha = opacity.alpha,
			countFrom = countFrom.minimum,
			countCapped = countCapped,
			countColor = count.drawColor,
			watchedColor = watched.drawColor,
			favoriteColor = favorite.drawColor,
			progressColor = progress.drawColor,
			hidden = hidden,
		)

	companion object {
		/** The defaults of the stored settings. */
		val Default = CardBadgeChoice(
			shape = UserPreferences.cardBadgeShape.defaultValue,
			size = UserPreferences.cardBadgeSize.defaultValue,
			position = UserPreferences.cardBadgePosition.defaultValue,
			opacity = UserPreferences.cardBadgeOpacity.defaultValue,
			countFrom = UserPreferences.cardBadgeCountFrom.defaultValue,
			countCapped = UserPreferences.cardBadgeCountCapped.defaultValue,
			count = CardBadgeKind.COUNT.defaultChoice(),
			watched = CardBadgeKind.WATCHED.defaultChoice(),
			favorite = CardBadgeKind.FAVORITE.defaultChoice(),
			progress = CardBadgeKind.PROGRESS.defaultChoice(),
			hidden = CardBadgeHidden.Default,
		)

		private fun CardBadgeKind.defaultChoice() = CardBadgeKindChoice(
			enabled = enabledPreference.defaultValue,
			color = colorPreference.defaultValue,
			hue = huePreference.defaultValue,
		)
	}
}

/**
 * What the badges of every card look like, resolved from the settings: shape, size, corner, opacity, when a number
 * shows, the colour of each kind (null hides it) and what the categories hide.
 */
@Immutable
data class CardBadgeLook(
	val shape: CardBadgeShape,
	val size: CardBadgeSize,
	val position: CardBadgePosition,
	val alpha: Float,
	val countFrom: Int,
	val countCapped: Boolean,
	val countColor: Color?,
	val watchedColor: Color?,
	val favoriteColor: Color?,
	val progressColor: Color?,
	val hidden: CardBadgeHidden = CardBadgeHidden.Default,
) {
	/** The colour of [kind] on cards of [category], null while hidden there or everywhere. */
	fun colorFor(kind: CardBadgeKind, category: CardBadgeCategory?): Color? {
		if (!hidden.shows(category, kind)) return null
		return when (kind) {
			CardBadgeKind.COUNT -> countColor
			CardBadgeKind.WATCHED -> watchedColor
			CardBadgeKind.FAVORITE -> favoriteColor
			CardBadgeKind.PROGRESS -> progressColor
		}
	}

	companion object {
		val Default = CardBadgeChoice.Default.look
	}
}

/** The colour of [preset], for [CardBadgeColor.VIOLET] the accent of the app theme, or for [CardBadgeColor.CUSTOM] the custom colour of [hue], as the focus frame's. */
fun cardBadgeColor(preset: CardBadgeColor, hue: Int): Color = when (preset) {
	CardBadgeColor.VIOLET -> EphyroColors.Accent
	else -> preset.argb?.let { Color(it) } ?: customFocusFrameColor(hue)
}

/** [cardBadgeCountKey] of a number shown as "9+". */
const val CARD_BADGE_CAPPED_KEY = -1

/**
 * Which number the badge for [count] unwatched episodes shows, without building its text (cards ask while drawing):
 * 0 for none (below [from] or without any), [CARD_BADGE_CAPPED_KEY] for "9+" from ten on when [capped], else [count].
 */
fun cardBadgeCountKey(count: Int, from: Int, capped: Boolean): Int = when {
	count <= 0 || count < from -> 0
	capped && count >= CARD_BADGE_CAP -> CARD_BADGE_CAPPED_KEY
	else -> count
}

/** The text of a [cardBadgeCountKey]: null for none. */
fun cardBadgeCountText(key: Int): String? = when {
	key == CARD_BADGE_CAPPED_KEY -> CARD_BADGE_CAPPED_LABEL
	key <= 0 -> null
	else -> key.toString()
}

/**
 * How much the badges grow or shrink on a cover of [widthDp] x [heightDp]: covers of the usual sizes (short side
 * 100–150 dp, the posters, thumbs, squares and banners of the rows) keep the chosen size, very small ones (small cover
 * size in the libraries) shrink down to 65 %, very large ones grow up to 140 %. In steps of 5 %, so the measured numbers
 * of the cards of one grid are shared.
 */
fun cardBadgeScale(widthDp: Float, heightDp: Float): Float {
	val short = minOf(widthDp, heightDp)
	if (short <= 0f) return 1f
	val scale = when {
		short < 100f -> (short / 100f).coerceAtLeast(0.65f)
		short > 150f -> (short / 150f).coerceAtMost(1.4f)
		else -> 1f
	}
	return (scale * 20f).roundToInt() / 20f
}

/** The sign (number, mark, heart) on a filled badge of [fill]: dark on light colours, light on dark ones. */
fun cardBadgeSignOnFill(fill: Color): Color =
	if (fill.luminance() > CARD_BADGE_DARK_SIGN_LUMINANCE) CardBadgeGlassGround else CardBadgeLightSign

/** The sign on a glass badge of [color]: a light tone of it. */
fun cardBadgeSignOnGlass(color: Color): Color = lerp(color, Color.White, CARD_BADGE_GLASS_TINT)

/**
 * The badge settings, read from the preferences once and shared as [State] by every card of every screen: cards read
 * [look] while they draw, so a change on the settings page redraws them without rebuilding anything. Changes go through
 * the setters, which save them and update the state. Main thread only.
 */
@Stable
class CardBadgeSettings(private val userPreferences: UserPreferences) {
	private val choiceState = mutableStateOf(read())

	// Derived, so it follows the app theme too
	private val lookState = derivedStateOf(structuralEqualityPolicy()) { choiceState.value.look }

	val choice: State<CardBadgeChoice> get() = choiceState
	val look: State<CardBadgeLook> get() = lookState

	private fun read() = CardBadgeChoice(
		shape = userPreferences[UserPreferences.cardBadgeShape],
		size = userPreferences[UserPreferences.cardBadgeSize],
		position = userPreferences[UserPreferences.cardBadgePosition],
		opacity = userPreferences[UserPreferences.cardBadgeOpacity],
		countFrom = userPreferences[UserPreferences.cardBadgeCountFrom],
		countCapped = userPreferences[UserPreferences.cardBadgeCountCapped],
		count = readKind(CardBadgeKind.COUNT),
		watched = readKind(CardBadgeKind.WATCHED),
		favorite = readKind(CardBadgeKind.FAVORITE),
		progress = readKind(CardBadgeKind.PROGRESS),
		hidden = CardBadgeHidden.parse(userPreferences[UserPreferences.cardBadgeHidden]),
	)

	private fun readKind(kind: CardBadgeKind) = CardBadgeKindChoice(
		enabled = userPreferences[kind.enabledPreference],
		color = userPreferences[kind.colorPreference],
		hue = userPreferences[kind.huePreference].coerceIn(0, FOCUS_FRAME_HUE_MAX),
	)

	fun setShape(shape: CardBadgeShape) {
		if (shape == choiceState.value.shape) return
		userPreferences[UserPreferences.cardBadgeShape] = shape
		update(choiceState.value.copy(shape = shape))
	}

	fun setSize(size: CardBadgeSize) {
		if (size == choiceState.value.size) return
		userPreferences[UserPreferences.cardBadgeSize] = size
		update(choiceState.value.copy(size = size))
	}

	fun setPosition(position: CardBadgePosition) {
		if (position == choiceState.value.position) return
		userPreferences[UserPreferences.cardBadgePosition] = position
		update(choiceState.value.copy(position = position))
	}

	fun setOpacity(opacity: CardBadgeOpacity) {
		if (opacity == choiceState.value.opacity) return
		userPreferences[UserPreferences.cardBadgeOpacity] = opacity
		update(choiceState.value.copy(opacity = opacity))
	}

	fun setCountFrom(countFrom: CardBadgeCountFrom) {
		if (countFrom == choiceState.value.countFrom) return
		userPreferences[UserPreferences.cardBadgeCountFrom] = countFrom
		update(choiceState.value.copy(countFrom = countFrom))
	}

	fun setCountCapped(capped: Boolean) {
		if (capped == choiceState.value.countCapped) return
		userPreferences[UserPreferences.cardBadgeCountCapped] = capped
		update(choiceState.value.copy(countCapped = capped))
	}

	/** Shows or hides [kind] on the cards of [category]. */
	fun setShown(category: CardBadgeCategory, kind: CardBadgeKind, shown: Boolean) {
		val hidden = choiceState.value.hidden.with(category, kind, shown)
		if (hidden == choiceState.value.hidden) return
		userPreferences[UserPreferences.cardBadgeHidden] = hidden.serialize()
		update(choiceState.value.copy(hidden = hidden))
	}

	fun setEnabled(kind: CardBadgeKind, enabled: Boolean) {
		val current = choiceState.value.kind(kind)
		if (enabled == current.enabled) return
		userPreferences[kind.enabledPreference] = enabled
		update(choiceState.value.withKind(kind, current.copy(enabled = enabled)))
	}

	fun setColor(kind: CardBadgeKind, color: CardBadgeColor) {
		val current = choiceState.value.kind(kind)
		if (color == current.color) return
		userPreferences[kind.colorPreference] = color
		update(choiceState.value.withKind(kind, current.copy(color = color)))
	}

	/** Sets the hue of the custom colour of [kind] and picks the custom colour. */
	fun setHue(kind: CardBadgeKind, hue: Int) {
		val value = hue.coerceIn(0, FOCUS_FRAME_HUE_MAX)
		val current = choiceState.value.kind(kind)
		if (value == current.hue && current.color == CardBadgeColor.CUSTOM) return
		userPreferences[kind.huePreference] = value
		if (current.color != CardBadgeColor.CUSTOM) userPreferences[kind.colorPreference] = CardBadgeColor.CUSTOM
		update(choiceState.value.withKind(kind, current.copy(color = CardBadgeColor.CUSTOM, hue = value)))
	}

	private fun update(choice: CardBadgeChoice) {
		choiceState.value = choice
	}
}
