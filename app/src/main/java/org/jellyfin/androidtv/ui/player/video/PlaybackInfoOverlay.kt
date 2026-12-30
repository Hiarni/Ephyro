package org.jellyfin.androidtv.ui.player.video

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.card.MediaInfoFormat
import org.jellyfin.androidtv.ui.composable.rememberQueueEntry
import org.jellyfin.playback.core.mediastream.MediaConversionMethod
import org.jellyfin.playback.core.mediastream.mediaStreamFlow
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStreamType
import java.text.NumberFormat
import kotlin.time.Duration.Companion.seconds

private val Good = Color(0xFF7DD3A8)
private val Warning = Color(0xFFFBBF24)
private const val SAMPLE_MS = 1000L
private const val BITS_PER_MBIT = 1_000_000.0
private const val MIN_DROPPED_SCALE = 5f
private const val MIN_BUFFER_SCALE = 10f

private fun number(value: Double, digits: Int): String = NumberFormat.getInstance().apply { maximumFractionDigits = digits }.format(value)

/** How the video runs right now, and below what is played. It measures only while it is shown. */
@Composable
fun PlaybackInfoOverlay(
	session: PlayerSession,
	source: MediaSourceInfo?,
	modifier: Modifier = Modifier,
	/** Number of the audio track that plays. */
	selectedAudio: Int? = null,
) {
	val entry by rememberQueueEntry(session.playbackManager)
	val mediaStream by entry?.mediaStreamFlow?.collectAsState(null) ?: return
	val stream = mediaStream ?: return

	var diagnosis by remember(entry) { mutableStateOf(PlayerDiagnosis()) }
	var atEnd by remember(entry) { mutableStateOf(false) }
	LaunchedEffect(entry) {
		while (true) {
			session.playbackManager.backend.getDiagnostics()?.let { values ->
				val waiting = session.playbackManager.state.buffering.value && !session.paused
				atEnd = session.duration > 0.seconds && session.position + values.buffered >= session.duration - 2.seconds
				diagnosis = diagnosis.plus(DiagnosisSample(values, waiting = waiting, running = !waiting && !session.paused))
			}
			delay(SAMPLE_MS)
		}
	}

	val transcodes = stream.conversionMethod == MediaConversionMethod.Transcode
	val latest = diagnosis.latest
	val streams = source?.mediaStreams.orEmpty()
	val video = streams.firstOrNull { it.type == MediaStreamType.VIDEO }
	val audioTracks = streams.filter { it.type == MediaStreamType.AUDIO }
	val audio = audioTracks.firstOrNull { it.index == (selectedAudio ?: stream.audioIndex) } ?: audioTracks.firstOrNull()

	Column(
		verticalArrangement = Arrangement.spacedBy(5.dp),
		modifier = modifier
			.background(EphyroColors.Background.copy(alpha = 0.9f), JellyfinTheme.shapes.medium)
			.padding(horizontal = 16.dp, vertical = 14.dp)
			.width(320.dp),
	) {
		Verdict(diagnosis.verdict(atEnd, session.live), transcodes)

		val dropped = diagnosis.dropped
		InfoLine(
			stringResource(R.string.diagnosis_dropped),
			stringResource(R.string.diagnosis_dropped_value, dropped.lastOrNull() ?: 0, latest?.droppedFrames ?: 0),
		)
		Curve(dropped.map { it.toFloat() }, MIN_DROPPED_SCALE, EphyroColors.AccentLight)
		InfoLine(stringResource(R.string.diagnosis_buffer), stringResource(R.string.diagnosis_seconds, latest?.buffered?.inWholeSeconds ?: 0))
		Curve(diagnosis.samples.map { it.values.buffered.inWholeSeconds.toFloat() }, MIN_BUFFER_SCALE, Good)

		val loaded = diagnosis.bitsPerSecond?.let { stringResource(R.string.diagnosis_mbit, number(it / BITS_PER_MBIT, 0)) }
		// What the server makes of it has another size
		val needed = source?.bitrate?.takeIf { it > 0 && !transcodes }?.let { stringResource(R.string.diagnosis_needed, number(it / BITS_PER_MBIT, 1)) }
		InfoLine(stringResource(R.string.diagnosis_loaded), listOfNotNull(loaded, needed).joinToString(" · "))
		val gaps = latest?.audioGaps ?: 0
		if (gaps > 0) InfoLine(stringResource(R.string.diagnosis_audio_gaps), pluralStringResource(R.plurals.diagnosis_times, gaps, gaps))

		Box(Modifier.padding(vertical = 4.dp).fillMaxWidth().height(1.dp).background(EphyroColors.Track))

		InfoLine(
			stringResource(R.string.diagnosis_method),
			stringResource(
				when (stream.conversionMethod) {
					MediaConversionMethod.None -> R.string.playback_info_direct_play
					MediaConversionMethod.Remux -> R.string.playback_info_direct_stream
					MediaConversionMethod.Transcode -> R.string.playback_info_transcoding
				}
			),
		)
		if (video != null) InfoLine(
			stringResource(R.string.diagnosis_picture),
			listOfNotNull(
				MediaInfoFormat.videoCodec(video.codec),
				video.width?.let { width -> video.height?.let { height -> "$width×$height" } },
				MediaInfoFormat.dynamicRange(video),
			).joinToString(" · "),
		)
		val display = LocalView.current.display?.refreshRate
		val frameRate = latest?.frameRate ?: video?.realFrameRate
		if (frameRate != null) InfoLine(
			stringResource(R.string.diagnosis_frame_rate),
			listOfNotNull(
				number(frameRate.toDouble(), 3),
				display?.let { stringResource(R.string.diagnosis_display, number(it.toDouble(), 3)) },
			).joinToString(" · "),
		)
		latest?.videoDecoder?.let { InfoLine(stringResource(R.string.diagnosis_decoder), it) }
		if (audio != null) InfoLine(
			stringResource(R.string.diagnosis_sound),
			listOfNotNull(
				listOfNotNull(MediaInfoFormat.audioCodec(audio), MediaInfoFormat.channels(audio)).joinToString(" "),
				latest?.audioPassthrough?.let { stringResource(if (it) R.string.diagnosis_untouched else R.string.diagnosis_decoded) },
			).joinToString(" · "),
		)
	}
}

