package org.jellyfin.playback.jellyfin.mediasegment

import org.jellyfin.sdk.model.api.MediaSegmentDto
import org.jellyfin.sdk.model.api.MediaSegmentType
import org.jellyfin.sdk.model.extensions.ticks
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * What the player does when playback naturally reaches the start of a media segment.
 */
enum class MediaSegmentAction {
	/**
	 * Don't take any action for this segment.
	 */
	NOTHING,

	/**
	 * Seek to the end of the segment. Only when playing over the segment start, never when seeking into it.
	 */
	SKIP,

	/**
	 * Ask the user whether to skip the segment, see [MediaSegmentService.askToSkip].
	 */
	ASK_TO_SKIP,
}

object MediaSegmentDecision {
	/**
	 * The minimum duration for a media segment to allow the [MediaSegmentAction.SKIP] action. Shorter segments would only stutter.
	 */
	val SkipMinDuration = 1.seconds

	/**
	 * The minimum duration for a media segment to allow the [MediaSegmentAction.ASK_TO_SKIP] action. Shorter segments would only
	 * flash the prompt.
	 */
	val AskToSkipMinDuration = 3.seconds

	/**
	 * Decide the action for a segment of [type] lasting [duration] when the user chose [action] for that type (null when not chosen).
	 * Unknown types never act, and segments shorter than the minimum of their action do nothing.
	 */
	fun decide(type: MediaSegmentType, duration: Duration, action: MediaSegmentAction?): MediaSegmentAction = when {
		type == MediaSegmentType.UNKNOWN -> MediaSegmentAction.NOTHING
		action == MediaSegmentAction.SKIP && duration >= SkipMinDuration -> MediaSegmentAction.SKIP
		action == MediaSegmentAction.ASK_TO_SKIP && duration >= AskToSkipMinDuration -> MediaSegmentAction.ASK_TO_SKIP
		else -> MediaSegmentAction.NOTHING
	}

	/**
	 * Decide the action for [segment] with the per-type [actions] chosen by the user.
	 */
	fun decide(segment: MediaSegmentDto, actions: Map<MediaSegmentType, MediaSegmentAction>): MediaSegmentAction =
		decide(segment.type, (segment.endTicks - segment.startTicks).ticks, actions[segment.type])
}

/**
 * Emitted by [MediaSegmentService.askToSkip] for segments with the [MediaSegmentAction.ASK_TO_SKIP] action.
 */
sealed interface MediaSegmentAskEvent {
	val segment: MediaSegmentDto

	/**
	 * Playback naturally reached the start of [segment]: offer to skip it.
	 */
	data class Show(override val segment: MediaSegmentDto) : MediaSegmentAskEvent

	/**
	 * Playback left [segment] (it ended, the user seeked out of it, the playing item changed or playback stopped):
	 * the offer no longer applies.
	 */
	data class Hide(override val segment: MediaSegmentDto) : MediaSegmentAskEvent
}
