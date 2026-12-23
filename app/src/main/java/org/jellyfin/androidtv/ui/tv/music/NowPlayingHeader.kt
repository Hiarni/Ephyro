package org.jellyfin.androidtv.ui.tv.music

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Seekbar
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.IconButton
import org.jellyfin.androidtv.ui.base.button.IconButtonDefaults
import org.jellyfin.androidtv.ui.composable.LyricsDtoBox
import org.jellyfin.androidtv.ui.composable.RemoteImage
import org.jellyfin.androidtv.ui.composable.modifier.fadingEdges
import org.jellyfin.androidtv.ui.composable.rememberPlayerPositionInfo
import org.jellyfin.androidtv.ui.composable.rememberQueueEntry
import org.jellyfin.androidtv.ui.tv.focus.FocusAnchorHost
import org.jellyfin.androidtv.ui.tv.focus.FollowFocusOnRemoval
import org.jellyfin.androidtv.ui.tv.focus.anchorKeys
import org.jellyfin.androidtv.ui.tv.focus.focusAnchor
import org.jellyfin.androidtv.ui.tv.focus.focusAnchorHost
import org.jellyfin.androidtv.ui.tv.rows.RowPaddingStart
import org.jellyfin.androidtv.ui.tv.rows.TvColumnRow
import org.jellyfin.androidtv.util.TimeUtils
import org.jellyfin.androidtv.util.apiclient.albumPrimaryImage
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.apiclient.itemImages
import org.jellyfin.androidtv.util.apiclient.parentImages
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.playback.core.model.PlayState
import org.jellyfin.playback.core.model.PositionInfo
import org.jellyfin.playback.jellyfin.lyrics.lyrics
import org.jellyfin.playback.jellyfin.lyrics.lyricsFlow
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.playback.jellyfin.queue.baseItemFlow
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.ImageType
import org.koin.compose.koinInject
import kotlin.time.Duration
import kotlin.time.times

/** Key of the header among the rows of the page. */
const val NOW_PLAYING_HEADER = "header"

// Sizes of the old layout (fragment_audio_now_playing.xml)
private val HeaderTop = 25.dp
private val HeaderEnd = 180.dp
private val CoverSize = 250.dp
private val CoverEnd = 60.dp
private val ColumnGap = 40.dp
private val CoverShape = RoundedCornerShape(4.dp)
private const val COVER_ALPHA_WITH_LYRICS = 0.2f
private val ButtonSize = 40.dp
private val ButtonGap = 10.dp
private val TimeWidth = 58.dp

/** The bar moves less than a pixel in this time. */
private const val POLL_PLAYING_MS = 250L

/** Paused, the position only changes by seeking. */
private const val POLL_PAUSED_MS = 1_000L

@Immutable
data class NowPlayingHeaderRow(val state: NowPlayingState) : TvColumnRow {
	override val key get() = NOW_PLAYING_HEADER
}

@Stable
interface NowPlayingHeaderActions {
	fun onButton(action: NowPlayingAction)

	/** [action] null: the seek bar. */
	fun onFocused(action: NowPlayingAction?, index: Int)
}

