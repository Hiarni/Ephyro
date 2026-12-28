package org.jellyfin.androidtv.ui.tv.card

import android.content.Context
import android.widget.ImageView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import org.jellyfin.androidtv.constant.CardTitles
import org.jellyfin.androidtv.constant.ImageType
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.base.badge.CardBadgeCategory
import org.jellyfin.androidtv.ui.base.badge.CardBadgeData
import org.jellyfin.androidtv.ui.base.badge.cardBadgeData
import org.jellyfin.androidtv.ui.decodeBlurHash
import org.jellyfin.androidtv.ui.isLowRamDevice
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.GridButtonBaseRowItem
import org.jellyfin.androidtv.ui.presentation.BaseRowItemDisplayConfig
import org.jellyfin.androidtv.ui.presentation.cardAspectRatio
import org.jellyfin.androidtv.ui.presentation.cardSize
import org.jellyfin.androidtv.ui.presentation.getDisplayConfig
import org.jellyfin.androidtv.util.ImageHelper
import org.jellyfin.androidtv.util.apiclient.JellyfinImage
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.isSpoiler
import org.jellyfin.androidtv.util.spoilerFreeImage
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import kotlin.math.round

private const val BLURHASH_RESOLUTION = 32

// The server fits the picture into a box: a portrait 2:3 in one this much larger is as wide as its circle
private const val ROUND_PICTURE_BOX = 1.5f
private val NoBadges = CardBadgeData()

// Two lines of text fit in, one word like "Fernsehaufnahmen" as well
private const val BUTTON_WIDTH = 140f
private const val BUTTON_HEIGHT = 48f
private const val BUTTON_PICTURE_WIDTH = 155f
private const val BUTTON_PICTURE_HEIGHT = 140

/** How the cards of one list look: the settings that used to be read by every card. */
data class CardListStyle(
	val imageType: ImageType = ImageType.POSTER,
	/** Card height in dp for items with a static height, as in the leanback presenters. */
	val staticHeight: Int = 150,
	/** Grids: every poster 2:3 so all columns have the same width. */
	val uniformAspect: Boolean = false,
	/** Rows: title and subtitle below the card. */
	val showInfo: Boolean = true,
	/**
	 * Grids: width to height of the place every card gets. A cover of another shape is made to fit into it
	 * ([fitCell]), and no text goes below it: the place has no room for one, the header names the focused card.
	 */
	val cellAspect: Float? = null,
	/** Recordings: their badges follow the settings of that category, whatever kind of item the server sends. */
	val recordings: Boolean = false,
	/** Rows: the shape the user chose for the covers of films and series. */
	val shape: CardShape = CardShape.AUTO,
	/** Grids: when a card shows its title; below the card it takes [titleHeight] dp. */
	val titles: CardTitles = CardTitles.AUTO,
	val titleHeight: Int = 0,
	/** Rows of people: circles of [staticHeight], their names always below them. */
	val round: Boolean = false,
)

/** The settings every card of a screen is built with; other ones build the cards anew. */
data class CardSettings(
	val density: Density,
	val lightMode: Boolean,
	val hideSpoilers: Boolean,
) {
	constructor(density: Density, preferences: UserPreferences) : this(
		density = density,
		lightMode = preferences[UserPreferences.lightModeEnabled],
		hideSpoilers = preferences[UserPreferences.hideSpoilers],
	)
}

/** This cover size, scaled down when it is wider than a place of its height with [cellAspect]. */
internal fun DpSize.fitCell(cellAspect: Float): DpSize {
	val cellWidth = height * cellAspect
	// The same shape apart from rounding stays as it is
	if (width <= cellWidth + 0.5.dp) return this
	return DpSize(cellWidth, height * (cellWidth / width))
}

/**
 * Builds [CardModel]s from row items with the same image, size and texts as the leanback CardPresenter. Meant to run off
 * the main thread (Dispatchers.Default): it also decodes the BlurHash placeholders into their cache, so a card shown soon
 * finds them there while it is composed (a card that does not decodes it off the main thread once it is shown).
 */
