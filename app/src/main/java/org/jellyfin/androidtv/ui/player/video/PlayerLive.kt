package org.jellyfin.androidtv.ui.player.video

import android.content.Context
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.livetv.LiveTvRepository
import org.jellyfin.androidtv.ui.playback.rewrite.LiveTvPlayerService
import org.jellyfin.androidtv.ui.playback.rewrite.LiveTvProgram
import org.jellyfin.androidtv.ui.tv.details.DetailServer
import org.jellyfin.androidtv.ui.tv.guide.LiveTvGuide
import org.jellyfin.androidtv.ui.tv.guide.LiveTvGuideViewModel
import org.jellyfin.androidtv.ui.tv.guide.ProgramAction
import org.jellyfin.androidtv.ui.tv.guide.programActions
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.apiclient.itemImages
import org.jellyfin.androidtv.util.getTimeFormatter
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.ImageType
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import timber.log.Timber
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID

private const val LOGO_WIDTH = 240

/** The picture of the video while the guide is open, in its upper right corner. */
val GuideVideoWidth = 231.dp
val GuideVideoHeight = 130.dp
val GuideVideoInset = 20.dp

/** "7 Kanal Sieben". */
val BaseItemDto.channelTitle: String get() = listOfNotNull(number ?: channelNumber, name).joinToString(" ")

/** The channel and what runs on it. */
fun liveTexts(context: Context, item: BaseItemDto, live: LiveTvProgram?): PlayerTexts {
	val format = { time: Instant -> context.getTimeFormatter().format(LocalDateTime.ofInstant(time, ZoneId.systemDefault())) }
	val program = live?.program
	val times = live?.start?.let { start -> live.end?.let { end -> "${format(start)} – ${format(end)}" } }
	val facts = listOfNotNull(times, program?.episodeTitle?.takeIf { it.isNotBlank() }).joinToString(" · ")
	return PlayerTexts(
		title = item.channelTitle,
		subtitle = program?.name ?: context.getString(R.string.no_program_data).takeIf { live != null },
		facts = facts,
		pageFacts = facts,
		overview = null,
		formats = emptyList(),
	)
}

/** How far the program is, and behind it with a pause what is seen of it. */
@Composable
fun LiveTimeline(service: LiveTvPlayerService?, program: LiveTvProgram?) {
	val progress by remember(service) { service?.progress ?: flowOf(null) }.collectAsState(null)
	val context = LocalContext.current
	val start = program?.start ?: return
	fun format(time: Instant) = context.getTimeFormatter().format(LocalDateTime.ofInstant(time, ZoneId.systemDefault()))

	Column {
		Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
			PlayerTimeText(format(start))
			program.end?.let { PlayerTimeText(format(it), color = EphyroColors.TextSecondary) }
		}
		Box(
			modifier = Modifier.fillMaxWidth().height(18.dp).drawBehind {
				val height = 4.dp.toPx()
				fun bar(color: Color, fraction: Float) =
					drawRoundRect(color, Offset(0f, (size.height - height) / 2), Size(size.width * fraction, height), CornerRadius(height / 2))
				bar(Color.White.copy(alpha = 0.24f), 1f)
				bar(Color.White.copy(alpha = 0.3f), progress?.liveFraction ?: 0f)
				val played = size.width * (progress?.playbackFraction ?: 0f)
				if (played > 0f) drawRoundRect(
					playerProgressBrush(played), Offset(0f, (size.height - height) / 2), Size(played, height), CornerRadius(height / 2),
				)
			},
		)
	}
}

/** All channels with what runs on them now, open at the one that plays. */
@Composable
fun LiveChannelRow(current: UUID?, onPick: (UUID) -> Unit, modifier: Modifier = Modifier) {
	val repository = koinInject<LiveTvRepository>()
	val api = koinInject<ApiClient>()
	val context = LocalContext.current
	// What is known shows at once, what runs now follows: the list may be hours old
	LaunchedEffect(repository) { repository.loadChannels() }
	val channels by repository.channels.collectAsState()
	if (channels.isEmpty()) return

	val now = remember(channels) { LocalDateTime.now() }
	val nothing = stringResource(R.string.no_program_data)
	PlayerCardRow(
		title = stringResource(R.string.player_channels),
		cards = remember(channels) {
			channels.map { channel ->
				val program = channel.currentProgram?.takeIf { it.endDate?.isAfter(now) != false }
				PlayerCard(
					key = channel.id.toString(),
					image = channel.itemImages[ImageType.PRIMARY]?.getUrl(api, maxWidth = LOGO_WIDTH),
					title = channel.channelTitle,
					caption = program?.let { listOfNotNull(it.startDate?.let(context.getTimeFormatter()::format), it.name).joinToString(" ") } ?: nothing,
					placeholder = R.drawable.ic_tv,
					onClick = { onPick(channel.id) },
					progress = program?.progress(now),
					fit = true,
				)
			}
		},
		initial = channels.indexOfFirst { it.id == current }.coerceAtLeast(0),
		focusOnOpen = true,
		modifier = modifier,
	)
}