/** Artist, track, time and buttons on the left, the cover or the lyrics on the right. */
@Composable
fun NowPlayingHeader(
	state: NowPlayingState,
	focus: FocusAnchorHost,
	actions: NowPlayingHeaderActions,
	playbackManager: PlaybackManager,
) {
	val enabled = remember(state) { state.enabled }
	val keys = remember(enabled) { enabled.anchorKeys { it } }
	// The next button of the last track goes dark while it has the focus
	focus.FollowFocusOnRemoval(keys)
	Column(
		modifier = Modifier
			.fillMaxWidth()
			.focusAnchor(NOW_PLAYING_HEADER)
			.focusProperties {
				onExit = {
					val direction = requestedFocusDirection
					if (direction == FocusDirection.Left || direction == FocusDirection.Right) cancelFocusChange()
				}
			}
			.focusAnchorHost(focus, keys)
			.focusGroup()
			.padding(top = HeaderTop, bottom = 20.dp),
	) {
		Column(modifier = Modifier.padding(start = RowPaddingStart, end = HeaderEnd)) {
			Line(state.artist, 40.sp, TextAlign.Start)
			Text(
				text = state.genres,
				fontSize = 14.sp,
				color = EphyroColors.TextSecondary,
				maxLines = 1,
				overflow = TextOverflow.Ellipsis,
				modifier = Modifier.heightIn(min = 22.dp),
			)
		}
		Row(
			verticalAlignment = Alignment.CenterVertically,
			modifier = Modifier
				.padding(start = RowPaddingStart, end = CoverEnd, top = 10.dp)
				.height(CoverSize),
		) {
			Column(
				horizontalAlignment = Alignment.CenterHorizontally,
				modifier = Modifier
					.weight(1f)
					.padding(end = ColumnGap),
			) {
				Line(state.item.name.orEmpty(), 24.sp, TextAlign.Center)
				Line(state.item.album?.let { stringResource(R.string.lbl_now_playing_album, it) }.orEmpty(), 18.sp, TextAlign.Center, 6)
				Line(stringResource(R.string.lbl_now_playing_track, state.position, state.size), 18.sp, TextAlign.Center, 6)
				NowPlayingProgress(
					playbackManager = playbackManager,
					modifier = Modifier
						.padding(top = 14.dp)
						.onFocusChanged { if (it.hasFocus) actions.onFocused(null, 0) },
				)
				Row(
					horizontalArrangement = Arrangement.spacedBy(ButtonGap),
					modifier = Modifier.padding(top = 8.dp),
				) {
					for (action in NowPlayingAction.entries) {
						val index = enabled.indexOf(action)
						NowPlayingButton(
							action = action,
							state = state,
							enabled = index >= 0,
							onClick = { actions.onButton(action) },
							modifier = Modifier
								.focusAnchor(action)
								.onFocusChanged { if (it.isFocused) actions.onFocused(action, index) },
						)
					}
				}
			}
			Box(contentAlignment = Alignment.Center, modifier = Modifier.size(CoverSize)) {
				NowPlayingCover(playbackManager)
			}
		}
	}
}

@Composable
private fun Line(text: String, size: TextUnit, align: TextAlign, top: Int = 0) = Text(
	text = text,
	fontSize = size,
	fontFamily = FontFamily.SansSerif,
	fontWeight = FontWeight.Light,
	color = EphyroColors.Text,
	textAlign = align,
	maxLines = 1,
	overflow = TextOverflow.Ellipsis,
	modifier = Modifier.padding(top = top.dp),
)

@Composable
private fun NowPlayingButton(
	action: NowPlayingAction,
	state: NowPlayingState,
	enabled: Boolean,
	onClick: () -> Unit,
	modifier: Modifier,
) {
	val active = (action == NowPlayingAction.REPEAT && state.repeat) || (action == NowPlayingAction.SHUFFLE && state.shuffle)
	val pause = action == NowPlayingAction.PLAY && state.playing
	IconButton(
		onClick = onClick,
		enabled = enabled,
		shape = CircleShape,
		colors = if (active) IconButtonDefaults.colors(contentColor = EphyroColors.Pink) else IconButtonDefaults.colors(),
		contentPadding = PaddingValues(9.dp),
		modifier = modifier
			.size(ButtonSize)
			.semantics { selected = active },
	) {
		Icon(
			imageVector = ImageVector.vectorResource(if (pause) R.drawable.ic_pause else action.icon),
			contentDescription = stringResource(if (pause) R.string.lbl_pause else action.text),
			modifier = Modifier.fillMaxSize(),
		)
	}
}

/** The position, read only while the page is shown and never while the music is stopped: that would create the player. */
@Composable
private fun rememberPosition(playbackManager: PlaybackManager): PositionInfo {
	val lifecycle = LocalLifecycleOwner.current.lifecycle
	val playState by playbackManager.state.playState.collectAsState()
	val position by produceState(PositionInfo.EMPTY, playState, lifecycle) {
		if (playState == PlayState.STOPPED || playState == PlayState.ERROR) {
			value = PositionInfo.EMPTY
			return@produceState
		}
		lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
			while (true) {
				value = playbackManager.state.positionInfo
				delay(if (playState == PlayState.PLAYING) POLL_PLAYING_MS else POLL_PAUSED_MS)
			}
		}
	}
	return position
}

