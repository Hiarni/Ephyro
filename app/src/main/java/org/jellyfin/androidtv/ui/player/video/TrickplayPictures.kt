package org.jellyfin.androidtv.ui.player.video

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import coil3.ImageLoader
import coil3.network.NetworkHeaders
import coil3.network.httpHeaders
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.request.maxBitmapSize
import coil3.size.Dimension
import coil3.size.Size
import coil3.toBitmap
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.trickplayApi
import org.jellyfin.sdk.api.client.util.AuthorizationHeaderBuilder
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import kotlin.time.Duration

/**
 * The small pictures of a video for the preview while seeking. The server puts many of them on one sheet (100 of them are about 23 MB
 * decoded), so the last sheet is kept here and the picture is a part of it, never a copy.
 */
class TrickplayPictures(
	private val api: ApiClient,
	private val imageLoader: ImageLoader,
	private val context: Context,
) {
	private var sheetUrl: String? = null
	private var sheet: Bitmap? = null

	/** Whether the server has such pictures for the version [source] of [item]. */
	fun has(item: BaseItemDto?, source: String?): Boolean = info(item, source) != null

	private fun info(item: BaseItemDto?, source: String?) = item?.trickplay?.get(source)?.values?.firstOrNull()

	/** The picture at [position]; null when there is none. Cancelling it, for the next position, drops a sheet that still loads. */
	suspend fun at(item: BaseItemDto?, source: String?, position: Duration): BitmapPainter? {
		val info = info(item, source) ?: return null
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
		val bitmap = sheet?.takeIf { sheetUrl == url } ?: load(url) ?: return null
		if (tile.x + info.width > bitmap.width || tile.y + info.height > bitmap.height) return null
		return BitmapPainter(bitmap.asImageBitmap(), IntOffset(tile.x, tile.y), IntSize(info.width, info.height))
	}

	private suspend fun load(url: String): Bitmap? {
		val header = AuthorizationHeaderBuilder.buildHeader(
			api.clientInfo.name,
			api.clientInfo.version,
			api.deviceInfo.id,
			api.deviceInfo.name,
			api.accessToken,
		)
		val request = ImageRequest.Builder(context)
			.data(url)
			.size(Size.ORIGINAL)
			.maxBitmapSize(Size(Dimension.Undefined, Dimension.Undefined))
			// Larger than some graphics chips take in one piece, and kept here, so not in the shared memory cache too
			.allowHardware(false)
			.memoryCachePolicy(CachePolicy.DISABLED)
			.httpHeaders(NetworkHeaders.Builder().set("Authorization", header).build())
			.build()
		val bitmap = (imageLoader.execute(request) as? SuccessResult)?.image?.toBitmap() ?: return null
		sheetUrl = url
		sheet = bitmap
		return bitmap
	}

	fun clear() {
		sheetUrl = null
		sheet = null
	}
}
