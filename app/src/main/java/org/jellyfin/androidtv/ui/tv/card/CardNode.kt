package org.jellyfin.androidtv.ui.tv.card

import android.view.KeyEvent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusTargetModifierNode
import androidx.compose.ui.focus.Focusability
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.key.KeyInputModifierNode
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.isPrimaryPressed
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.layout.PinnableContainer
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.SemanticsModifierNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.invalidateSemantics
import androidx.compose.ui.node.requireDensity
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.relocation.bringIntoView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsPropertyReceiver
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.focused
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.requestFocus
import androidx.compose.ui.semantics.role
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil3.decode.DataSource
import coil3.request.Disposable
import coil3.request.ImageRequest
import coil3.request.transformations
import coil3.size.Scale
import coil3.toBitmap
import coil3.transform.RoundedCornersTransformation
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.cachedBlurHash
import org.jellyfin.androidtv.ui.tv.focus.FocusAnchorItem
import org.jellyfin.androidtv.ui.tv.menu.TvMenuAnchor
import org.jellyfin.androidtv.ui.tv.menu.TvMenuAnchorSource
import kotlin.math.max
import kotlin.math.roundToInt

private const val FOCUS_ANIMATION_MS = 150f
private const val CROSSFADE_MS = 100f
private val FocusFrameColor = EphyroColors.Text.copy(alpha = 0.45f)

/** What a card does when used; kept apart from the look, so a new lambda only swaps the reference. */
internal class CardCallbacks(
	val onClick: () -> Unit,
	val onFocused: () -> Unit,
	val onMenu: (TvMenuAnchorSource) -> Unit,
	val onPlay: (TvMenuAnchorSource) -> Unit,
	val takesPlay: () -> Boolean,
)

/** Zoom and drawing order of one card, written by [TvCardNode], read by [CardZoomNode] while placing. */
@Stable
internal class CardZoom {
	val scale = mutableFloatStateOf(1f)
	val onTop = mutableStateOf(false)
}

/**
 * Places the card in its own graphics layer, zoomed, and the focused card above its neighbours. A node of its own in
 * front of [TvCardElement] on purpose: the card's drawing then lands in this layer, and the card's redraw requests
 * reach it. With zoom and drawing in one node the drawing was recorded in the zoom layer, but redraws went to the layer
 * outside it, so a card kept showing its first frame (no cover, no focus frame).
 */
internal data class CardZoomElement(val zoom: CardZoom) : ModifierNodeElement<CardZoomNode>() {
	override fun create() = CardZoomNode(zoom)
	override fun update(node: CardZoomNode) {
		node.zoom = zoom
	}

	override fun InspectorInfo.inspectableProperties() {
		name = "cardZoom"
	}
}

internal class CardZoomNode(var zoom: CardZoom) : Modifier.Node(), LayoutModifierNode {
	override fun MeasureScope.measure(measurable: Measurable, constraints: Constraints): MeasureResult {
		val placeable = measurable.measure(constraints)
		return layout(placeable.width, placeable.height) {
			// Both states are read while placing, so a change only places and updates the layer again
			placeable.placeWithLayer(0, 0, zIndex = if (zoom.onTop.value) 1f else 0f) {
				val value = zoom.scale.floatValue
				scaleX = value
				scaleY = value
			}
		}
	}
}

/**
 * The whole card as one modifier node: focus target, keys, cover with BlurHash placeholder, badges, progress bar and
 * focus frame; the zoom lives in [CardZoomNode] in front of it. Nothing of it composes: a new card costs two nodes
 * instead of a dozen composables and modifier chains, which is what limits scrolling on weak TV hardware (see
 * umbau/messwerte.md, Probe A).
 */
internal data class TvCardElement(
	val model: CardModel,
	val environment: CardEnvironment,
	val focusScale: Float,
	val zoom: CardZoom,
	val callbacks: CardCallbacks,
	/** Written on focus changes for the card's text composables; null when the card has none. */
	val focusedState: MutableState<Boolean>?,
	/** Height in pixels of the title shown on the focused card, so the progress bar moves above it. */
	val overlayTitleHeight: MutableFloatState?,
) : ModifierNodeElement<TvCardNode>() {
	override fun create() = TvCardNode(this)
	override fun update(node: TvCardNode) = node.update(this)
	override fun InspectorInfo.inspectableProperties() {
		name = "tvCard"
		properties["key"] = model.key
	}
}

