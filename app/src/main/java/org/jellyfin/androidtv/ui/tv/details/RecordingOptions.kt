package org.jellyfin.androidtv.ui.tv.details

import org.jellyfin.sdk.model.api.SeriesTimerInfoDto

/** How much earlier a recording can start and how much later it can end, in seconds. */
val RECORDING_PADDINGS = listOf(0, 60, 300, 900, 1800, 3600, 5400, 7200, 10800)

/** The offered padding for [seconds]: the longest that is not longer. The server may have any other value. */
fun recordingPaddingIndex(seconds: Int?): Int =
	RECORDING_PADDINGS.indexOfLast { it <= (seconds ?: 0) }.coerceAtLeast(0)

/** What the dialog for a series recording changes; a padding nobody touched keeps the value of the server. */
data class RecordingOptions(
	val prePadding: Int,
	val postPadding: Int,
	val onlyNew: Boolean,
	val anyChannel: Boolean,
	val anyTime: Boolean,
) {
	fun applyTo(timer: SeriesTimerInfoDto) = timer.copy(
		prePaddingSeconds = prePadding,
		postPaddingSeconds = postPadding,
		recordNewOnly = onlyNew,
		recordAnyChannel = anyChannel,
		recordAnyTime = anyTime,
	)

	companion object {
		fun of(timer: SeriesTimerInfoDto) = RecordingOptions(
			prePadding = timer.prePaddingSeconds ?: 0,
			postPadding = timer.postPaddingSeconds ?: 0,
			onlyNew = timer.recordNewOnly == true,
			anyChannel = timer.recordAnyChannel == true,
			anyTime = timer.recordAnyTime == true,
		)
	}
}
