package org.jellyfin.androidtv.ui.playback

import android.app.Activity
import android.content.Context
import android.content.Intent
import org.jellyfin.androidtv.data.repository.ExternalAppRepository
import org.jellyfin.androidtv.ui.navigation.ActivityDestinations
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import org.jellyfin.androidtv.data.repository.ExternalPlayer

/**
 * Utility class to launch the playback UI for an item.
 */
class PlaybackLauncher(
	private val mediaManager: MediaManager,
	private val videoQueueManager: VideoQueueManager,
	private val navigationRepository: NavigationRepository,
	private val externalAppRepository: ExternalAppRepository,
	private val videoParts: VideoParts,
) {
	private val BaseItemDto.supportsExternalPlayer
		get() = when (type) {
			BaseItemKind.MOVIE,
			BaseItemKind.EPISODE,
			BaseItemKind.VIDEO,
			BaseItemKind.SERIES,
			BaseItemKind.SEASON,
			BaseItemKind.RECORDING,
			BaseItemKind.TV_CHANNEL,
			BaseItemKind.PROGRAM,
				-> true

			else -> false
		}

	/**
	 * A list with music and videos plays only what the title at [itemsPosition] is: each has a player of its own. Videos go to
	 * [externalPlayer] when one is given, whatever the settings say.
	 */
	@Suppress("LongParameterList")
	fun launch(
		context: Context,
		items: List<BaseItemDto>,
		position: Int? = null,
		replace: Boolean = false,
		itemsPosition: Int = 0,
		shuffle: Boolean = false,
		externalPlayer: ExternalPlayer? = null,
		tracks: TrackChoice? = null,
	) {
		val isAudio = items.getOrNull(itemsPosition)?.mediaType == MediaType.AUDIO
		val alike = items.filter { (it.mediaType == MediaType.AUDIO) == isAudio }
		val before = items.take(itemsPosition).count { (it.mediaType == MediaType.AUDIO) == isAudio }
		launchAlike(context, alike, isAudio, position, replace, before, shuffle, externalPlayer, tracks)
	}

	@Suppress("LongParameterList")
	private fun launchAlike(
		context: Context,
		items: List<BaseItemDto>,
		isAudio: Boolean,
		position: Int?,
		replace: Boolean,
		itemsPosition: Int,
		shuffle: Boolean,
		externalPlayer: ExternalPlayer?,
		tracks: TrackChoice?,
	) {
		if (isAudio) {
			mediaManager.playNow(context, items, itemsPosition, shuffle, position?.milliseconds ?: Duration.ZERO)
			navigationRepository.navigate(Destinations.nowPlaying)
		} else {
			val items = if (shuffle) videoParts.shuffled(items) else items

			// Without the intros of the cinema mode (told by their type): most external players do not say how they ended,
			// playback would stop before the film
			val external = items.filter { it.type != BaseItemKind.TRAILER }
			// Also null when the chosen app is gone and there is no other: the settings show the own player then
			val useExternal = externalPlayer != null || externalAppRepository.getCurrentExternalPlayerApp(context) != null
			if (useExternal && external.isNotEmpty() && external.all { it.supportsExternalPlayer }) {
				videoQueueManager.setCurrentVideoQueue(external)
				videoQueueManager.setCurrentMediaPosition(items.take(itemsPosition).count { it.type != BaseItemKind.TRAILER })
				val intent = ActivityDestinations.externalPlayer(context, position?.milliseconds ?: Duration.ZERO, externalPlayer?.component)
				// Started from a remote control there is no activity, which Android only allows with this flag
				if (context !is Activity) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
				context.startActivity(intent)
			} else {
				videoQueueManager.setCurrentVideoQueue(items.toList())
				videoQueueManager.chooseTracks(tracks)
				videoQueueManager.setCurrentMediaPosition(itemsPosition)
				if (items.isEmpty()) return

				navigationRepository.navigate(Destinations.videoPlayer(position), replace)
			}
		}
	}
}