internal class TvCardNode(element: TvCardElement) : DelegatingNode(), DrawModifierNode,
	KeyInputModifierNode, SemanticsModifierNode, PointerInputModifierNode, CompositionLocalConsumerModifierNode,
	FocusAnchorItem {
	private var model = element.model
	private var environment = element.environment
	private var focusScale = element.focusScale
	private var zoom = element.zoom
	private var callbacks = element.callbacks
	private var focusedState = element.focusedState
	private var overlayTitleHeight = element.overlayTitleHeight

	override val shouldAutoInvalidate = false

	private var focused = false
	private var scaleJob: Job? = null

	private var image: ImageBitmap? = null
	private var imageUrl: String? = null
	private var fadeJob: Job? = null
	private var imageAlpha = 1f
	private var request: Disposable? = null
	private var placeholder: ImageBitmap? = null
	private var placeholderHash: String? = null

	private var clip: Path? = null
	private var clipSize = Size.Zero

	private var enterPressed = false
	private var longPressed = false
	private var playPressed = false
	private var pointerDown = false
	private var pointerLongPressed = false
	private var pointerLongPressJob: Job? = null

	// The focused card stays composed while a list scrolls it out of view (wheel, touch), so the focus is not lost
	private var pinned: PinnableContainer.PinnedHandle? = null

	private val focusTarget = delegate(
		FocusTargetModifierNode(Focusability.Always) { _, current -> onFocusChanged(current.isFocused) }
	)

	fun update(element: TvCardElement) {
		val modelChanged = element.model != model
		val environmentChanged = element.environment !== environment
		model = element.model
		environment = element.environment
		focusScale = element.focusScale
		if (element.zoom !== zoom) {
			// A reused card gets a new zoom holder from its new composition: carry the current look over
			zoom = element.zoom
			zoom.scale.floatValue = if (focused) focusScale else 1f
			zoom.onTop.value = focused
		}
		callbacks = element.callbacks
		focusedState = element.focusedState
		overlayTitleHeight = element.overlayTitleHeight
		if (modelChanged || environmentChanged) {
			updatePlaceholder()
			// Same address, other corners or loader: load again
			if (environmentChanged) imageUrl = null
			if (isAttached) loadImage()
			invalidateDraw()
			invalidateSemantics()
		}
	}

	override fun onAttach() {
		updatePlaceholder()
		// A reused card is attached with its old item, and gets the new one right after: load only once the
		// composition is applied, so it never starts (and drops) a request for the previous image
		sideEffect { if (isAttached) loadImage() }
	}

	override fun onDetach() {
		request?.dispose()
		request = null
		image = null
		imageUrl = null
		fadeJob = null
		scaleJob = null
		enterPressed = false
		longPressed = false
		playPressed = false
		cancelPointer()
		resetFocus()
	}

	// Reused for another item of the list without being detached: start out unfocused and unzoomed
	override fun onReset() = resetFocus()

	private fun resetFocus() {
		focused = false
		pinned?.release()
		pinned = null
		focusedState?.value = false
		scaleJob?.cancel()
		zoom.scale.floatValue = 1f
		zoom.onTop.value = false
		imageAlpha = 1f
	}

	// Focus

	// Found by key when a list restores its focus, so no card needs a FocusRequester of its own
	override val anchorKey: Any get() = model.key
	override val anchorHasFocus: Boolean get() = focused
	override fun requestAnchorFocus() = focusTarget.requestFocus()

	private fun onFocusChanged(isFocused: Boolean) {
		if (isFocused == focused) return
		focused = isFocused
		focusedState?.value = isFocused
		zoom.onTop.value = isFocused
		invalidateDraw()
		invalidateSemantics()
		if (!isAttached) return
		if (isFocused) {
			pinned?.release()
			pinned = currentValueOf(LocalPinnableContainer)?.pin()
		} else {
			pinned?.release()
			pinned = null
		}
		scaleJob?.cancel()
		val scale = zoom.scale
		val from = scale.floatValue
		val target = if (isFocused) focusScale else 1f
		scaleJob = coroutineScope.launch {
			val start = withFrameNanos { it }
			var fraction = 0f
			while (isActive && fraction < 1f) {
				val now = withFrameNanos { it }
				fraction = ((now - start) / 1_000_000f / FOCUS_ANIMATION_MS).coerceIn(0f, 1f)
				scale.floatValue = from + (target - from) * FastOutSlowInEasing.transform(fraction)
			}
		}
		if (isFocused) {
			callbacks.onFocused()
			// Undispatched like foundation's focusable: the list starts scrolling in this frame, not the next one
			coroutineScope.launch(start = CoroutineStart.UNDISPATCHED) { bringIntoView() }
		}
	}

	// Cover

	private fun updatePlaceholder() {
		val hash = model.blurHash
		if (hash == placeholderHash) return
		placeholderHash = hash
		placeholder = hash?.let { blurHashSize(model.widthDp / model.heightDp) }
			?.let { (w, h) -> cachedBlurHash(hash, w, h)?.asImageBitmap() }
	}

	private fun loadImage() {
		val url = model.imageUrl
		if (url == imageUrl) return
		request?.dispose()
		request = null
		fadeJob?.cancel()
		fadeJob = null
		imageAlpha = 1f
		image = null
		val context = environment.context
		val loader = environment.imageLoader
		// Without a loader nothing is loaded, so nothing counts as loaded either
		imageUrl = if (context == null || loader == null) null else url
		if (context == null || loader == null || url == null) return

		val density = requireDensity()
		val width = (model.widthDp * density.density).roundToInt().coerceAtLeast(1)
		val height = (model.heightDp * density.density).roundToInt().coerceAtLeast(1)
		val radius = environment.coverShape.topStart.toPx(Size(width.toFloat(), height.toFloat()), density)
		val fade = !environment.lightMode
		request = loader.enqueue(
			ImageRequest.Builder(context)
				.data(url)
				.size(width, height)
				// Fill the card as the cover draws it (crop), so a different aspect ratio is not decoded too small
				.scale(if (model.fit) Scale.FIT else Scale.FILL)
				.apply { if (radius > 0f) transformations(RoundedCornersTransformation(radius)) }
				.listener(onSuccess = { _, result ->
					if (imageUrl != url) return@listener
					val bitmap = result.image.toBitmap().asImageBitmap()
					image = bitmap
					if (fade && result.dataSource != DataSource.MEMORY_CACHE) fadeIn() else imageAlpha = 1f
					invalidateDraw()
				})
				.build()
		)
	}

	private fun fadeIn() {
		fadeJob?.cancel()
		imageAlpha = 0f
		if (!isAttached) {
			imageAlpha = 1f
			return
		}
		fadeJob = coroutineScope.launch {
			val start = withFrameNanos { it }
			while (isActive && imageAlpha < 1f) {
				val now = withFrameNanos { it }
				imageAlpha = ((now - start) / 1_000_000f / CROSSFADE_MS).coerceIn(0f, 1f)
				invalidateDraw()
			}
		}
	}

	// Drawing

	override fun ContentDrawScope.draw() {
		val width = model.widthDp.dp.toPx()
		val height = model.heightDp.dp.toPx()
		val coverSize = Size(width, height)
		val image = image
		val radius = environment.coverShape.topStart.toPx(coverSize, this)

		if (image == null || imageAlpha < 1f) placeholder?.let { drawPlaceholder(it, coverSize, radius) }
		if (image != null) drawCover(image, coverSize)

		// Content first (icon of cards without an image, title of a focused grid card), badges and progress above it
		drawContent()
		environment.artwork?.let { drawOverlay(it, coverSize) }

		if (focused) {
			val stroke = environment.artwork?.frameWidth ?: 1.5.dp.toPx()
			val inset = stroke / 2
			drawRoundRect(
				color = FocusFrameColor,
				topLeft = Offset(inset, inset),
				size = Size(width - stroke, height - stroke),
				cornerRadius = CornerRadius((radius - inset).coerceAtLeast(0f)),
				style = Stroke(stroke),
			)
		}
	}

	private fun DrawScope.drawPlaceholder(bitmap: ImageBitmap, coverSize: Size, radius: Float) {
		val target = IntSize(coverSize.width.roundToInt(), coverSize.height.roundToInt())
		if (radius <= 0f) {
			drawImage(bitmap, dstOffset = IntOffset.Zero, dstSize = target)
			return
		}
		val path = clip?.takeIf { clipSize == coverSize } ?: Path().apply {
			addRoundRect(RoundRect(0f, 0f, coverSize.width, coverSize.height, CornerRadius(radius)))
		}.also {
			clip = it
			clipSize = coverSize
		}
		clipPath(path) { drawImage(bitmap, dstOffset = IntOffset.Zero, dstSize = target) }
	}

	/** Crop (or fit for channel logos) the loaded image into the cover; its corners are already cut by Coil. */
	private fun DrawScope.drawCover(bitmap: ImageBitmap, coverSize: Size) {
		val srcWidth = bitmap.width.toFloat()
		val srcHeight = bitmap.height.toFloat()
		if (srcWidth <= 0f || srcHeight <= 0f) return
		if (model.fit) {
			val factor = minOf(coverSize.width / srcWidth, coverSize.height / srcHeight)
			val w = srcWidth * factor
			val h = srcHeight * factor
			drawImage(
				bitmap,
				dstOffset = IntOffset(((coverSize.width - w) / 2).roundToInt(), ((coverSize.height - h) / 2).roundToInt()),
				dstSize = IntSize(w.roundToInt(), h.roundToInt()),
				alpha = imageAlpha,
			)
		} else {
			val factor = max(coverSize.width / srcWidth, coverSize.height / srcHeight)
			val cropWidth = (coverSize.width / factor).coerceAtMost(srcWidth)
			val cropHeight = (coverSize.height / factor).coerceAtMost(srcHeight)
			drawImage(
				bitmap,
				srcOffset = IntOffset(((srcWidth - cropWidth) / 2).roundToInt(), ((srcHeight - cropHeight) / 2).roundToInt()),
				srcSize = IntSize(cropWidth.roundToInt(), cropHeight.roundToInt()),
				dstSize = IntSize(coverSize.width.roundToInt(), coverSize.height.roundToInt()),
				alpha = imageAlpha,
			)
		}
	}

	private fun DrawScope.drawOverlay(art: CardArtwork, coverSize: Size) {
		val space = art.space

		// Top left: recording, then favourite
		var y = space
		val record = when (model.recording) {
			CardRecording.NONE -> null
			CardRecording.SINGLE -> art.recordSingle
			CardRecording.SERIES -> art.recordSeries
		}
		if (record != null) {
			drawImage(record, Offset(space, y))
			y += art.iconSize + space
		}
		if (model.favorite) art.favorite?.let { drawImage(it, Offset(space, y)) }

		// Top right: watched mark or number of unwatched episodes
		val badge = art.badgeSize
		if (model.watched) {
			val center = Offset(coverSize.width - space - badge / 2, space + badge / 2)
			drawCircle(art.badgeColor, radius = badge / 2, center = center)
			art.watched?.let { drawImage(it, Offset(center.x - it.width / 2f, center.y - it.height / 2f)) }
		} else if (model.unplayedCount > 0) {
			val number = art.badgeNumber(model.unplayedCount)
			val width = max(badge, number.size.width + space * 2)
			val height = max(badge, number.size.height + space * 2)
			val left = coverSize.width - space - width
			drawRoundRect(art.badgeColor, Offset(left, space), Size(width, height), CornerRadius(height / 2))
			drawText(
				number,
				topLeft = Offset(left + (width - number.size.width) / 2, space + (height - number.size.height) / 2),
			)
		}

		// Bottom: saved or live progress, above the title of a focused grid card
		val nowPlaying = environment.nowPlaying
		val playing = model.liveProgress && model.itemId != null && nowPlaying.playingId.value == model.itemId
		val progress = if (playing) nowPlaying.progress.floatValue else model.progress ?: return
		val titleHeight = overlayTitleHeight?.floatValue?.takeIf { focused && it > 0f }?.plus(space) ?: 0f
		val barHeight = art.progressHeight
		val barWidth = coverSize.width - space * 4
		val top = coverSize.height - space * 2 - barHeight - titleHeight
		translate(space * 2, top) {
			val corner = CornerRadius(barHeight, barHeight)
			drawRoundRect(art.progressBackground, size = Size(barWidth, barHeight), cornerRadius = corner)
			if (progress > 0f) {
				drawRoundRect(art.progressFill, size = Size(barWidth * progress.coerceAtMost(1f), barHeight), cornerRadius = corner)
			}
		}
	}

	// Keys: OK clicks, holding OK or MENU opens the menu, PLAY plays

	override fun onKeyEvent(event: androidx.compose.ui.input.key.KeyEvent): Boolean {
		val native = event.nativeKeyEvent
		return when (native.keyCode) {
			KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_SPACE -> {
				when (native.action) {
					KeyEvent.ACTION_DOWN -> {
						if (native.repeatCount == 0) {
							enterPressed = true
							longPressed = false
						} else if (enterPressed && !longPressed) {
							longPressed = true
							openMenu()
						}
					}

					// A release the system cancelled (the window lost the focus, e.g. to a menu that just opened) is no click
					KeyEvent.ACTION_UP -> {
						if (enterPressed && !longPressed && !native.isCanceled) callbacks.onClick()
						enterPressed = false
						longPressed = false
					}
				}
				true
			}

			KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_BUTTON_Y -> {
				if (native.action == KeyEvent.ACTION_UP && !native.isCanceled) openMenu()
				true
			}

			// Decided on the press, so down and up go to the same place: both stay with the card, or both travel on, to
			// the media session while music plays (it ignores a release without its press)
			KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> when (native.action) {
				KeyEvent.ACTION_DOWN -> {
					if (native.repeatCount == 0) playPressed = model.playable && callbacks.takesPlay()
					playPressed
				}

				KeyEvent.ACTION_UP -> {
					val pressed = playPressed
					playPressed = false
					if (pressed && !native.isCanceled) callbacks.onPlay(anchorSource)
					pressed
				}

				else -> false
			}

			else -> false
		}
	}

	override fun onPreKeyEvent(event: androidx.compose.ui.input.key.KeyEvent) = false

	private fun openMenu() {
		callbacks.onMenu(anchorSource)
	}

	private val anchorSource = TvMenuAnchorSource(::menuAnchor)

	/**
	 * Where the card is right now, for a menu beside it; measured only when a menu opens and while it follows the card,
	 * no card pays for it otherwise.
	 */
	private fun menuAnchor(): TvMenuAnchor? {
		if (!isAttached) return null
		// Inside the zoom layer: the corners come out zoomed by the current scale, which the anchor takes back out
		val coordinates = requireLayoutCoordinates()
		if (!coordinates.isAttached) return null
		val size = coordinates.size
		val topLeft = coordinates.localToWindow(Offset.Zero)
		val bottomRight = coordinates.localToWindow(Offset(size.width.toFloat(), size.height.toFloat()))
		// A card held by touch or mouse may have no focus, and so no zoom
		val target = if (focused) focusScale else 1f
		return TvMenuAnchor.fromVisible(topLeft.x, topLeft.y, bottomRight.x, bottomRight.y, zoom.scale.floatValue, target)
	}

	// Touch and mouse: a tap clicks

	override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
		val change = pointerEvent.changes.firstOrNull() ?: return
		// A drag that a list consumed for scrolling is no tap
		if (pass == PointerEventPass.Final) {
			if (pointerEvent.type == PointerEventType.Move && change.isConsumed) cancelPointer()
			return
		}
		if (pass != PointerEventPass.Main) return
		when (pointerEvent.type) {
			PointerEventType.Press -> {
				// Only the main button (or a finger) and only what no child took, as with the clickable card
				if (change.isConsumed || (change.type == PointerType.Mouse && !pointerEvent.buttons.isPrimaryPressed)) return
				pointerDown = true
				pointerLongPressed = false
				pointerLongPressJob?.cancel()
				// Holding opens the menu, as the long click of the clickable card did
				pointerLongPressJob = coroutineScope.launch {
					delay(currentValueOf(LocalViewConfiguration).longPressTimeoutMillis)
					if (pointerDown) {
						pointerLongPressed = true
						openMenu()
					}
				}
			}

			// Leaving the card ends the press: coming back in does not make it a tap again
			PointerEventType.Move -> if (pointerDown && !change.isInside(bounds)) cancelPointer()

			PointerEventType.Release -> {
				if (pointerDown && !change.isConsumed && change.isInside(bounds)) {
					change.consume()
					if (!pointerLongPressed) callbacks.onClick()
				}
				cancelPointer()
			}
		}
	}

	private fun PointerInputChange.isInside(bounds: IntSize) =
		position.x in 0f..bounds.width.toFloat() && position.y in 0f..bounds.height.toFloat()

	override fun onCancelPointerInput() = cancelPointer()

	private fun cancelPointer() {
		pointerDown = false
		pointerLongPressJob?.cancel()
		pointerLongPressJob = null
	}

	// Accessibility

	override val shouldMergeDescendantSemantics get() = true

	override fun SemanticsPropertyReceiver.applySemantics() {
		role = Role.Button
		model.title?.let { contentDescription = it }
		this.focused = this@TvCardNode.focused
		requestFocus { focusTarget.requestFocus() }
		onClick { callbacks.onClick(); true }
		onLongClick { openMenu(); true }
	}
}
