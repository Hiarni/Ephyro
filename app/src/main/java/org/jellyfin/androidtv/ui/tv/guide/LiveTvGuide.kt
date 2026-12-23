package org.jellyfin.androidtv.ui.tv.guide

import android.content.Context
import android.view.KeyEvent
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.time.LocalDateTime
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.ui.base.CircularProgressIndicator
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.IconButton
import org.jellyfin.androidtv.ui.browsing.composable.inforow.BaseItemInfoRow
import org.jellyfin.androidtv.ui.composable.RemoteImage
import org.jellyfin.androidtv.ui.navigation.ProvideRouter
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.composable.SettingsDialog
import org.jellyfin.androidtv.ui.settings.composable.SettingsRouterContent
import org.jellyfin.androidtv.ui.settings.routes
import org.jellyfin.androidtv.ui.tv.details.ConfirmDialog
import org.jellyfin.androidtv.ui.tv.details.RecordingOptions
import org.jellyfin.androidtv.ui.tv.details.RecordingOptionsDialog
import org.jellyfin.androidtv.ui.tv.header.TvHeaderBar
import org.jellyfin.androidtv.util.ImageHelper
import org.jellyfin.androidtv.util.Utils
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.SeriesTimerInfoDto
import org.koin.compose.koinInject

/** Leaves room for six whole rows at the normal size of the interface. */
private val HeaderHeight = 160.dp
private val HeaderInset = 20.dp
private val ImageWidth = 150.dp
/** The parts of the info row fill any height they get. */
private val InfoHeight = 18.dp
private val StatusHeight = 20.dp
private const val SUMMARY_LINES = 4
private const val SUMMARY_LINES_WITH_VIDEO = 2

/** What lies over the guide. */
private sealed interface GuideOverlay {
	/** The program it is about. */
	val programId: UUID?

	data class Program(val selection: GuideSelection) : GuideOverlay {
		override val programId get() = selection.program?.id
	}

	data class CancelSeries(override val programId: UUID, val timer: String) : GuideOverlay
	data class SeriesOptions(val program: BaseItemDto, val timer: SeriesTimerInfoDto) : GuideOverlay {
		override val programId get() = program.id
	}

	data object Days : GuideOverlay {
		override val programId get() = null
	}
}

/**
 * The guide of live TV: a page of its own, or with [videoWidth] over the video player, which shows its picture smaller in the upper
 * right corner then.
 */
