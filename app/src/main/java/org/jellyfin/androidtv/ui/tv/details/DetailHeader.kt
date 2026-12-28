package org.jellyfin.androidtv.ui.tv.details

import android.content.Context
import android.view.KeyEvent
import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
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
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.browsing.composable.inforow.BaseItemInfoRow
import org.jellyfin.androidtv.ui.composable.RemoteImage
import org.jellyfin.androidtv.ui.tv.focus.FocusAnchorHost
import org.jellyfin.androidtv.ui.tv.focus.FollowFocusOnRemoval
import org.jellyfin.androidtv.ui.tv.focus.anchorKeys
import org.jellyfin.androidtv.ui.tv.focus.focusAnchor
import org.jellyfin.androidtv.ui.tv.focus.focusAnchorHost
import org.jellyfin.androidtv.ui.tv.header.paddedTextStyle
import org.jellyfin.androidtv.ui.tv.menu.TvMenuAnchor
import org.jellyfin.androidtv.ui.tv.menu.TvMenuAnchorSource
import org.jellyfin.androidtv.ui.tv.rows.RowPaddingStart
import org.jellyfin.androidtv.ui.tv.rows.TvColumnRow
import org.jellyfin.androidtv.util.TimeUtils
import org.jellyfin.androidtv.util.getTimeFormatter
import java.time.LocalDateTime
import java.util.EnumMap

/** Key of the header among the rows of the page. */
const val DETAIL_HEADER = "header"

// Sizes of the old layout (view_row_details.xml)
private const val TEXT_WIDTH = 0.54f
private val HeaderTop = 60.dp
private val HeaderBottom = 8.dp
private val LogoWidth = 380.dp
private val LogoHeight = 96.dp
// In line with the clock above it
private val PosterEnd = 48.dp
private val PosterGap = 20.dp
private val PosterWidth = 170.dp
private val ButtonWidth = 96.dp
private val PillWidth = 70.dp
private val PillHeight = 40.dp
private val LabelPull = 14.dp
private const val BUTTON_FADE_MS = 200
private const val ENDS_UPDATE_MS = 15_000L

/** The header as the first row of the page. */
@Immutable
data class DetailHeaderRow(
	val state: DetailState,
	val buttons: DetailButtons,
	val summary: AnnotatedString,
	/** Replaces the title; null shows the title and the poster. */
	val logo: String?,
	val poster: DetailPoster?,
	/** The clock settings allow it. */
	val showEnd: Boolean,
	/** The summary could spoil the episode: a hint stands in its place, OK shows the text. */
	val summaryHidden: Boolean = false,
	/** Of a playlist. */
	val watched: Int? = null,
) : TvColumnRow {
	override val key get() = DETAIL_HEADER
}

@Immutable
data class DetailPoster(
	val url: String?,
	val height: Int,
	/** Shown without a picture. */
	@DrawableRes val placeholder: Int? = null,
)

/** Where the buttons are, for the menus that open below them. */
@Stable
class DetailAnchors {
	private val placed = EnumMap<DetailAction, LayoutCoordinates>(DetailAction::class.java)

	/** Lower edge of the bar with home button and clock on the screen: a clock with a date reaches further down. */
	val barBottom = mutableIntStateOf(0)

	fun place(action: DetailAction, coordinates: LayoutCoordinates) {
		placed[action] = coordinates
	}

	/** Where [action] is, or the button of the menu it was picked from. */
	fun of(action: DetailAction) = TvMenuAnchorSource {
		(attached(action) ?: attached(DetailAction.MORE))?.boundsInWindow()
			?.let { TvMenuAnchor(it.left, it.top, it.right, it.bottom, zoom = 1f) }
	}

	private fun attached(action: DetailAction) = placed[action]?.takeIf { it.isAttached }
}

@Stable
interface DetailHeaderActions {
	fun onButton(action: DetailAction)
	fun onSummary()