class CardModelFactory(
	private val context: Context,
	private val api: ApiClient,
	private val settings: CardSettings,
) {
	private val density = settings.density
	private val blurHashAllowed = !settings.lightMode && !isLowRamDevice(context)

	/**
	 * The card of [item]. [decodePlaceholder] false leaves the BlurHash undecoded, for cards built far from the screen
	 * (a library loaded in the background): thousands of them would push the placeholders of the shown cards out of the
	 * small shared cache.
	 */
	fun create(item: BaseRowItem, style: CardListStyle, key: String, decodePlaceholder: Boolean = true): CardModel {
		val config = item.getDisplayConfig(style.imageType, style.uniformAspect).shaped(item, style.shape)
		val aspectRatio = if (style.round) 1f else config.cardAspectRatio()
		val size = item.cardSize(aspectRatio, style.staticHeight).let { size -> style.cellAspect?.let(size::fitCell) ?: size }
		val image = if (settings.hideSpoilers) item.spoilerFree(config.image, aspectRatio) else config.image
		val box = if (style.round) ROUND_PICTURE_BOX else 1f
		val url = image?.getUrl(
			api,
			maxWidth = with(density) { (size.width * box).roundToPx() },
			maxHeight = with(density) { (size.height * box).roundToPx() },
		)
		val blurHash = image?.blurHash?.takeIf { blurHashAllowed && aspectRatio > 0 }
		if (blurHash != null && decodePlaceholder) blurHashSize(aspectRatio).let { (w, h) -> decodeBlurHash(blurHash, w, h) }

		val preview = style.cellAspect == null && (config.overrideShowInfo ?: style.showInfo)
		val baseItem = item.baseItem

		return CardModel(
			key = key,
			itemId = item.itemId,
			title = item.getCardName(context),
			subtitle = item.getSubText(context),
			imageUrl = url,
			blurHash = blurHash,
			widthDp = size.width.value,
			heightDp = size.height.value,
			iconRes = config.iconRes,
			fit = config.scaleType == ImageView.ScaleType.FIT_CENTER,
			round = style.round,
			preview = preview,
			previewAlways = style.round,
			overlayTitle = !preview && when (style.titles) {
				CardTitles.AUTO -> item.showCardInfoOverlay
				CardTitles.SELECTED -> true
				CardTitles.ALWAYS, CardTitles.NEVER -> false
			},
			titleHeight = if (style.titles == CardTitles.ALWAYS) style.titleHeight.toFloat() else 0f,
			badges = baseItem?.badges(style) ?: NoBadges,
			liveProgress = baseItem != null,
			playable = baseItem != null,
		)
	}

	private fun BaseRowItemDisplayConfig.shaped(item: BaseRowItem, shape: CardShape): BaseRowItemDisplayConfig {
		val baseItem = item.baseItem?.takeIf { it.hasShape(shape) } ?: return this
		return copy(
			image = baseItem.shapedImage(shape, item.preferParentThumb),
			aspectRatio = (if (shape == CardShape.POSTER) ImageHelper.ASPECT_RATIO_2_3 else ImageHelper.ASPECT_RATIO_16_9).toFloat(),
		)
	}

	/** Instead of the picture of an episode not watched yet, one of its series; [image] when it is that already. */
	private fun BaseRowItem.spoilerFree(image: JellyfinImage?, aspectRatio: Float): JellyfinImage? {
		val episode = baseItem?.takeIf { it.isSpoiler } ?: return image
		return if (image?.item == episode.id) episode.spoilerFreeImage(wide = aspectRatio > 1f) else image
	}

	private fun BaseItemDto.badges(style: CardListStyle) =
		if (style.recordings) cardBadgeData(CardBadgeCategory.RECORDINGS) else cardBadgeData()

	/** The card of a button: a low field with its text, or a card with a picture behind the text. */
	/** A button with a picture is as high as the covers beside it, [pictureHeight]. */
	fun button(item: GridButtonBaseRowItem, key: String, pictureHeight: Int = BUTTON_PICTURE_HEIGHT): CardModel {
		val button = item.gridButton
		val picture = button.imageRes != null
		return CardModel(
			key = key,
			itemId = null,
			title = button.text,
			subtitle = null,
			imageUrl = null,
			blurHash = null,
			widthDp = if (picture) BUTTON_PICTURE_WIDTH * pictureHeight / BUTTON_PICTURE_HEIGHT else BUTTON_WIDTH,
			heightDp = if (picture) pictureHeight.toFloat() else BUTTON_HEIGHT,
			iconRes = 0,
			buttonImageRes = button.imageRes,
			buttonText = button.text,
		)
	}
}

/**
 * Decodes the BlurHash placeholders of [models] into their cache, for cards about to be shown that were built without
 * them (CardModelFactory.create with decodePlaceholder false). Off the main thread.
 */
fun decodePlaceholders(models: List<CardModel>) {
	for (model in models) {
		val hash = model.blurHash ?: continue
		if (model.heightDp <= 0f) continue
		blurHashSize(model.widthDp / model.heightDp).let { (w, h) -> decodeBlurHash(hash, w, h) }
	}
}

/** Size of the decoded BlurHash placeholder: 32 px on the short side, like the leanback cards. */
fun blurHashSize(aspectRatio: Float): Pair<Int, Int> {
	val width = if (aspectRatio > 1) round(BLURHASH_RESOLUTION * aspectRatio).toInt() else BLURHASH_RESOLUTION
	val height = if (aspectRatio >= 1) BLURHASH_RESOLUTION else round(BLURHASH_RESOLUTION / aspectRatio).toInt()
	return width to height
}
