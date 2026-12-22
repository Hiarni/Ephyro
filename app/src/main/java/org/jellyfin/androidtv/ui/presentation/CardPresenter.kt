package org.jellyfin.androidtv.ui.presentation

import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.ImageView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.findViewTreeCompositionContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.leanback.widget.Presenter
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.flow.MutableStateFlow
import org.jellyfin.androidtv.constant.ImageType
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.composable.CardImage
import org.jellyfin.androidtv.ui.composable.item.ItemCard
import org.jellyfin.androidtv.ui.composable.item.ItemPreview
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.GridButtonBaseRowItem
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.getActivity
import org.jellyfin.design.Tokens
import org.jellyfin.sdk.api.client.ApiClient
import org.koin.compose.koinInject
import org.jellyfin.androidtv.preference.UserPreferences
import androidx.compose.foundation.shape.RoundedCornerShape
import org.koin.core.component.get
import org.koin.core.component.KoinComponent
import coil3.decode.BlackholeDecoder
import coil3.request.ImageRequest
import coil3.request.CachePolicy
import coil3.ImageLoader
import androidx.compose.ui.unit.Density
import android.content.Context
import org.jellyfin.androidtv.util.AndroidVersion
import org.jellyfin.androidtv.ui.base.focus.FocusFrameSettings
import org.jellyfin.androidtv.ui.base.focus.focusFrame
import org.jellyfin.androidtv.ui.base.badge.CardBadgeSettings
import org.jellyfin.androidtv.ui.base.badge.CardBadgeValue
import org.jellyfin.androidtv.ui.base.badge.cardBadgeArt
import org.jellyfin.androidtv.ui.base.badge.cardBadgeData
import org.jellyfin.androidtv.ui.base.badge.cardBadges
import org.jellyfin.androidtv.ui.composable.rememberPlayerProgress
import org.jellyfin.androidtv.ui.composable.rememberQueueEntry
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.playback.core.model.PlayState
import org.jellyfin.playback.jellyfin.queue.baseItem
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.layout.onSizeChanged
import java.util.UUID
import androidx.compose.ui.draw.alpha

class CardPresenter(
	val showInfo: Boolean,
	val imageType: ImageType,
	val staticHeight: Int,
	val uniformAspect: Boolean,
) : Presenter(), KoinComponent {
	constructor(showInfo: Boolean, imageType: ImageType, staticHeight: Int) : this(showInfo, imageType, staticHeight, false)
	constructor(showInfo: Boolean, staticHeight: Int) : this(showInfo, ImageType.POSTER, staticHeight)
	constructor(showInfo: Boolean) : this(showInfo, 150)
	constructor() : this(true)

	override fun onCreateViewHolder(parent: ViewGroup): ViewHolder {
		val view = ComposeView(parent.context).apply {
			setParentCompositionContext(parent.findViewTreeCompositionContext())
			setViewTreeLifecycleOwner(parent.findViewTreeLifecycleOwner())
			setViewTreeSavedStateRegistryOwner(parent.findViewTreeSavedStateRegistryOwner())
			isFocusable = true
			isFocusableInTouchMode = true
			// The card draws its own focus frame, Android's grey highlight box would sit behind it
			if (AndroidVersion.isAtLeastO) defaultFocusHighlightEnabled = false
			// The frame's glow reaches beyond the card: don't cut it off at the card's own bounds
			clipChildren = false

			setOnLongClickListener {
				context.getActivity()?.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MENU)) ?: false
			}
		}

		return CardViewHolder(view)
	}

	override fun onBindViewHolder(viewHolder: ViewHolder, item: Any?) {
		if (viewHolder !is CardViewHolder) return
		if (item !is BaseRowItem) return

		viewHolder.bind(item)
	}

	override fun onUnbindViewHolder(viewHolder: ViewHolder) {
		if (viewHolder !is CardViewHolder) return

		viewHolder.unbind()
	}

	/**
	 * Loads the card images of [items] into the disk cache (not decoded, not in memory), so the cards
	 * show them at once when they are scrolled into view instead of waiting for the server.
	 */
	fun prefetchImages(context: Context, items: Iterable<Any?>) {
		val api = get<ApiClient>()
		val imageLoader = get<ImageLoader>()
		val density = Density(context)

		for (item in items) {
			if (item !is BaseRowItem) continue
			val displayConfig = item.getDisplayConfig(imageType, uniformAspect)
			val image = displayConfig.image ?: continue
			val size = item.cardSize(displayConfig.cardAspectRatio(), staticHeight)
			val url = image.getUrl(
				api,
				maxWidth = with(density) { size.width.roundToPx() },
				maxHeight = with(density) { size.height.roundToPx() },
			)

			imageLoader.enqueue(
				ImageRequest.Builder(context)
					.data(url)
					.memoryCachePolicy(CachePolicy.DISABLED)
					.decoderFactory(BlackholeDecoder.Factory())
					.build()
			)
		}
	}

	private inner class CardViewHolder(composeView: ComposeView) : ViewHolder(composeView) {
		private val _item = MutableStateFlow<BaseRowItem?>(null)
		private val _focused = MutableStateFlow(false)

		init {
			composeView.setContent {
				val item by _item.collectAsState()
				val focused by _focused.collectAsState()

				CardViewHolderContent(
					item = item,
					focused = focused,
					showInfo = showInfo,
					imageType = imageType,
					staticHeight = staticHeight,
					uniformAspect = uniformAspect,
				)
			}

			_focused.value = view.isFocused
			composeView.onFocusChangeListener = { _, focused -> _focused.value = focused }
		}

		fun bind(item: BaseRowItem) {
			_item.value = item
			_focused.value = view.isFocused
		}

		fun unbind() {
			_item.value = null
			_focused.value = false
		}
	}
}