@Stable
@Suppress("TooManyFunctions")
class LiveTvGuide(
	private val model: LiveTvGuideViewModel,
	private val scope: CoroutineScope,
	private val tune: (UUID) -> Unit,
	private val videoWidth: Dp? = null,
) {
	private var overlay by mutableStateOf<GuideOverlay?>(null)
	private var showFilters by mutableStateOf(false)
	private var showOptions by mutableStateOf(false)

	private val actions = object : GuideActions {
		override fun onClick() {
			val selection = model.selected()
			if (model.cursor.onChannel) model.state.value.rows.getOrNull(model.cursor.row)?.let { tune(it.channel.id) }
			else if (selection != null) if (model.isRunning(selection)) tune(selection.channel.id) else overlay = GuideOverlay.Program(selection)
		}

		override fun onLongClick() {
			if (model.cursor.onChannel) model.state.value.rows.getOrNull(model.cursor.row)?.let { model.toggleFavorite(it.channel.id) }
			else model.selected()?.let { overlay = GuideOverlay.Program(it) }
		}

		override fun onMenu() {
			showFilters = true
		}

		override fun onPlay() {
			model.state.value.rows.getOrNull(model.cursor.row)?.let { tune(it.channel.id) }
		}
	}

	fun closeWindows() {
		overlay = null
	}

	private suspend fun follow(context: Context) = model.events.collect { event ->
		when (event) {
			is GuideEvent.Message -> Toast.makeText(context, event.text, Toast.LENGTH_LONG).show()
			// The user may have opened another window meanwhile
			is GuideEvent.Done -> if (overlay?.programId == event.program) overlay = null
		}
	}

	@Composable
	fun Content() {
		val context = LocalContext.current
		val lifecycle = LocalLifecycleOwner.current
		LaunchedEffect(lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { follow(context) } }

		val state by model.state.collectAsState()
		val grid = remember { FocusRequester() }
		val buttons = remember { FocusRequester() }
		val bar = remember { FocusRequester() }

		LifecycleResumeEffect(Unit) {
			runCatching { grid.requestFocus() }
			onPauseOrDispose { }
		}
		LaunchedEffect(Unit) { runCatching { grid.requestFocus() } }

		Column(modifier = Modifier.fillMaxSize().onKeyEvent { onMenuKey(it) || onPlayKey(it) }) {
			Box(modifier = Modifier.fillMaxWidth().height(HeaderHeight)) {
				Details()
				GuideButtons(
					ahead = state.ahead,
					modifier = Modifier.align(Alignment.BottomEnd).padding(end = videoWidth ?: 20.dp),
					focus = buttons,
					up = if (videoWidth == null) bar else FocusRequester.Default,
					down = grid,
				)
				if (videoWidth == null) TvHeaderBar(
					modifier = Modifier.align(Alignment.TopEnd).padding(top = HeaderInset, end = 40.dp),
					focusRequester = bar,
					downFocus = buttons,
				)
			}
			Box(modifier = Modifier.weight(1f)) {
				GuideGrid(
					state = state,
					model = model,
					actions = actions,
					modifier = Modifier.fillMaxSize(),
					gridModifier = Modifier.focusRequester(grid).focusProperties { up = buttons },
				)
				Notice(state, Modifier.align(Alignment.Center))
			}
			StatusLine(state)
		}

		Overlays(grid)
		Settings(Routes.LIVETV_GUIDE_FILTERS, showFilters) { showFilters = false }
		Settings(Routes.LIVETV_GUIDE_OPTIONS, showOptions) { showOptions = false }
	}

	/** MENU also counts on the buttons; the guide itself takes it first. */
	private fun onMenuKey(event: androidx.compose.ui.input.key.KeyEvent): Boolean {
		val menu = event.nativeKeyEvent.keyCode == KeyEvent.KEYCODE_MENU
		if (menu && event.nativeKeyEvent.action == KeyEvent.ACTION_UP) actions.onMenu()
		return menu
	}

	/** PLAY on the buttons shows the selected channel; the guide itself takes it first. */
	private fun onPlayKey(event: androidx.compose.ui.input.key.KeyEvent): Boolean {
		val key = event.nativeKeyEvent
		val play = key.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY || key.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
		if (play && key.action == KeyEvent.ACTION_DOWN && key.repeatCount == 0) actions.onPlay()
		return play
	}

	@Composable
	private fun Settings(route: String, visible: Boolean, close: () -> Unit) = ProvideRouter(routes, route) {
		SettingsDialog(
			visible = visible,
			onDismissRequest = {
				close()
				model.onOptionsClosed()
			},
		) { SettingsRouterContent() }
	}

	/** What is selected: picture, title, when and where, and what it is about. */
	@Composable
	private fun Details() {
		val selection by model.details.collectAsState()
		val shown = selection ?: return
		val imageHelper = koinInject<ImageHelper>()
		val context = LocalContext.current
		val program = shown.program
		Row(horizontalArrangement = Arrangement.spacedBy(20.dp), modifier = Modifier.padding(start = HeaderInset, top = HeaderInset)) {
			Box(contentAlignment = Alignment.Center, modifier = Modifier.width(ImageWidth).height(HeaderHeight - HeaderInset * 2)) {
				val image = remember(shown) {
					imageHelper.getPrimaryImageUrl(program ?: shown.channel, null, ImageHelper.MAX_PRIMARY_IMAGE_HEIGHT)
						?: imageHelper.getPrimaryImageUrl(shown.channel, null, ImageHelper.MAX_PRIMARY_IMAGE_HEIGHT)
				}
				RemoteImage(url = image, modifier = Modifier.clip(RoundedCornerShape(6.dp)))
			}
			// The clock and the buttons are to the right
			Column(modifier = Modifier.padding(end = videoWidth?.plus(20.dp) ?: 230.dp)) {
				Text(
					text = program?.name ?: stringResource(R.string.no_program_data),
					fontSize = 25.sp,
					fontWeight = FontWeight.Light,
					color = EphyroColors.Text,
					maxLines = 1,
					overflow = TextOverflow.Ellipsis,
				)
				Box(contentAlignment = Alignment.CenterStart, modifier = Modifier.padding(top = 2.dp, bottom = 6.dp).height(InfoHeight)) {
					if (program != null) BaseItemInfoRow(program.copy(channelName = shown.channel.name), null, includeRuntime = false)
					else Text("${shown.channel.name.orEmpty()} - ${shown.time(context, LocalDateTime.now())}", fontSize = 14.sp, color = EphyroColors.TextSecondary)
				}
				Text(
					text = program?.overview.orEmpty(),
					fontSize = 15.sp,
					lineHeight = 20.sp,
					color = EphyroColors.TextSecondary,
					maxLines = if (videoWidth == null) SUMMARY_LINES else SUMMARY_LINES_WITH_VIDEO,
					overflow = TextOverflow.Ellipsis,
				)
			}
		}
	}

	@Composable
	private fun GuideButtons(ahead: Boolean, modifier: Modifier, focus: FocusRequester, up: FocusRequester, down: FocusRequester) {
		val first = remember { FocusRequester() }
		val directions = Modifier.focusProperties {
			this.up = up
			this.down = down
		}
		Row(
			horizontalArrangement = Arrangement.spacedBy(10.dp),
			modifier = modifier
				.padding(end = 20.dp, bottom = 6.dp)
				.focusRequester(focus)
				.focusProperties { onEnter = { runCatching { first.requestFocus() } } }
				.focusGroup(),
		) {
			if (ahead) GuideButton(R.drawable.ic_time, R.string.lbl_guide_now, directions.focusRequester(first)) {
				// The button goes away with this
				runCatching { down.requestFocus() }
				model.reset()
			}
			GuideButton(R.drawable.ic_calendar, R.string.lbl_select_date, if (ahead) directions else directions.focusRequester(first)) {
				overlay = GuideOverlay.Days
			}
			GuideButton(R.drawable.ic_filter, R.string.lbl_filters, directions) { showFilters = true }
			GuideButton(R.drawable.ic_settings, R.string.lbl_other_options, directions) { showOptions = true }
		}
	}

	@Composable
	private fun GuideButton(@DrawableRes icon: Int, @StringRes text: Int, modifier: Modifier, onClick: () -> Unit) = IconButton(
		onClick = onClick,
		shape = CircleShape,
		contentPadding = PaddingValues(7.dp),
		modifier = modifier.size(32.dp),
	) { Icon(ImageVector.vectorResource(icon), stringResource(text), Modifier.fillMaxSize()) }

	/** While the guide loads, or why it is empty. */
	@Composable
	private fun Notice(state: GuideState, modifier: Modifier) {
		if (state.rows.isNotEmpty()) return
		val text = when (state.status) {
			GuideStatus.LOADING -> R.string.lbl_loading_elipses
			GuideStatus.EMPTY -> R.string.lbl_no_items
			GuideStatus.UNREACHABLE -> R.string.server_connection_failed
			GuideStatus.READY -> return
		}
		Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp), modifier = modifier) {
			Text(text = stringResource(text), fontSize = 18.sp, color = EphyroColors.TextSecondary, textAlign = TextAlign.Center)
			if (state.status == GuideStatus.LOADING) CircularProgressIndicator(Modifier.size(32.dp))
		}
	}

	@Composable
	private fun StatusLine(state: GuideState) = Row(
		verticalAlignment = Alignment.CenterVertically,
		horizontalArrangement = Arrangement.SpaceBetween,
		modifier = Modifier.fillMaxWidth().height(StatusHeight).padding(horizontal = HeaderInset),
	) {
		val filtered = state.options.filters.any()
		val context = LocalContext.current
		Text(
			text = if (state.channels > 0) stringResource(R.string.lbl_tv_channel_status, state.rows.size, state.channels) else "",
			fontSize = 12.sp,
			color = EphyroColors.TextMuted,
		)
		Text(
			text = remember(state.options) { state.options.filters.getStatusText(context, state.options.hours) },
			fontSize = 12.sp,
			fontWeight = FontWeight.Medium,
			color = if (filtered) EphyroColors.Text else EphyroColors.TextMuted,
		)
	}

	@Composable
	private fun Overlays(grid: FocusRequester) {
		val question by model.question.collectAsState()
		val close = { overlay = null }
		question?.let {
			val hours = model.state.value.window.hours
			ConfirmDialog(
				title = stringResource(R.string.lbl_load_guide_data),
				message = stringResource(if (it == GuideQuestion.NEXT) R.string.msg_live_tv_next else R.string.msg_live_tv_prev, hours),
				confirm = stringResource(R.string.lbl_yes),
				dismiss = stringResource(R.string.lbl_no),
				onConfirm = { model.answer(true) },
				onClose = { model.answer(false) },
				harmless = true,
			)
		}
		when (val open = overlay) {
			null -> Unit
			GuideOverlay.Days -> DayDialog(
				onPick = { day ->
					model.pickDay(day)
					runCatching { grid.requestFocus() }
				},
				onClose = close,
			)
			is GuideOverlay.Program -> ProgramOverlay(open.selection, close)
			is GuideOverlay.CancelSeries -> ConfirmDialog(
				title = stringResource(R.string.lbl_cancel_series),
				message = stringResource(R.string.msg_cancel_entire_series),
				confirm = stringResource(R.string.lbl_yes),
				dismiss = stringResource(R.string.lbl_no),
				onConfirm = { model.cancelSeries(open.programId, open.timer) },
				onClose = close,
			)
			is GuideOverlay.SeriesOptions -> RecordingOptionsDialog(
				program = open.program,
				options = remember(open) { RecordingOptions.of(open.timer) },
				onSave = { model.saveSeriesTimer(open.program.id, it.applyTo(open.timer)) },
				onClose = close,
			)
		}
	}

	@Composable
	private fun ProgramOverlay(opened: GuideSelection, close: () -> Unit) {
		val details by model.details.collectAsState()
		// The header asks the server for all of it, a moment later
		val shown = details?.takeIf { it.channel.id == opened.channel.id && it.program?.id == opened.program?.id } ?: opened
		val canRecord = Utils.canManageRecordings(koinInject<UserRepository>().currentUser.collectAsState().value)
		ProgramDialog(shown, canRecord, onClose = close, onAction = { action -> onProgramAction(action, shown) })
	}

	private fun onProgramAction(action: ProgramAction, selection: GuideSelection) {
		val channel = selection.channel.id
		val program = selection.program
		when (action) {
			ProgramAction.TUNE -> {
				overlay = null
				tune(channel)
			}
			ProgramAction.FAVORITE -> model.toggleFavorite(channel)
			ProgramAction.RECORD -> program?.let { model.record(it.id) }
			ProgramAction.RECORD_SERIES -> program?.let { model.recordSeries(it.id) }
			ProgramAction.CANCEL_RECORDING -> program?.timerId?.let { model.cancelRecording(program.id, it) }
			ProgramAction.CANCEL_SERIES -> program?.seriesTimerId?.let { overlay = GuideOverlay.CancelSeries(program.id, it) }
			ProgramAction.SERIES_SETTINGS -> program?.seriesTimerId?.let { timer ->
				scope.launch {
					val options = model.seriesTimer(timer) ?: return@launch
					// Closed meanwhile, or that of another program is open
					if (overlay is GuideOverlay.Program && overlay?.programId == program.id) overlay = GuideOverlay.SeriesOptions(program, options)
				}
			}
		}
	}
}
