package org.jellyfin.androidtv.data.service

import android.content.Context
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import coil3.ImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.size.Precision
import coil3.toBitmap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.auth.model.Server
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.constant.BackdropBehavior
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.boxBlurred
import org.jellyfin.androidtv.util.apiclient.itemBackdropImages
import org.jellyfin.androidtv.util.apiclient.parentBackdropImages
import org.jellyfin.androidtv.util.hidesSpoilersOf
import org.jellyfin.sdk.Jellyfin
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.imageApi
import org.jellyfin.sdk.model.api.BaseItemDto
import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class BackgroundService(
	private val context: Context,
	private val jellyfin: Jellyfin,
	private val api: ApiClient,
	private val userPreferences: UserPreferences,
	private val imageLoader: ImageLoader,
) {
	companion object {
		val SLIDESHOW_DURATION = 30.seconds
		val TRANSITION_DURATION = 800.milliseconds

		// Blurred backdrops are loaded at 1/6 of the screen width and blurred once, a GPU blur on every frame made
		// scrolling stutter on weak TV devices
		private const val BLUR_DOWNSCALE = 6
		private const val BLUR_RADIUS = 2
	}

	// Async. All fields below are only read and written on the main thread: the loading job runs on it and leaves it
	// only to load and decode, so a job cancelled by a newer setBackground can never publish its stale picture.
	private val scope = MainScope()

	// Seams for tests: what loads one backdrop, where it runs and the clock of the transition delay
	internal var loadBackdrop: suspend (url: String, width: Int, blur: Boolean) -> ImageBitmap? = ::decodeBackdrop
	internal var loadDispatcher: CoroutineDispatcher = Dispatchers.IO
	internal var clock: () -> Long = { Instant.now().toEpochMilli() }
	private var loadBackgroundsJob: Job? = null
	private var updateBackgroundTimerJob: Job? = null
	private var lastBackgroundTimerUpdate = 0L
	private var loadedUrls = emptySet<String>()
	private var loadedBlur = false

	// Current background data
	private var _backgrounds = emptyList<ImageBitmap>()
	private var _currentIndex = 0
	private var _currentBackground = MutableStateFlow<ImageBitmap?>(null)
	private var _enabled = MutableStateFlow(true)
	val currentBackground get() = _currentBackground.asStateFlow()
	val enabled get() = _enabled.asStateFlow()
	private val _vivid = MutableStateFlow(false)
	val vivid get() = _vivid.asStateFlow()

	/**
	 * Use all available backdrops from [baseItem] as background.
	 */
	@JvmOverloads
	fun setBackground(baseItem: BaseItemDto?, sharp: Boolean = false, vivid: Boolean = false) {
		// Vivid: the details page darkens the backdrop itself where its text sits, so the picture stays bright
		_vivid.value = vivid

		val backdropBehavior = userPreferences[UserPreferences.backdropBehavior]

		// Check if item is set and backgrounds are enabled. The details page has its own switch, so it can keep its
		// picture while the other pages have none, or the other way round.
		val enabled = if (vivid) userPreferences[UserPreferences.detailsBackdropEnabled] else backdropBehavior != BackdropBehavior.DISABLED
		if (baseItem == null || !enabled)
			return clearBackgrounds()

		// Enable blur for backdrops
		// The blur costs a lot of graphics power on weak devices, light mode skips it
		val blur = !sharp && backdropBehavior == BackdropBehavior.BACKDROP_WITH_BLUR && !userPreferences[UserPreferences.lightModeEnabled]

		// Get all backdrop urls, sized for the screen so the server scales them down. Blurred
		// backdrops lose their detail anyway, so a fraction of the screen width is enough there.
		val width = backdropWidth(blur)
		val ownBackdrops = if (userPreferences.hidesSpoilersOf(baseItem)) emptyList() else baseItem.itemBackdropImages
		val backdropUrls = (ownBackdrops + baseItem.parentBackdropImages)
			.map { it.getUrl(api, maxWidth = width) }
			.toSet()

		loadBackgrounds(backdropUrls, width, blur)
	}

	/**
	 * Use splashscreen from [server] as background.
	 */
	fun setBackground(server: Server) {
		// Check if item is set and backgrounds are enabled
		if (userPreferences[UserPreferences.backdropBehavior] == BackdropBehavior.DISABLED)
			return clearBackgrounds()

		// Check if splashscreen is enabled in (cached) branding options
		if (!server.splashscreenEnabled)
			return clearBackgrounds()

		// Manually grab the backdrop URL
		val api = jellyfin.createApi(baseUrl = server.address)
		val splashscreenUrl = api.imageApi.getSplashscreenUrl()

		loadBackgrounds(setOf(splashscreenUrl), backdropWidth(blur = false), blur = false)
	}

	private fun backdropWidth(blur: Boolean): Int {
		val metrics = context.resources.displayMetrics
		val screenWidth = maxOf(metrics.widthPixels, metrics.heightPixels).coerceIn(640, 3840)
		return if (blur) screenWidth / BLUR_DOWNSCALE else screenWidth
	}

	internal fun loadBackgrounds(backdropUrls: Set<String>, width: Int, blur: Boolean) {
		if (backdropUrls.isEmpty()) return clearBackgrounds()

		// Re-enable backgrounds if disabled
		_enabled.value = true

		// Moving between items that share their backdrops (episodes of one series, items of one
		// folder) must not reload and decode the same images again
		if (backdropUrls == loadedUrls && blur == loadedBlur && (_backgrounds.isNotEmpty() || loadBackgroundsJob?.isActive == true)) return
		loadedUrls = backdropUrls
		loadedBlur = blur

		// Cancel current loading job: its pictures belong to the item before
		loadBackgroundsJob?.cancel()
		loadBackgroundsJob = scope.launch {
			val loaded = mutableListOf<ImageBitmap>()
			for (url in backdropUrls) {
				// Back on the main thread only while this job is still wanted: withContext checks on its return when it
				// switched threads, ensureActive also when it did not (a load that could not be cancelled any more)
				val bitmap = withContext(loadDispatcher) { loadBackdrop(url, width, blur) }
				ensureActive()
				if (bitmap == null) continue
				loaded += bitmap
				_backgrounds = loaded.toList()

				// Show the first backdrop right away, the others follow in the slideshow
				if (loaded.size == 1) {
					_currentIndex = 0
					update()
				}
			}

			if (loaded.isEmpty()) {
				_backgrounds = emptyList()
				_currentIndex = 0
				update()
			} else if (loaded.size > 1) {
				// Start the slideshow timer now that more backdrops are known
				update()
			}
		}
	}

	private suspend fun decodeBackdrop(url: String, width: Int, blur: Boolean): ImageBitmap? {
		// Without a size Coil decodes at the original resolution (often 4K, ~33 MB each)
		val height = width * 9 / 16
		return imageLoader.execute(
			request = ImageRequest.Builder(context)
				.data(url)
				.size(width, height)
				.precision(Precision.INEXACT)
				.allowHardware(!blur)
				.build()
		).image?.toBitmap()
			?.let { if (blur) it.boxBlurred(BLUR_RADIUS) else it }
			?.asImageBitmap()
	}

	fun clearBackgrounds() {
		loadBackgroundsJob?.cancel()
		loadedUrls = emptySet()

		// Re-enable backgrounds if disabled
		_enabled.value = true

		if (_backgrounds.isEmpty()) return

		_backgrounds = emptyList()
		update()
	}

	/**
	 * Disable the showing of backgrounds until any function manipulating the backgrounds is called.
	 */
	fun disable() {
		_enabled.value = false
	}

	internal fun update() {
		val now = clock()
		if (lastBackgroundTimerUpdate > now - TRANSITION_DURATION.inWholeMilliseconds)
			return setTimer((lastBackgroundTimerUpdate - now).milliseconds + TRANSITION_DURATION, false)

		lastBackgroundTimerUpdate = now

		// Get next background to show
		if (_currentIndex >= _backgrounds.size) _currentIndex = 0

		// Set background
		_currentBackground.value = _backgrounds.getOrNull(_currentIndex)

		// Set timer for next background
		if (_backgrounds.size > 1) setTimer()
		else updateBackgroundTimerJob?.cancel()
	}

	private fun setTimer(updateDelay: Duration = SLIDESHOW_DURATION, increaseIndex: Boolean = true) {
		updateBackgroundTimerJob?.cancel()
		updateBackgroundTimerJob = scope.launch {
			delay(updateDelay)

			if (increaseIndex) _currentIndex++

			update()
		}
	}
}