	/** PLAY on the remote; [takesPlay] says whether there is something to play. */
	fun onPlay()
	val takesPlay: Boolean

	/** [action] null: the summary. */
	fun onFocused(action: DetailAction?, index: Int)
}

@Composable
fun DetailHeader(
	row: DetailHeaderRow,
	focus: FocusAnchorHost,
	anchors: DetailAnchors,
	actions: DetailHeaderActions,
	/** Where down leads; null: to what is nearest. */
	below: FocusRequester? = null,
) {
	val buttons = row.buttons.shown
	val keys = remember(buttons) { buttons.anchorKeys { it.action } }
	focus.FollowFocusOnRemoval(keys)
	Box(
		modifier = Modifier
			.fillMaxWidth()
			.playKeys(actions)
			.focusAnchor(DETAIL_HEADER)
			// Past the last button the search would go on to a card further right in the rows below
			.focusProperties {
				onExit = {
					val direction = requestedFocusDirection
					if (direction == FocusDirection.Left || direction == FocusDirection.Right) cancelFocusChange()
					// With a tab right below a button the search went past the tabs to the episodes
					else if (direction == FocusDirection.Down) below?.requestFocus()
				}
			}
			.focusAnchorHost(focus, keys)
			.focusGroup()
			.padding(top = HeaderTop, bottom = HeaderBottom),
	) {
		Column(modifier = Modifier.padding(start = RowPaddingStart)) {
			Column(modifier = Modifier.fillMaxWidth(TEXT_WIDTH)) {
				DetailTitle(row)
				DetailFacts(row)
				if (row.summary.isNotEmpty()) DetailSummary(row, actions)
			}
			Row(modifier = Modifier.padding(top = 18.dp)) {
				buttons.forEachIndexed { index, button ->
					// A button that goes takes only its own focus with it
					key(button.action) {
						DetailButtonView(
							button = button,
							onClick = { actions.onButton(button.action) },
							modifier = Modifier
								.focusAnchor(button.action)
								.onFocusChanged { if (it.isFocused) actions.onFocused(button.action, index) }
								.onGloballyPositioned { anchors.place(button.action, it) },
						)
					}
				}
			}
		}
		row.poster?.let { poster ->
			Box(
				contentAlignment = Alignment.TopEnd,
				modifier = Modifier
					.align(Alignment.TopEnd)
					.offset { IntOffset(0, (anchors.barBottom.intValue + PosterGap.roundToPx() - HeaderTop.roundToPx()).coerceAtLeast(0)) }
					.padding(end = PosterEnd)
					.width(PosterWidth),
			) {
				RemoteImage(
					url = poster.url,
					placeholder = poster.placeholder?.let { rememberVectorPainter(ImageVector.vectorResource(it)) },
					modifier = Modifier
						.widthIn(max = PosterWidth)
						.heightIn(max = poster.height.dp)
						.clip(RoundedCornerShape(4.dp)),
				)
			}
		}
	}
}

/** PLAY starts the title from anywhere on [this] that has no other use for it. */
fun Modifier.playKeys(actions: DetailHeaderActions): Modifier = onKeyEvent { event ->
	val native = event.nativeKeyEvent
	val isPlay = native.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY || native.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
	if (!isPlay || !actions.takesPlay) return@onKeyEvent false
	if (native.action == KeyEvent.ACTION_UP) actions.onPlay()
	true
}

/** The name of a page without a logo. */
@Composable
fun DetailTitleText(text: String, modifier: Modifier = Modifier) = Text(
	text = text,
	fontSize = 32.sp,
	fontFamily = FontFamily.SansSerif,
	fontWeight = FontWeight.Medium,
	color = EphyroColors.Text,
	maxLines = 2,
	overflow = TextOverflow.Ellipsis,
	style = paddedTextStyle(),
	modifier = modifier,
)

