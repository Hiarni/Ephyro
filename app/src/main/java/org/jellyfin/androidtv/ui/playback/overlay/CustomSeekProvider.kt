package org.jellyfin.androidtv.ui.playback.overlay

import android.content.Context
import android.graphics.Bitmap
import androidx.core.content.ContextCompat
import androidx.leanback.widget.PlaybackSeekDataProvider
import coil3.ImageLoader
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.Disposable
import coil3.request.ImageRequest
import coil3.request.maxBitmapSize
import coil3.request.allowHardware
import coil3.request.CachePolicy
import coil3.size.Dimension
import coil3.size.Size
import coil3.toBitmap
import org.jellyfin.androidtv.R
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.trickplayApi
import org.jellyfin.sdk.api.client.util.AuthorizationHeaderBuilder
import org.jellyfin.sdk.model.serializer.toUUIDOrNull

class CustomSeekProvider(
	private val videoPlayerAdapter: VideoPlayerAdapter,
	private val imageLoader: ImageLoader,
	private val api: ApiClient,
	private val context: Context,
	private val forwardTime: Long
) : PlaybackSeekDataProvider() {
	private var currentSeekPositions = LongArray(0)

	private var cachedPlaceholderThumbnail: Bitmap? = null

	// One trickplay sheet holds many thumbnails (10x10 tiles of 320 px is about 23 MB decoded). It is
	// decoded once and the thumbnails are cut out here, instead of decoding the whole sheet per thumbnail.
	private class Crop(val index: Int, val x: Int, val y: Int, val width: Int, val height: Int, val callback: ResultCallback)
	private var sheetUrl: String? = null
	private var sheetBitmap: Bitmap? = null
	private val sheetRequests = mutableMapOf<String, Disposable>()
	private val pendingCrops = mutableMapOf<String, MutableList<Crop>>()

	override fun getSeekPositions(): LongArray {
		if (!videoPlayerAdapter.canSeek()) return LongArray(0)

		val currentSeekPosition = videoPlayerAdapter.currentPosition
		val videoEndPosition = videoPlayerAdapter.duration

		val firstSeekPosition = currentSeekPosition % forwardTime
		val lastSeekPosition = videoEndPosition - ((videoEndPosition - currentSeekPosition) % forwardTime)
		val seekPositionCount = ((lastSeekPosition - firstSeekPosition) / forwardTime).toInt() + 1

		val seekPositions = ArrayList<Long>(seekPositionCount + 2) // intermediate seek positions + beginning + end position
		seekPositions.add(0L)
		// Omit the first seek position if it represents the beginning of the video
		if (firstSeekPosition != 0L) {
			seekPositions.add(firstSeekPosition)
		}
		// Add all available seek positions but the last one
		for (i in 1..<seekPositionCount - 1) {
			seekPositions.add(firstSeekPosition + (i * forwardTime))
		}
		// Omit the last seek position if it represents the end of the video
		if (lastSeekPosition != videoEndPosition) {
			seekPositions.add(lastSeekPosition)
		}
		// Omit the video end seek position if it represents the beginning of the video
		if (videoEndPosition != 0L) {
			seekPositions.add(videoEndPosition)
		}

		currentSeekPositions = seekPositions.toLongArray()
		return currentSeekPositions
	}

	override fun getThumbnail(index: Int, callback: ResultCallback) {
		if (index >= currentSeekPositions.size) return
		loadThumbnail(index, currentSeekPositions[index], callback)
	}

	/**
	 * The thumbnail at any position, for the preview while skipping with left/right.
	 * Returns false when the item has no trickplay images.
	 */
	fun getThumbnailAt(positionMs: Long, callback: ResultCallback): Boolean = loadThumbnail(0, positionMs, callback)

	private fun loadThumbnail(index: Int, currentTimeMs: Long, callback: ResultCallback): Boolean {
		val item = videoPlayerAdapter.currentlyPlayingItem
		val mediaSource = videoPlayerAdapter.currentMediaSource
		val mediaSourceId = mediaSource?.id?.toUUIDOrNull()
		if (item == null || mediaSource == null || mediaSourceId == null) return false

		val trickPlayResolutions = item.trickplay?.get(mediaSource.id)
		val trickPlayInfo = trickPlayResolutions?.values?.firstOrNull() ?: return false

		val currentTile = currentTimeMs.floorDiv(trickPlayInfo.interval).toInt()

		val tileSize = trickPlayInfo.tileWidth * trickPlayInfo.tileHeight
		val tileOffset = currentTile % tileSize
		val tileIndex = currentTile / tileSize

		val tileOffsetX = tileOffset % trickPlayInfo.tileWidth
		val tileOffsetY = tileOffset / trickPlayInfo.tileWidth
		val offsetX = tileOffsetX * trickPlayInfo.width
		val offsetY = tileOffsetY * trickPlayInfo.height

		val url = api.trickplayApi.getTrickplayTileImageUrl(
			itemId = item.id,
			width = trickPlayInfo.width,
			index = tileIndex,
			mediaSourceId = mediaSourceId,
		)

		val placeholderThumbnail = getPlaceholderThumbnail(trickPlayInfo.width, trickPlayInfo.height)
		val crop = Crop(index, offsetX, offsetY, trickPlayInfo.width, trickPlayInfo.height, callback)

		val sheet = sheetBitmap
		if (sheet != null && sheetUrl == url) {
			deliver(sheet, crop, placeholderThumbnail)
			return true
		}

		callback.onThumbnailLoaded(placeholderThumbnail, index)

		// The sheet is already loading for another thumbnail: wait for it instead of decoding it again
		pendingCrops[url]?.let { waiting ->
			waiting.add(crop)
			return true
		}
		pendingCrops[url] = mutableListOf(crop)

		sheetRequests[url] = imageLoader.enqueue(ImageRequest.Builder(context).apply {
			data(url)
			size(Size.ORIGINAL)
			maxBitmapSize(Size(Dimension.Undefined, Dimension.Undefined))
			// Cut locally, so it must be a software bitmap; kept here, so not in the shared memory cache too
			allowHardware(false)
			memoryCachePolicy(CachePolicy.DISABLED)
			httpHeaders(NetworkHeaders.Builder().apply {
				set(
					key = "Authorization",
					value = AuthorizationHeaderBuilder.buildHeader(
						api.clientInfo.name,
						api.clientInfo.version,
						api.deviceInfo.id,
						api.deviceInfo.name,
						api.accessToken
					)
				)
			}.build())

			target(
				onError = { _ ->
					sheetRequests.remove(url)
					pendingCrops.remove(url)
				},
				onSuccess = { image ->
					sheetRequests.remove(url)
					val bitmap = image.toBitmap()
					sheetUrl = url
					sheetBitmap = bitmap
					pendingCrops.remove(url)?.forEach { deliver(bitmap, it, placeholderThumbnail) }
				}
			)
		}.build())
		return true
	}

	private fun deliver(sheet: Bitmap, crop: Crop, placeholder: Bitmap) {
		val fits = crop.x + crop.width <= sheet.width && crop.y + crop.height <= sheet.height
		val thumbnail = if (fits) Bitmap.createBitmap(sheet, crop.x, crop.y, crop.width, crop.height) else placeholder
		crop.callback.onThumbnailLoaded(thumbnail, crop.index)
	}

	override fun reset() {
		for (request in sheetRequests.values) {
			if (!request.isDisposed) request.dispose()
		}
		sheetRequests.clear()
		pendingCrops.clear()
		sheetUrl = null
		sheetBitmap = null

		currentSeekPositions = LongArray(0)
	}

	fun getPlaceholderThumbnail(width: Int, height: Int): Bitmap {
		if (cachedPlaceholderThumbnail?.width == width && cachedPlaceholderThumbnail?.height == height) {
			return cachedPlaceholderThumbnail!!
		}

		val color = ContextCompat.getColor(context, R.color.black_transparent_light)
		val result = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
		result.eraseColor(color)
		cachedPlaceholderThumbnail = result
		return result
	}
}
