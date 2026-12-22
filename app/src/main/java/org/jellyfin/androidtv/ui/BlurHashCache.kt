package org.jellyfin.androidtv.ui

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.ui.unit.IntSize
import androidx.core.content.getSystemService
import org.jellyfin.androidtv.util.BlurHashDecoder
import kotlin.math.round

private const val BLURHASH_RESOLUTION = 32

// Real images stay far below this; a broken aspect ratio from the server must not make the decoded bitmap huge
private const val BLURHASH_MAX_ASPECT_RATIO = 16f

private object BlurHashCache {
	// Decoded BlurHashes are tiny (32 px, about 6 KB), keeping a few hundred costs about 2 MB and saves
	// decoding them again for every card that scrolls back into view
	@Suppress("MagicNumber")
	val bitmaps = LruCache<String, Bitmap>(384)

	@Volatile
	var lowRamDevice: Boolean? = null
}

internal fun isLowRamDevice(context: Context): Boolean = BlurHashCache.lowRamDevice
	?: (context.getSystemService<ActivityManager>()?.isLowRamDevice == true).also { BlurHashCache.lowRamDevice = it }

/** A BlurHash that [decodeBlurHash] already decoded, without decoding it: for drawing on the main thread. */
internal fun cachedBlurHash(blurHash: String, width: Int, height: Int): Bitmap? =
	BlurHashCache.bitmaps.get(blurHashKey(blurHash, width, height))

/**
 * The BlurHash as a bitmap of [width] x [height] pixels, from the cache shared by all images (cards, compose images and
 * the leanback image views). A broken hash from the server gives null: the image then shows no placeholder.
 */
internal fun decodeBlurHash(blurHash: String, width: Int, height: Int): Bitmap? {
	// Checked before the cache, so a broken hash is neither decoded nor cached
	if (width <= 0 || height <= 0 || !BlurHashDecoder.isValid(blurHash)) return null
	val key = blurHashKey(blurHash, width, height)
	BlurHashCache.bitmaps.get(key)?.let { return it }
	val bitmap = BlurHashDecoder.decode(blurHash, width, height) ?: return null
	BlurHashCache.bitmaps.put(key, bitmap)
	return bitmap
}

private fun blurHashKey(blurHash: String, width: Int, height: Int) = "$blurHash:$width:$height"

/**
 * Pixel size of a decoded BlurHash placeholder: [resolution] px on the short side, the long side after [aspectRatio], as
 * AsyncImageView decodes it. Null for an aspect ratio that is not a positive number.
 */
internal fun blurHashPixelSize(aspectRatio: Float, resolution: Int = BLURHASH_RESOLUTION): IntSize? {
	if (!aspectRatio.isFinite() || aspectRatio <= 0f) return null
	val ratio = aspectRatio.coerceIn(1f / BLURHASH_MAX_ASPECT_RATIO, BLURHASH_MAX_ASPECT_RATIO)
	val width = if (ratio > 1) round(resolution * ratio).toInt() else resolution
	val height = if (ratio >= 1) resolution else round(resolution / ratio).toInt()
	return IntSize(width, height)
}
