package org.jellyfin.androidtv.ui.playback.segment

import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.playback.jellyfin.mediasegment.MediaSegmentAction as PlayerMediaSegmentAction
import org.jellyfin.sdk.model.api.MediaSegmentType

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

		/** What can be chosen for a type: only intros and recaps are the same from episode to episode. */
		fun actionsFor(type: MediaSegmentType): List<MediaSegmentAction> = MediaSegmentAction.entries.filter {
			it != MediaSegmentAction.SKIP_IN_A_ROW || type == MediaSegmentType.INTRO || type == MediaSegmentType.RECAP
		}

		/**
		 * The new player's actions on the music path: intros are skipped whatever the preferences say, as the new player always did
		 * there. The preferences belong to the video players.
		 */
		val MusicPlayerSegmentActions = mapOf(MediaSegmentType.INTRO to PlayerMediaSegmentAction.SKIP)
	}

	fun getDefaultSegmentTypeAction(type: MediaSegmentType): MediaSegmentAction
	fun setDefaultSegmentTypeAction(type: MediaSegmentType, action: MediaSegmentAction)

	/**
	 * The action per supported type for the new player, which applies the minimum durations itself. Read it again for each item so
	 * changed preferences apply. [inARow]: the item follows an episode of the same series, see [EpisodesInARow].
	 */
	fun getPlayerSegmentActions(inARow: Boolean = false): Map<MediaSegmentType, PlayerMediaSegmentAction> =
		MediaSegmentRepository.SupportedTypes.associateWith { type -> getDefaultSegmentTypeAction(type).toPlayerAction(inARow) }

	/**
	 * The new player's actions for an item: [MusicPlayerSegmentActions] on the music path (see
	 * [org.jellyfin.androidtv.ui.playback.rewrite.isMusicPath]), otherwise [getPlayerSegmentActions].
	 */
	fun getPlayerSegmentActions(musicPath: Boolean, inARow: Boolean): Map<MediaSegmentType, PlayerMediaSegmentAction> =
		if (musicPath) MediaSegmentRepository.MusicPlayerSegmentActions else getPlayerSegmentActions(inARow)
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

fun MediaSegmentAction.toPlayerAction(inARow: Boolean): PlayerMediaSegmentAction = when (this) {
	MediaSegmentAction.NOTHING -> PlayerMediaSegmentAction.NOTHING
	MediaSegmentAction.SKIP -> PlayerMediaSegmentAction.SKIP
	MediaSegmentAction.ASK_TO_SKIP -> PlayerMediaSegmentAction.ASK_TO_SKIP
	MediaSegmentAction.SKIP_IN_A_ROW -> if (inARow) PlayerMediaSegmentAction.SKIP else PlayerMediaSegmentAction.ASK_TO_SKIP
}

class MediaSegmentRepositoryImpl(
	private val userPreferences: UserPreferences,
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
}