private fun BaseItemDto.progress(now: LocalDateTime): Float? {
	val start = startDate ?: return null
	val length = Duration.between(start, endDate ?: return null).toMillis()
	return if (length <= 0) null else (Duration.between(start, now).toMillis().toFloat() / length).coerceIn(0f, 1f)
}

/** The guide over the player. Its picture goes on in the corner. */
@Composable
fun LiveGuide(onTune: (UUID) -> Unit) {
	val model = koinViewModel<LiveTvGuideViewModel>()
	val scope = rememberCoroutineScope()
	val guide = remember(model) { LiveTvGuide(model, scope, onTune, videoWidth = GuideVideoWidth + GuideVideoInset) }
	LifecycleStartEffect(model) {
		model.onResumed()
		onStopOrDispose { model.onPaused() }
	}
	guide.Content()
}

/** Plans and cancels recordings of what runs now. */
@Stable
class LiveRecording(
	private val server: DetailServer,
	private val refresh: DataRefreshService,
	private val service: LiveTvPlayerService?,
	private val scope: CoroutineScope,
	private val context: Context,
) {
	/** The program as the server has it now, with its timers. */
	var program by mutableStateOf<BaseItemDto?>(null)
		private set
	val recording get() = program?.run { timerId != null || seriesTimerId != null } == true

	private var changing = false

	/** Asks for the timers of [running]; what the channel says about it does not name them. */
	suspend fun follow(running: BaseItemDto?) {
		program = running
		if (running == null) return
		val known = attempt { server.program(running.id) } ?: return
		// Another channel may run by now
		if (program?.id == running.id) program = known
	}

	/** What can be done about [program] now. */
	fun actions(canRecord: Boolean): List<ProgramAction> {
		val program = program ?: return emptyList()
		val now = LocalDateTime.now()
		return programActions(program, program.startDate ?: now, program.endDate ?: now.plusHours(1), now, canRecord).filter { it.text != null }
	}

	fun run(action: ProgramAction) {
		val program = program ?: return
		if (changing) return
		changing = true
		scope.launch {
			val cancel = action == ProgramAction.CANCEL_RECORDING || action == ProgramAction.CANCEL_SERIES
			val done = attempt {
				when (action) {
					ProgramAction.RECORD -> server.record(program.id)
					ProgramAction.RECORD_SERIES -> server.recordSeries(program.id)
					ProgramAction.CANCEL_RECORDING -> program.timerId?.let { server.cancelTimer(it) }
					ProgramAction.CANCEL_SERIES -> program.seriesTimerId?.let { server.cancelSeriesTimer(it) }
					else -> Unit
				}
			} != null
			val message = when {
				!done -> R.string.recording_change_failed
				cancel -> R.string.msg_recording_cancelled
				else -> R.string.msg_set_to_record
			}
			Toast.makeText(context, message, Toast.LENGTH_LONG).show()
			if (done) {
				refresh.recordingChanged(program.id, cancel)
				if (this@LiveRecording.program?.id == program.id) follow(program)
				service?.refreshProgram()
			}
			changing = false
		}
	}

	private suspend fun <T : Any> attempt(request: suspend () -> T?): T? = try {
		request()
	} catch (error: CancellationException) {
		throw error
	} catch (@Suppress("TooGenericExceptionCaught") error: Exception) {
		Timber.w(error, "Unable to load or change the recording of a program")
		null
	}
}

@get:StringRes
val ProgramAction.text: Int?
	get() = when (this) {
		ProgramAction.RECORD -> R.string.lbl_record
		ProgramAction.RECORD_SERIES -> R.string.lbl_record_series
		ProgramAction.CANCEL_RECORDING -> R.string.lbl_cancel_recording
		ProgramAction.CANCEL_SERIES -> R.string.lbl_cancel_series
		else -> null
	}