@Composable
private fun NowPlayingProgress(playbackManager: PlaybackManager, modifier: Modifier) {
	val position = rememberPosition(playbackManager)
	val times = remember(position.active.inWholeSeconds, position.duration) { NowPlayingTimes.of(position.active, position.duration) }
	Row(
		verticalAlignment = Alignment.CenterVertically,
		modifier = modifier
			.fillMaxWidth()
			.widthIn(max = 460.dp),
	) {
		TimeText(times.position, TextAlign.End)
		// The bar keeps the focus while the next track starts and has no duration yet
		Seekbar(
			progress = position.active,
			buffer = position.buffer,
			duration = position.duration,
			seekForwardAmount = remember { playbackManager.options.defaultFastForwardAmount() },
			seekRewindAmount = remember { playbackManager.options.defaultRewindAmount() },
			onScrubbing = playbackManager.state::setScrubbing,
			onSeek = { if (position.duration > Duration.ZERO) playbackManager.state.seek(it) },
			modifier = Modifier
				.weight(1f)
				.padding(horizontal = 10.dp, vertical = 20.dp)
				.height(4.dp),
		)
		TimeText(times.remaining, TextAlign.Start)
	}
}

@Composable
private fun TimeText(text: String, align: TextAlign) = Text(
	text = text,
	fontSize = 16.sp,
	color = EphyroColors.Text,
	textAlign = align,
	maxLines = 1,
	// The bar keeps its place while the digits change
	modifier = Modifier.widthIn(min = TimeWidth),
)

/** Both times change in the same moment: the rest is reckoned from the whole seconds of the position. */
data class NowPlayingTimes(val position: String, val remaining: String) {
	companion object {
		fun of(active: Duration, duration: Duration): NowPlayingTimes {
			val position = active.inWholeSeconds * MILLIS
			return NowPlayingTimes(
				position = TimeUtils.formatMillis(position),
				remaining = if (duration <= Duration.ZERO) ""
				else "-" + TimeUtils.formatMillis((duration.inWholeMilliseconds - position).coerceAtLeast(0)),
			)
		}

		private const val MILLIS = 1_000L
	}
}

/** The cover of the track or its album, dark behind the lyrics if there are any. */
@Composable
private fun NowPlayingCover(playbackManager: PlaybackManager) {
	val api = koinInject<ApiClient>()
	val entry by rememberQueueEntry(playbackManager)
	val item = entry?.run { baseItemFlow.collectAsState(baseItem).value }
	val lyrics = entry?.run { lyricsFlow.collectAsState(lyrics) }?.value
	val cover = item?.itemImages[ImageType.PRIMARY] ?: item?.albumPrimaryImage ?: item?.parentImages[ImageType.PRIMARY]
	val coverAlpha = animateFloatAsState(if (lyrics == null) 1f else COVER_ALPHA_WITH_LYRICS)

	AnimatedContent(cover) { shown ->
		if (shown != null) Box(
			modifier = Modifier
				.wrapContentSize()
				.clip(CoverShape)
				.background(Color.Black)
		) {
			RemoteImage(
				url = shown.getUrl(api),
				blurHash = shown.blurHash,
				aspectRatio = shown.aspectRatio ?: 1f,
				contentScale = ContentScale.Inside,
				modifier = Modifier.graphicsLayer { alpha = coverAlpha.value },
			)
		} else if (lyrics == null) Icon(
			imageVector = ImageVector.vectorResource(R.drawable.ic_album),
			contentDescription = null,
			tint = Color.White.copy(alpha = 0.4f),
			modifier = Modifier.fillMaxSize(),
		)
	}

	if (lyrics != null) {
		val playState by playbackManager.state.playState.collectAsState()
		val position by rememberPlayerPositionInfo(playbackManager)
		LyricsDtoBox(
			lyricDto = lyrics,
			currentTimestamp = position.active,
			duration = position.duration,
			paused = playState != PlayState.PLAYING,
			fontSize = 12.sp,
			color = Color.White,
			modifier = Modifier
				.fillMaxSize()
				.fadingEdges(vertical = 50.dp)
				.padding(horizontal = 15.dp),
		)
	}
}
