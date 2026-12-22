package org.jellyfin.androidtv.ui

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.util.LruCache
import android.widget.ImageView
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.content.getSystemService
import androidx.core.graphics.drawable.toDrawable
import androidx.core.view.doOnAttach
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.lifecycle.lifecycleScope
import coil3.ImageLoader
import coil3.asImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.request.target
import coil3.request.transformations
import coil3.transform.CircleCropTransformation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.util.BlurHashDecoder
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import kotlin.math.round
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds

/**
 * An extension to the [ImageView] that makes it easy to load images from the network.
 * The [load] function takes a url, blurhash and placeholder to asynchronously load the image
 * using the lifecycle of the current fragment or activity.
 */
class AsyncImageView @JvmOverloads constructor(
	context: Context,
	attrs: AttributeSet? = null,
	defStyleAttr: Int = 0,
) : AppCompatImageView(context, attrs, defStyleAttr), KoinComponent {

	private val lifeCycleOwner get() = findViewTreeLifecycleOwner()
	private val imageLoader by inject<ImageLoader>()
	private val userPreferences by inject<UserPreferences>()
	private var loadJob: Job? = null

	/**
	 * The duration of the crossfade when changing switching the images of the url, blurhash and
	 * placeholder.
	 */
	var crossFadeDuration: Duration

	/**
	 * Shape the image to a circle and remove all corners.
	 */
	var circleCrop: Boolean

	init {
		// Read the attributes once and give the TypedArray back, it is a pooled resource
		val styledAttributes = context.obtainStyledAttributes(attrs, R.styleable.AsyncImageView, defStyleAttr, 0)
		@Suppress("MagicNumber")
		crossFadeDuration = styledAttributes.getInt(R.styleable.AsyncImageView_crossfadeDuration, 100).milliseconds
		circleCrop = styledAttributes.getBoolean(R.styleable.AsyncImageView_circleCrop, false)
		styledAttributes.recycle()
	}

	/**
	 * Load an image from the network using [url]. When the [url] is null or returns a bad response
	 * the [placeholder] is shown. A [blurHash] is shown while loading the image. An aspect ratio is
	 * required when using a BlurHash or the sizing will be incorrect.
	 */
	fun load(
		url: String? = null,
		blurHash: String? = null,
		placeholder: Drawable? = null,
		aspectRatio: Double = 1.0,
		blurHashResolution: Int = 32,
	) = doOnAttach {
		// Cancel the previous load if still running
		loadJob?.cancel()

		loadJob = lifeCycleOwner?.lifecycleScope?.launch(Dispatchers.IO) {
			var placeholderOrBlurHash = placeholder

			// Only show blurhash if an image is going to be loaded from the network
			val lightMode = userPreferences[UserPreferences.lightModeEnabled]
			if (url != null && blurHash != null && !lightMode && !isLowRamDevice(context) && aspectRatio > 0) {
				val width = if (aspectRatio > 1) round(blurHashResolution * aspectRatio).toInt() else blurHashResolution
				val height = if (aspectRatio >= 1) blurHashResolution else round(blurHashResolution / aspectRatio).toInt()
				val blurHashBitmap = decodeBlurHash(blurHash, width, height)
				if (blurHashBitmap != null) placeholderOrBlurHash = blurHashBitmap.toDrawable(resources)
			}

			// Start loading image or placeholder
			val request = if (url == null) {
				ImageRequest.Builder(context).apply {
					target(this@AsyncImageView)
					data(placeholder)
					if (circleCrop) transformations(CircleCropTransformation())
				}.build()
			} else {
				ImageRequest.Builder(context).apply {
					val crossFadeDurationMs = if (lightMode) 0 else crossFadeDuration.inWholeMilliseconds.toInt()
					if (crossFadeDurationMs > 0) crossfade(crossFadeDurationMs)
					else crossfade(false)

					target(this@AsyncImageView)
					data(url)
					placeholder(placeholderOrBlurHash?.asImage())
					if (circleCrop) transformations(CircleCropTransformation())
					error(placeholder?.asImage())
				}.build()
			}

			imageLoader.enqueue(request).job.await()
		}
	}
}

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
	BlurHashCache.bitmaps.get("$blurHash:$width:$height")

internal fun decodeBlurHash(blurHash: String, width: Int, height: Int): Bitmap? {
	val key = "$blurHash:$width:$height"
	BlurHashCache.bitmaps.get(key)?.let { return it }
	val bitmap = BlurHashDecoder.decode(blurHash, width, height) ?: return null
	BlurHashCache.bitmaps.put(key, bitmap)
	return bitmap
}
