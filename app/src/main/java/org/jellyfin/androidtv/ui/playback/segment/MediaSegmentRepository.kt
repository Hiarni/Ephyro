package org.jellyfin.androidtv.ui.playback.segment

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.util.sdk.duration
import org.jellyfin.playback.jellyfin.mediasegment.MediaSegmentDecision
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.mediaSegmentsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.MediaSegmentDto
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.jellyfin.sdk.model.api.MediaType
import kotlin.time.Duration.Companion.seconds
import org.jellyfin.playback.jellyfin.mediasegment.MediaSegmentAction as PlayerMediaSegmentAction

interface MediaSegmentRepository {
	companion object {
		/**
		 * All media segments currently supported by the app. The order of these is used for the preferences UI.
		 */
		val SupportedTypes = listOf(
			MediaSegmentType.INTRO,
			MediaSegmentType.OUTRO,
			MediaSegmentType.PREVIEW,
			MediaSegmentType.RECAP,
			MediaSegmentType.COMMERCIAL,
		)

		/**
		 * The new player's actions for music: intros are skipped whatever the preferences say, as the new player always did for music.
		 * The preferences belong to the video players.
		 */
		val MusicPlayerSegmentActions = mapOf(MediaSegmentType.INTRO to PlayerMediaSegmentAction.SKIP)

		/**
		 * The minimum duration for a media segment to allow the [MediaSegmentAction.SKIP] action.
		 */
		val SkipMinDuration = MediaSegmentDecision.SkipMinDuration

		/**
		 * The minimum duration for a media segment to allow the [MediaSegmentAction.ASK_TO_SKIP] action.
		 */
		val AskToSkipMinDuration = MediaSegmentDecision.AskToSkipMinDuration

		/**
		 * The duration to wait before automatically hiding the "ask to skip" UI.
		 */
		val AskToSkipAutoHideDuration = 8.seconds
	}

	fun getDefaultSegmentTypeAction(type: MediaSegmentType): MediaSegmentAction
	fun setDefaultSegmentTypeAction(type: MediaSegmentType, action: MediaSegmentAction)

	suspend fun getSegmentsForItem(item: BaseItemDto): List<MediaSegmentDto>
	fun getMediaSegmentAction(segment: MediaSegmentDto): MediaSegmentAction

	/**
	 * The action per supported type for the new player, which applies the minimum durations itself. Read it again for each item so
	 * changed preferences apply.
	 */
	fun getPlayerSegmentActions(): Map<MediaSegmentType, PlayerMediaSegmentAction> =
		MediaSegmentRepository.SupportedTypes.associateWith { type -> getDefaultSegmentTypeAction(type).toPlayerAction() }

	/**
	 * The new player's actions for [item]: [MusicPlayerSegmentActions] for music, which plays in the new player also with the new video
	 * player switched off, otherwise [getPlayerSegmentActions].
	 */
	fun getPlayerSegmentActions(item: BaseItemDto?): Map<MediaSegmentType, PlayerMediaSegmentAction> =
		if (item?.mediaType == MediaType.AUDIO) MediaSegmentRepository.MusicPlayerSegmentActions else getPlayerSegmentActions()
}

fun Map<MediaSegmentType, MediaSegmentAction>.toMediaSegmentActionsString() =
	map { "${it.key.serialName}=${it.value.name}" }
		.joinToString(",")

/**
 * Read a string written by [toMediaSegmentActionsString]. Malformed entries and unknown types or actions are skipped.
 */
fun String.toMediaSegmentActions(): Map<MediaSegmentType, MediaSegmentAction> = split(",")
	.mapNotNull {
		runCatching {
			val (type, action) = it.split('=', limit = 2)
			MediaSegmentType.fromName(type) to MediaSegmentAction.valueOf(action)
		}.getOrNull()
	}
	.toMap()

fun MediaSegmentAction.toPlayerAction(): PlayerMediaSegmentAction = when (this) {
	MediaSegmentAction.NOTHING -> PlayerMediaSegmentAction.NOTHING
	MediaSegmentAction.SKIP -> PlayerMediaSegmentAction.SKIP
	MediaSegmentAction.ASK_TO_SKIP -> PlayerMediaSegmentAction.ASK_TO_SKIP
}

class MediaSegmentRepositoryImpl(
	private val userPreferences: UserPreferences,
	private val api: ApiClient,
) : MediaSegmentRepository {
	private val mediaTypeActions = mutableMapOf<MediaSegmentType, MediaSegmentAction>()

	init {
		restoreMediaTypeActions()
	}

	private fun restoreMediaTypeActions() {
		val restoredMediaTypeActions = userPreferences[UserPreferences.mediaSegmentActions].toMediaSegmentActions()

		mediaTypeActions.clear()
		mediaTypeActions.putAll(restoredMediaTypeActions)
	}

	private fun saveMediaTypeActions() {
		userPreferences[UserPreferences.mediaSegmentActions] = mediaTypeActions.toMediaSegmentActionsString()
	}

	override fun getDefaultSegmentTypeAction(type: MediaSegmentType): MediaSegmentAction {
		// Always return no action for unsupported types
		if (!MediaSegmentRepository.SupportedTypes.contains(type)) return MediaSegmentAction.NOTHING

		return mediaTypeActions.getOrDefault(type, MediaSegmentAction.NOTHING)
	}

	override fun setDefaultSegmentTypeAction(type: MediaSegmentType, action: MediaSegmentAction) {
		// Don't allow modifying actions for unsupported types
		if (!MediaSegmentRepository.SupportedTypes.contains(type)) return

		mediaTypeActions[type] = action
		saveMediaTypeActions()
	}

	override fun getMediaSegmentAction(segment: MediaSegmentDto): MediaSegmentAction {
		val action = getDefaultSegmentTypeAction(segment.type)
		// Skip the skip action if timespan is too short
		if (action == MediaSegmentAction.SKIP && segment.duration < MediaSegmentRepository.SkipMinDuration) return MediaSegmentAction.NOTHING
		// Skip the ask to skip action if timespan is too short
		if (action == MediaSegmentAction.ASK_TO_SKIP && segment.duration < MediaSegmentRepository.AskToSkipMinDuration) return MediaSegmentAction.NOTHING
		return action
	}

	override suspend fun getSegmentsForItem(item: BaseItemDto): List<MediaSegmentDto> = runCatching {
		withContext(Dispatchers.IO) {
			api.mediaSegmentsApi.getItemSegments(
				itemId = item.id,
				includeSegmentTypes = MediaSegmentRepository.SupportedTypes,
			).content.items
		}
	}.getOrDefault(emptyList())
}
