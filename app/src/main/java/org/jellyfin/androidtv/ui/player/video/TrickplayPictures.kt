package org.jellyfin.androidtv.ui.player.video

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapRegionDecoder
import android.graphics.Rect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.unit.IntSize
import coil3.Canvas
import coil3.Image
import coil3.ImageLoader
import coil3.decode.DecodeResult
import coil3.decode.Decoder
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.trickplayApi
import org.jellyfin.sdk.api.client.util.AuthorizationHeaderBuilder
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.TrickplayInfoDto
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import timber.log.Timber
import kotlin.time.Duration

/**
 * The small pictures of a video for the preview while seeking. The server puts many of them on one sheet, which can be far too large
 * to decode at once (Android draws no bitmap above 100 MB). So the last sheet is kept as the file it is, and only a strip of it is
 * decoded, no larger than the preview needs.
 */
class TrickplayPictures(
	private val api: ApiClient,
	private val imageLoader: ImageLoader,
	private val context: Context,
) {
	private class Sheet(val url: String, val decoder: BitmapRegionDecoder)
	private class Strip(val sheet: Sheet, val rows: IntRange, val sample: Int, val bitmap: Bitmap)

	private val mutex = Mutex()

	@Volatile
	private var sheet: Sheet? = null

	@Volatile
	private var strip: Strip? = null

	/** Whether the server has such pictures for the version [source] of [item]. */
	fun has(item: BaseItemDto?, source: String?): Boolean = !item?.trickplay?.get(source).isNullOrEmpty()

	private fun info(item: BaseItemDto?, source: String?, minWidth: Int): TrickplayInfoDto? {
		val sizes = item?.trickplay?.get(source)?.values.orEmpty()
		val width = trickplayWidth(sizes.map { it.width }, minWidth)
		return sizes.firstOrNull { it.width == width }
	}

	/**
	 * The picture at [position], sharp enough for a preview of [size] px; null when there is none. Cancelling it, for the next
	 * position, drops a sheet that still loads.
	 */
	suspend fun at(item: BaseItemDto?, source: String?, position: Duration, size: IntSize): BitmapPainter? {
		val info = info(item, source, size.width) ?: return null
		val sourceId = source?.toUUIDOrNull() ?: return null
		val tile = trickplayTile(
			position = position,
			interval = info.interval,
			columns = info.tileWidth,
			rows = info.tileHeight,
			width = info.width,
			height = info.height,
			count = info.thumbnailCount,
		) ?: return null
		val url = api.trickplayApi.getTrickplayTileImageUrl(
			itemId = item!!.id,
			width = info.width,
			index = tile.sheet,
			mediaSourceId = sourceId,
		)
		return withContext(Dispatchers.Default) {
			// One at a time: a decode can not be cancelled, those waiting behind it can
			mutex.withLock {
				val sheet = sheet?.takeIf { it.url == url } ?: load(url) ?: return@withLock null
				cut(sheet, info, tile, size)?.let { BitmapPainter(it.asImageBitmap()) }
			}
		}
	}

	private fun cut(sheet: Sheet, info: TrickplayInfoDto, tile: TrickplayTile, size: IntSize): Bitmap? {
		val decoder = sheet.decoder
		if (tile.x + info.width > decoder.width || tile.y + info.height > decoder.height) return null

		val sample = trickplaySample(info.width, info.height, size.width, size.height)
		val row = tile.y / info.height
		val strip = strip?.takeIf { it.sheet === sheet && it.sample == sample && row in it.rows }
			?: decode(sheet, info, row, sample)
			?: return null

		// A copy of its own, so that never more than this one picture goes to the graphics chip
		val x = tile.x / sample
		val y = (row - strip.rows.first) * info.height / sample
		val width = minOf(info.width / sample, strip.bitmap.width - x)
		val height = minOf(info.height / sample, strip.bitmap.height - y)
		if (width <= 0 || height <= 0) return null
		return Bitmap.createBitmap(strip.bitmap, x, y, width, height)
	}

	private fun decode(sheet: Sheet, info: TrickplayInfoDto, row: Int, sample: Int): Strip? {
		// Let go of the one before first, both together may be too much for a TV
		strip = null
		val rows = trickplayStrip(row, sheet.decoder.height / info.height, sheet.decoder.width, info.height, sample)
		val area = Rect(0, rows.first * info.height, sheet.decoder.width, (rows.last + 1) * info.height)
		val options = BitmapFactory.Options().apply { inSampleSize = sample }
		val bitmap = try {
			sheet.decoder.decodeRegion(area, options)
		} catch (err: IllegalArgumentException) {
			Timber.w(err, "Unable to decode trickplay pictures")
			null
		} catch (err: OutOfMemoryError) {
			Timber.w(err, "Not enough memory for the trickplay pictures")
			null
		}
		return bitmap?.let { Strip(sheet, rows, sample, it) }.also { strip = it }
	}

	private suspend fun load(url: String): Sheet? {
		val header = AuthorizationHeaderBuilder.buildHeader(
			api.clientInfo.name,
			api.clientInfo.version,
			api.deviceInfo.id,
			api.deviceInfo.name,
			api.accessToken,
		)
		val request = ImageRequest.Builder(context)
			.data(url)
			.decoderFactory { result, _, _ -> Decoder { DecodeResult(SheetFile(result.source.source().readByteArray()), isSampled = false) } }
			// Kept here, so not in the shared memory cache too
			.memoryCachePolicy(CachePolicy.DISABLED)
			.httpHeaders(NetworkHeaders.Builder().set("Authorization", header).build())
			.build()
		val file = (imageLoader.execute(request) as? SuccessResult)?.image as? SheetFile ?: return null
		val decoder = try {
			@Suppress("DEPRECATION")
			BitmapRegionDecoder.newInstance(file.bytes, 0, file.bytes.size, false)
		} catch (err: java.io.IOException) {
			Timber.w(err, "Unable to read trickplay pictures")
			null
		}
		return decoder?.let { Sheet(url, it) }?.also {
			strip = null
			sheet = it
		}
	}

	fun clear() {
		sheet = null
		strip = null
	}
}

/** A sheet as it came from the server, passed through the image loader for its cache on disk. It is never drawn. */
private class SheetFile(val bytes: ByteArray) : Image {
	override val size: Long get() = bytes.size.toLong()
	override val width: Int get() = -1
	override val height: Int get() = -1
	override val shareable: Boolean get() = true
	override fun draw(canvas: Canvas) = Unit
}
