package org.jellyfin.androidtv.ui.tv.card

import android.content.Context
import android.widget.ImageView
import androidx.compose.ui.unit.Density
import org.jellyfin.androidtv.constant.ImageType
import org.jellyfin.androidtv.preference.constant.WatchedIndicatorBehavior
import org.jellyfin.androidtv.ui.decodeBlurHash
import org.jellyfin.androidtv.ui.isLowRamDevice
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.GridButtonBaseRowItem
import org.jellyfin.androidtv.ui.presentation.cardAspectRatio
import org.jellyfin.androidtv.ui.presentation.cardSize
import org.jellyfin.androidtv.ui.presentation.getDisplayConfig
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType
import kotlin.math.round

private const val BLURHASH_RESOLUTION = 32
private val progressMediaTypes = setOf(MediaType.VIDEO, MediaType.BOOK)

/** How the cards of one list look: the settings that used to be read by every card. */
data class CardListStyle(
	val imageType: ImageType = ImageType.POSTER,
	/** Card height in dp for items with a static height, as in the leanback presenters. */
	val staticHeight: Int = 150,
	/** Grids: every poster 2:3 so all columns have the same width. */
	val uniformAspect: Boolean = false,
	/** Rows: title and subtitle below the card. */
	val showInfo: Boolean = true,
)

/**
 * Builds [CardModel]s from row items with the same image, size and texts as the leanback CardPresenter. Meant to run off
 * the main thread (Dispatchers.Default): it also decodes the BlurHash placeholders into their cache, so a card only looks
 * them up while it is composed.
 */
class CardModelFactory(
	private val context: Context,
	private val api: ApiClient,
	private val density: Density,
	private val watchedIndicator: WatchedIndicatorBehavior,
	private val lightMode: Boolean,
) {
	private val blurHashAllowed = !lightMode && !isLowRamDevice(context)

	fun create(item: BaseRowItem, style: CardListStyle, key: String): CardModel {
		val config = item.getDisplayConfig(style.imageType, style.uniformAspect)
		val aspectRatio = config.cardAspectRatio()
		val size = item.cardSize(aspectRatio, style.staticHeight)
		val image = config.image
		val url = image?.getUrl(
			api,
			maxWidth = with(density) { size.width.roundToPx() },
			maxHeight = with(density) { size.height.roundToPx() },
		)
		val blurHash = image?.blurHash?.takeIf { blurHashAllowed && aspectRatio > 0 }
		if (blurHash != null) blurHashSize(aspectRatio).let { (w, h) -> decodeBlurHash(blurHash, w, h) }

		val preview = config.overrideShowInfo ?: style.showInfo
		val baseItem = item.baseItem
		val userData = baseItem?.userData
		val type = baseItem?.type

		val showWatched = when (watchedIndicator) {
			WatchedIndicatorBehavior.NEVER -> false
			WatchedIndicatorBehavior.EPISODES_ONLY -> type == BaseItemKind.EPISODE
			else -> true
		}
		val played = userData?.played == true
		val isRecording = baseItem?.timerId != null && (type == BaseItemKind.LIVE_TV_PROGRAM || type == BaseItemKind.PROGRAM)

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
			buttonImageRes = (item as? GridButtonBaseRowItem)?.gridButton?.imageRes,
			fit = config.scaleType == ImageView.ScaleType.FIT_CENTER,
			preview = preview,
			overlayTitle = !preview && item.showCardInfoOverlay,
			favorite = baseItem != null && userData?.isFavorite == true,
			recording = when {
				!isRecording -> CardRecording.NONE
				baseItem.seriesTimerId != null -> CardRecording.SERIES
				else -> CardRecording.SINGLE
			},
			watched = baseItem != null && showWatched && played,
			unplayedCount = if (baseItem != null && showWatched && !played && watchedIndicator != WatchedIndicatorBehavior.HIDE_UNWATCHED) {
				userData?.unplayedItemCount?.coerceAtLeast(0) ?: 0
			} else 0,
			progress = if (baseItem?.mediaType in progressMediaTypes) {
				userData?.playedPercentage?.toFloat()?.div(100f)?.coerceIn(0f, 1f)
			} else null,
			liveProgress = baseItem != null,
			playable = baseItem != null,
		)
	}
}

/** Size of the decoded BlurHash placeholder: 32 px on the short side, like the leanback cards. */
fun blurHashSize(aspectRatio: Float): Pair<Int, Int> {
	val width = if (aspectRatio > 1) round(BLURHASH_RESOLUTION * aspectRatio).toInt() else BLURHASH_RESOLUTION
	val height = if (aspectRatio >= 1) BLURHASH_RESOLUTION else round(BLURHASH_RESOLUTION / aspectRatio).toInt()
	return width to height
}