@Composable
private fun DetailTitle(row: DetailHeaderRow) {
	val item = row.state.title
	if (row.logo == null) {
		DetailTitleText(item.name.orEmpty())
		return
	}
	// The place is kept free, so nothing below moves when the logo arrives
	Box(contentAlignment = Alignment.BottomStart, modifier = Modifier.height(LogoHeight)) {
		RemoteImage(
			url = row.logo,
			modifier = Modifier
				.widthIn(max = LogoWidth)
				.heightIn(max = LogoHeight),
		)
	}
	// The logo names the series, not the episode or season
	if (row.state.isLogoOfParent) {
		Text(
			text = item.name.orEmpty(),
			fontSize = 22.sp,
			fontFamily = FontFamily.SansSerif,
			fontWeight = FontWeight.Medium,
			color = EphyroColors.Text,
			maxLines = 2,
			overflow = TextOverflow.Ellipsis,
			style = paddedTextStyle(),
			modifier = Modifier.padding(top = 10.dp),
		)
	}
}

@Composable
private fun DetailFacts(row: DetailHeaderRow) {
	val state = row.state
	Box(
		contentAlignment = Alignment.CenterStart,
		modifier = Modifier
			.padding(top = 10.dp)
			.heightIn(min = 20.dp),
	) {
		BaseItemInfoRow(item = state.item, mediaSource = state.mediaSource, includeRuntime = true)
	}
	if (state.genres.isNotEmpty()) DetailLine(state.genres.joinToString(" · "), top = 8)
	val facts = facts(row)
	if (facts.isNotEmpty()) DetailLine(facts, top = 2)
}

@Composable
private fun DetailLine(text: String, top: Int) = Text(
	text = text,
	fontSize = 14.sp,
	fontFamily = FontFamily.SansSerif,
	color = EphyroColors.TextSecondary,
	maxLines = 1,
	overflow = TextOverflow.Ellipsis,
	style = paddedTextStyle(),
	modifier = Modifier.padding(top = top.dp),
)

/** "Directed by … · Ends 16:55", with the end moving along while the page is open. */
@Composable
private fun facts(row: DetailHeaderRow): String {
	val context = LocalContext.current
	val lifecycle = LocalLifecycleOwner.current.lifecycle
	val end by produceState(endText(context, row), row, lifecycle) {
		lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
			while (true) {
				value = endText(context, row)
				delay(ENDS_UPDATE_MS)
			}
		}
	}
	val state = row.state
	return listOfNotNull(
		row.watched?.let { stringResource(R.string.list_watched, it) },
		state.seasons?.let { context.resources.getQuantityString(R.plurals.season_count, it, it) },
		state.director?.let { "${stringResource(R.string.lbl_directed_by)} $it" },
		end,
	).joinToString(" · ")
}

private fun endText(context: Context, row: DetailHeaderRow): String? {
	if (!row.showEnd) return null
	val end = row.state.endsAt(LocalDateTime.now()) ?: return null
	return "${context.getString(R.string.lbl_ends)} ${context.getTimeFormatter().format(end)}"
}

/** Only a text that does not fit can have the focus: OK shows all of it. */
@Composable
private fun DetailSummary(row: DetailHeaderRow, actions: DetailHeaderActions) {
	var ellipsized by remember(row.summary) { mutableStateOf(false) }
	val interactionSource = remember { MutableInteractionSource() }
	val focused by interactionSource.collectIsFocusedAsState()
	Box(
		modifier = Modifier
			.padding(top = 14.dp)
			.onFocusChanged { if (it.isFocused) actions.onFocused(null, 0) }
			.clickable(interactionSource, indication = null, enabled = ellipsized || row.summaryHidden, onClick = actions::onSummary)
			.background(if (focused) EphyroColors.SurfaceHigh else Color.Transparent, RoundedCornerShape(4.dp)),
	) {
		Text(
			text = if (row.summaryHidden) AnnotatedString(stringResource(R.string.summary_hidden)) else row.summary,
			fontSize = 15.sp,
			lineHeight = 20.sp,
			fontFamily = FontFamily.SansSerif,
			color = if (row.summaryHidden) EphyroColors.TextSecondary else EphyroColors.Text,
			maxLines = row.state.summaryLines,
			overflow = TextOverflow.Ellipsis,
			onTextLayout = { ellipsized = it.hasVisualOverflow },
		)
	}
}