@Composable
private fun Verdict(verdict: PlayerVerdict?, transcodes: Boolean) = Row(
	horizontalArrangement = Arrangement.spacedBy(9.dp),
	verticalAlignment = Alignment.CenterVertically,
	modifier = Modifier.padding(bottom = 4.dp),
) {
	val color = when (verdict) {
		null -> EphyroColors.TextMuted
		PlayerVerdict.GOOD -> Good
		else -> Warning
	}
	Box(Modifier.size(9.dp).background(color, CircleShape))
	Text(
		text = stringResource(
			when (verdict) {
				null -> R.string.diagnosis_measuring
				PlayerVerdict.GOOD -> R.string.diagnosis_good
				PlayerVerdict.SLOW_NETWORK -> if (transcodes) R.string.diagnosis_slow_server else R.string.diagnosis_slow_network
				PlayerVerdict.SLOW_DEVICE -> R.string.diagnosis_slow_device
			}
		),
		fontSize = 17.sp,
		fontWeight = FontWeight.Medium,
		color = EphyroColors.Text,
	)
}

@Composable
private fun InfoLine(label: String, value: String) = Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
	Text(label, fontSize = 13.sp, color = EphyroColors.TextSecondary, maxLines = 1)
	Text(
		text = value,
		fontSize = 13.sp,
		fontWeight = FontWeight.Medium,
		color = EphyroColors.Text,
		textAlign = TextAlign.End,
		maxLines = 2,
		overflow = TextOverflow.Ellipsis,
		modifier = Modifier.weight(1f),
	)
}

/** The last minute from left to right, the newest value at the end. */
@Composable
private fun Curve(values: List<Float>, minScale: Float, color: Color) = Canvas(Modifier.fillMaxWidth().height(20.dp).padding(vertical = 2.dp)) {
	if (values.size < 2) return@Canvas
	val top = maxOf(minScale, values.max())
	val step = size.width / (PlayerDiagnosis.SAMPLES - 1)
	val path = Path()
	values.forEachIndexed { index, value ->
		val point = Offset(size.width - (values.lastIndex - index) * step, size.height * (1 - value / top))
		if (index == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
	}
	drawPath(path, color, style = Stroke(width = 1.5.dp.toPx(), join = StrokeJoin.Round))
}