@Composable
@Stable
private fun CardViewHolderContent(
	item: BaseRowItem?,
	focused: Boolean,
	showInfo: Boolean,
	imageType: ImageType,
	staticHeight: Int,
	uniformAspect: Boolean,
) {
	val context = LocalContext.current
	val localDensity = LocalDensity.current

	val title = remember(item, context) { item?.getCardName(context) }
	val subtitle = remember(item, context) { item?.getSubText(context) }
	val displayConfig = remember(item, imageType, uniformAspect) { item?.getDisplayConfig(imageType, uniformAspect) }
	if (item == null || displayConfig == null) return

	val image = displayConfig.image
	val aspectRatio = displayConfig.cardAspectRatio()
	val size = item.cardSize(aspectRatio, staticHeight)

	val usePreview = displayConfig.overrideShowInfo ?: showInfo

	// Rounded or plain covers, as chosen under Personalization
	val userPreferences = koinInject<UserPreferences>()
	val roundedCovers = remember { userPreferences[UserPreferences.coverRoundedCorners] }
	val coverShape = if (roundedCovers) JellyfinTheme.shapes.medium else PlainCoverShape
	// The frame as chosen under Libraries, shared by all cards; only added to the focused card
	val focusFrame = koinInject<FocusFrameSettings>().look
	// Badges and progress bar as chosen under Libraries, drawn by one node per card like the Compose cards
	val badgeLook = koinInject<CardBadgeSettings>().look
	val badgeArt = cardBadgeArt(context, localDensity)
	val trackColor = JellyfinTheme.colorScheme.rangeControlBackground
	val watchedIndicator = remember { userPreferences[UserPreferences.watchedIndicatorBehavior] }

	val card = @Composable {
		ItemCard(
			image = {
				if (image != null) {
					val api = koinInject<ApiClient>()
					CardImage(
						url = image.getUrl(
							api,
							maxWidth = with(localDensity) { size.width.roundToPx() },
							maxHeight = with(localDensity) { size.height.roundToPx() },
						),
						blurHash = image.blurHash,
						aspectRatio = aspectRatio,
						scaleType = displayConfig.scaleType ?: ImageView.ScaleType.CENTER_CROP,
						shape = coverShape,
						modifier = Modifier
							.fillMaxSize()
					)
				} else if (item is GridButtonBaseRowItem && item.gridButton.imageRes != null) {
					Image(
						painter = painterResource(item.gridButton.imageRes),
						contentDescription = null,
						modifier = Modifier
							.fillMaxSize()
					)
				} else {
					Image(
						painter = painterResource(displayConfig.iconRes),
						contentDescription = null,
						modifier = Modifier
							.fillMaxSize(0.4f)
							.align(Alignment.Center)
					)
				}
			},
			overlay = {
				val showInfo = !usePreview && item.showCardInfoOverlay
				item.baseItem?.let { baseItem ->
					val badges = remember(baseItem, watchedIndicator) { baseItem.cardBadgeData(watchedIndicator) }
					val progress = rememberCardProgress(baseItem.id, badges.progress)
					val titleShown = showInfo && focused && title != null
					val titleHeight = remember { mutableFloatStateOf(0f) }
					val titleValue = remember(titleShown) { CardBadgeValue { if (titleShown) titleHeight.floatValue else 0f } }

					Box(
						modifier = Modifier
							.fillMaxSize()
							.cardBadges(coverShape, badgeLook, badgeArt, badges, trackColor, progress, titleValue)
							.padding(Tokens.Space.spaceXs)
					) {
						// Calm grid: only the focused card shows its title
						if (titleShown && title != null) {
							Box(
								modifier = Modifier
									.align(Alignment.BottomCenter)
									.fillMaxWidth()
									.onSizeChanged { titleHeight.floatValue = it.height.toFloat() }
									.background(Tokens.Color.colorBluegrey900.copy(alpha = 0.6f), JellyfinTheme.shapes.extraSmall),
							) {
								Text(
									text = title,
									maxLines = 1,
									overflow = TextOverflow.Ellipsis,
									textAlign = TextAlign.Center,
									color = Tokens.Color.colorWhite,
									modifier = Modifier
										.basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 0)
										.padding(Tokens.Space.spaceXs),
								)
							}
						}
					}
				}
			},
			shape = coverShape,
			// The card image rounds its own corners
			clip = image == null,
			modifier = Modifier
				.size(size)
				.then(if (focused) Modifier.focusFrame(coverShape, focusFrame) else Modifier)
		)
	}

	if (usePreview) {
		val focusModifier = if (focused) Modifier.basicMarquee(
			iterations = Int.MAX_VALUE,
			initialDelayMillis = 0,
		) else Modifier

		ItemPreview(
			card = { card() },
			title = title?.let { text ->
				{
					Text(
						text = text,
						maxLines = 1,
						overflow = TextOverflow.Ellipsis,
						textAlign = TextAlign.Center,
						// Hidden but still measured, so rows keep their height when the focus moves
						modifier = Modifier.then(focusModifier).alpha(if (focused) 1f else 0f),
					)
				}
			},
			subtitle = subtitle?.let { text ->
				{
					Text(
						text = text,
						maxLines = 1,
						overflow = TextOverflow.Ellipsis,
						textAlign = TextAlign.Center,
						modifier = Modifier.then(focusModifier).alpha(if (focused) 1f else 0f),
					)
				}
			},
		)
	} else {
		card()
	}
}

private val PlainCoverShape = RoundedCornerShape(0.dp)

/**
 * The progress the card of [itemId] shows: live while its item plays, otherwise the [saved] one (NaN for none). Read
 * while drawing, so the running progress only redraws the bar of that one card.
 */
@Composable
private fun rememberCardProgress(itemId: UUID, saved: Float?): CardBadgeValue {
	val playbackManager = koinInject<PlaybackManager>()
	val playState by playbackManager.state.playState.collectAsState()
	val currentQueueEntry by rememberQueueEntry(playbackManager)
	val playing = playState == PlayState.PLAYING && currentQueueEntry?.baseItem?.id == itemId
	val savedValue = saved ?: Float.NaN
	if (playing) {
		val live = rememberPlayerProgress(playbackManager)
		return remember(live) { CardBadgeValue { live.value } }
	}
	return remember(savedValue) { CardBadgeValue { savedValue } }
}
