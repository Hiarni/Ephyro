package org.jellyfin.androidtv.ui.playback

import android.content.Context
import android.net.Uri
import org.jellyfin.androidtv.R

/** Reads the server's TranscodeReasons from a transcoding url, e.g. "VideoCodecNotSupported,AudioCodecNotSupported". */
fun transcodeReasonsFromUrl(url: String?): List<String> = url
	?.let { runCatching { Uri.parse(it).getQueryParameter("TranscodeReasons") }.getOrNull() }
	?.split(',')
	?.map { it.trim() }
	?.filter { it.isNotEmpty() }
	.orEmpty()

/** Groups the server's reasons into a few words the user understands. */
fun transcodeReasonResources(reasons: List<String>): List<Int> = reasons.map { reason ->
	when {
		reason.contains("Bitrate") -> R.string.transcode_reason_bitrate
		reason.startsWith("Subtitle") -> R.string.transcode_reason_subtitle
		reason.contains("Video") || reason == "RefFramesNotSupported" -> R.string.transcode_reason_video
		reason.contains("Audio") -> R.string.transcode_reason_audio
		reason.startsWith("Container") -> R.string.transcode_reason_container
		reason == "DirectPlayError" -> R.string.transcode_reason_direct_play_error
		else -> R.string.transcode_reason_other
	}
}.distinct()

fun describeTranscodeReasons(context: Context, reasons: List<String>): String {
	val resources = transcodeReasonResources(reasons).ifEmpty { listOf(R.string.transcode_reason_other) }
	return context.getString(R.string.transcode_notice, resources.joinToString(", ") { context.getString(it) })
}