/** A pill with an icon and the text below it; the resume button has its text inside. */
@Composable
private fun DetailButtonView(button: DetailButton, onClick: () -> Unit, modifier: Modifier) {
	val interactionSource = remember { MutableInteractionSource() }
	val focused by interactionSource.collectIsFocusedAsState()
	val pressed by interactionSource.collectIsPressedAsState()
	val lit = focused || pressed
	val container by animateColorAsState(
		if (lit) JellyfinTheme.colorScheme.buttonFocused else JellyfinTheme.colorScheme.button,
		tween(BUTTON_FADE_MS),
	)
	val content by animateColorAsState(
		when {
			button.active -> EphyroColors.Pink
			lit -> JellyfinTheme.colorScheme.onButtonFocused
			else -> JellyfinTheme.colorScheme.onButton
		},
		tween(BUTTON_FADE_MS),
	)
	val wide = button.action == DetailAction.RESUME
	val label = button.resume?.let { resumeText(it) } ?: stringResource(button.text)
	Column(
		horizontalAlignment = Alignment.CenterHorizontally,
		modifier = modifier
			.clickable(interactionSource, indication = null, role = Role.Button, onClick = onClick)
			.semantics { selected = button.active }
			.then(if (wide) Modifier else Modifier.width(ButtonWidth)),
	) {
		Row(
			verticalAlignment = Alignment.CenterVertically,
			modifier = Modifier
				.height(PillHeight)
				.background(container, CircleShape),
		) {
			Box(contentAlignment = Alignment.Center, modifier = Modifier.size(PillWidth, PillHeight)) {
				Icon(
					imageVector = ImageVector.vectorResource(button.action.icon),
					contentDescription = null,
					tint = content,
					modifier = Modifier
						.size(PillWidth, PillHeight)
						.padding(button.action.iconPadding.dp),
				)
			}
			if (wide) Text(
				text = label,
				fontSize = 16.sp,
				fontFamily = FontFamily.SansSerif,
				color = content,
				maxLines = 1,
				style = paddedTextStyle(),
				modifier = Modifier
					.pullStart()
					.padding(end = 22.dp),
			)
		}
		if (!wide) Text(
			text = label,
			fontSize = 12.sp,
			fontFamily = FontFamily.SansSerif,
			color = EphyroColors.Text.copy(alpha = 0.7f),
			textAlign = TextAlign.Center,
			maxLines = 2,
			overflow = TextOverflow.Ellipsis,
			style = paddedTextStyle().copy(hyphens = Hyphens.Auto),
			modifier = Modifier.padding(top = 2.dp, start = 5.dp, end = 5.dp),
		)
	}
}

/** The text moves into the empty room beside the icon. */
private fun Modifier.pullStart() = layout { measurable, constraints ->
	val pull = LabelPull.roundToPx()
	val placeable = measurable.measure(constraints)
	layout(placeable.width - pull, placeable.height) { placeable.place(-pull, 0) }
}

@Composable
private fun resumeText(label: ResumeLabel): String = when (label) {
	is ResumeLabel.Episode ->
		if (label.minutesLeft == null) stringResource(R.string.series_continue_episode, label.season, label.episode)
		else stringResource(R.string.series_continue_minutes_left, label.season, label.episode, label.minutesLeft)

	is ResumeLabel.Title -> stringResource(R.string.list_continue_title, label.number, label.total)
	ResumeLabel.NextUp -> stringResource(R.string.lbl_play_next_up)
	is ResumeLabel.Position -> stringResource(R.string.lbl_resume_from, TimeUtils.formatMillis(label.position.inWholeMilliseconds))
}
