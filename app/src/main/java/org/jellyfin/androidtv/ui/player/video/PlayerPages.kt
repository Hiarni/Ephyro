package org.jellyfin.androidtv.ui.player.video

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.ButtonBase
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import org.jellyfin.androidtv.ui.base.focus.FocusFrameLook
import org.jellyfin.androidtv.ui.base.focus.FocusFrameSettings
import org.jellyfin.androidtv.ui.base.focus.drawFocusFrame
import org.jellyfin.androidtv.ui.card.MediaInfoFormat
import org.jellyfin.androidtv.ui.composable.RemoteImage
import org.jellyfin.androidtv.util.sdk.getSeasonEpisodeName
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.extensions.ticks
import org.koin.compose.koinInject
import java.text.NumberFormat

/** What the controls say about the video, put together once for each item. */
data class PlayerTexts(
	/** The name of the film or series, in place of the logo. */
	val title: String,
	/** "S1:E2 — Name" of an episode. */
	val subtitle: String?,
	/** "2024 · 1 Std. 52 Min." */
	val facts: String,
	/** [facts] with genre and rating. */
	val pageFacts: String,
	val overview: AnnotatedString?,
	/** "4K", "Dolby Vision", "Dolby Digital Plus 5.1". */
	val formats: List<String>,
)

fun playerTexts(context: Context, item: BaseItemDto, source: MediaSourceInfo?, overview: AnnotatedString?): PlayerTexts {
	val isEpisode = item.type == BaseItemKind.EPISODE
	val runtime = item.runTimeTicks?.ticks?.inWholeMinutes?.toInt()?.takeIf { it > 0 }?.let { minutes ->
		if (minutes >= MINUTES_PER_HOUR) context.getString(R.string.hero_runtime_hours, minutes / MINUTES_PER_HOUR, minutes % MINUTES_PER_HOUR)
		else context.getString(R.string.hero_runtime_minutes, minutes)
	}
	val year = (item.productionYear ?: item.premiereDate?.year)?.toString()
	val rating = item.communityRating?.let { "★ " + NumberFormat.getInstance().apply { maximumFractionDigits = 1 }.format(it) }
	val streams = source?.mediaStreams.orEmpty()
	val video = streams.firstOrNull { it.type == MediaStreamType.VIDEO }
	val audio = streams.firstOrNull { it.type == MediaStreamType.AUDIO && it.index == source?.defaultAudioStreamIndex }
		?: streams.firstOrNull { it.type == MediaStreamType.AUDIO }

	return PlayerTexts(
		title = (if (isEpisode) item.seriesName else null) ?: item.name.orEmpty(),
		subtitle = if (!isEpisode) null else listOf(item.getSeasonEpisodeName(context), item.name.orEmpty())
			.filter { it.isNotBlank() }.joinToString(" — "),
		facts = listOfNotNull(year, runtime).joinToString(" · "),
		pageFacts = listOfNotNull(year, item.genres?.firstOrNull(), item.officialRating, rating, runtime).joinToString(" · "),
		overview = overview?.takeIf { it.isNotBlank() },
		formats = listOfNotNull(
			video?.let { MediaInfoFormat.resolutionLabel(it.width, it.height) },
			video?.let { MediaInfoFormat.dynamicRange(it) }?.takeIf { it != "SDR" },
			video?.let { MediaInfoFormat.videoCodec(it.codec) },
			audio?.let { listOfNotNull(MediaInfoFormat.audioCodec(it), MediaInfoFormat.channels(it)).joinToString(" ") }?.takeIf { it.isNotBlank() },
		),
	)
}

private const val MINUTES_PER_HOUR = 60

/** The logo or name of the video and a line of facts below it. */
@Composable
@Suppress("LongParameterList")
fun PlayerTitle(
	texts: PlayerTexts,
	logo: String?,
	facts: String,
	large: Boolean,
	modifier: Modifier = Modifier,
) = Column(verticalArrangement = Arrangement.spacedBy(if (large) 8.dp else 4.dp), modifier = modifier) {
	if (logo != null) RemoteImage(
		url = logo,
		modifier = Modifier
			.widthIn(max = if (large) 340.dp else 220.dp)
			.heightIn(max = if (large) 76.dp else 44.dp),
	) else PlayerText(texts.title, if (large) 32 else 20, FontWeight.Medium)
	if (texts.subtitle != null) PlayerText(texts.subtitle, if (large) 20 else 16)
	if (facts.isNotEmpty()) PlayerText(facts, 14, color = EphyroColors.TextSecondary)
}

@Composable
fun PlayerText(
	text: String,
	size: Int,
	weight: FontWeight = FontWeight.Normal,
	color: Color = EphyroColors.Text,
	maxLines: Int = 1,
	modifier: Modifier = Modifier,
) = PlayerText(AnnotatedString(text), size, weight, color, maxLines, modifier)

@Composable
fun PlayerText(
	text: AnnotatedString,
	size: Int,
	weight: FontWeight = FontWeight.Normal,
	color: Color = EphyroColors.Text,
	maxLines: Int = 1,
	modifier: Modifier = Modifier,
) = Text(
	text = text,
	fontSize = size.sp,
	lineHeight = (size * LINE_HEIGHT).sp,
	fontWeight = weight,
	color = color,
	maxLines = maxLines,
	overflow = TextOverflow.Ellipsis,
	modifier = modifier,
)

private const val LINE_HEIGHT = 1.35f

/** The formats of the file as small marks. */
@Composable
fun FormatMarks(formats: List<String>, modifier: Modifier = Modifier) = Row(
	horizontalArrangement = Arrangement.spacedBy(8.dp),
	modifier = modifier,
) {
	for (format in formats) Text(
		text = format,
		fontSize = 12.sp,
		color = EphyroColors.Text,
		maxLines = 1,
		modifier = Modifier
			.background(Color.White.copy(alpha = 0.14f), RoundedCornerShape(4.dp))
			.padding(horizontal = 8.dp, vertical = 3.dp),
	)
}

/** A card of a row in the player: a picture with a name and a small line. */
data class PlayerCard(
	val key: String,
	val image: String?,
	val title: String,
	val caption: String,
	@param:DrawableRes val placeholder: Int,
	val onClick: () -> Unit,
	/** 0 to 1 below the picture, null for none. */
	val progress: Float? = null,
	/** Shows all of the picture, for logos. */
	val fit: Boolean = false,
)

/** Chapters, the next episodes or the channels. Opens at [initial]; with [focusOnOpen] that card also gets the focus. */
@Composable
@Suppress("LongParameterList")
fun PlayerCardRow(
	title: String,
	cards: List<PlayerCard>,
	initial: Int,
	focusOnOpen: Boolean,
	modifier: Modifier = Modifier,
	cardWidth: Dp = 148.dp,
	padding: Dp = 48.dp,
) {
	val first = initial.coerceIn(0, (cards.size - 1).coerceAtLeast(0))
	val listState = rememberLazyListState(initialFirstVisibleItemIndex = (first - 1).coerceAtLeast(0))
	val firstFocus = remember { FocusRequester() }
	if (focusOnOpen) LaunchedEffect(Unit) {
		withFrameNanos { }
		runCatching { firstFocus.requestFocus() }
	}
	Column(modifier = modifier) {
		Text(
			text = title.uppercase(),
			fontSize = 12.sp,
			fontWeight = FontWeight.Medium,
			letterSpacing = 1.sp,
			color = EphyroColors.TextSecondary,
			modifier = Modifier.padding(start = padding, bottom = 2.dp),
		)
		LazyRow(
			state = listState,
			horizontalArrangement = Arrangement.spacedBy(14.dp),
			// Room for the frame around the focused card
			contentPadding = PaddingValues(horizontal = padding, vertical = 8.dp),
			modifier = Modifier
				.focusProperties { onEnter = { runCatching { firstFocus.requestFocus() } } }
				.focusGroup(),
		) {
			itemsIndexed(cards, key = { _, card -> card.key }) { index, card ->
				PlayerCardView(card, cardWidth, if (index == first) Modifier.focusRequester(firstFocus) else Modifier)
			}
		}
	}
}

private val CardShape = RoundedCornerShape(6.dp)
private const val CARD_RATIO = 16f / 9f

@Composable
private fun PlayerCardView(card: PlayerCard, width: Dp, modifier: Modifier) {
	val interactionSource = remember { MutableInteractionSource() }
	val focused by interactionSource.collectIsFocusedAsState()
	val look = koinInject<FocusFrameSettings>().look
	ButtonBase(
		onClick = card.onClick,
		interactionSource = interactionSource,
		shape = RoundedCornerShape(0.dp),
		colors = ButtonDefaults.colors(
			containerColor = Color.Transparent,
			contentColor = EphyroColors.TextSecondary,
			focusedContainerColor = Color.Transparent,
			focusedContentColor = EphyroColors.Text,
		),
		modifier = modifier
			.width(width)
			// Outside of the button, which cuts off what reaches beyond it
			.then(if (focused) Modifier.cardFrame(look, width) else Modifier),
	) {
		Column {
			Box(
				contentAlignment = Alignment.Center,
				modifier = Modifier
					.size(width, width / CARD_RATIO)
					.clip(CardShape)
					.background(EphyroColors.SurfaceHigh),
			) {
				if (card.image == null) Icon(
					imageVector = ImageVector.vectorResource(card.placeholder),
					contentDescription = null,
					tint = EphyroColors.TextMuted,
					modifier = Modifier.size(28.dp),
				) else RemoteImage(
					url = card.image,
					contentScale = if (card.fit) ContentScale.Fit else ContentScale.Crop,
					modifier = Modifier.fillMaxSize().padding(if (card.fit) 14.dp else 0.dp),
				)
				if (card.progress != null) Box(
					modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth(card.progress).height(3.dp).background(PlayerProgressColor),
				)
			}
			Text(card.title, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
			Text(card.caption, fontSize = 12.sp, color = EphyroColors.TextMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
		}
	}
}

/** The focus frame around the picture of a card only, not around its name. */
private fun Modifier.cardFrame(look: State<FocusFrameLook>, width: Dp) = drawWithContent {
	drawContent()
	drawFocusFrame(look.value, Size(size.width, width.toPx() / CARD_RATIO), CardShape.topStart.toPx(size, this))
}

/** All that is left of the controls while the video is paused: one line, the video stays to be looked at. */
@Composable
fun PlayerSlimPause(session: PlayerSession, title: String, modifier: Modifier = Modifier) {
	val position by rememberPlayerPosition(session)
	Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = modifier) {
		Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
			Icon(
				imageVector = ImageVector.vectorResource(R.drawable.ic_pause),
				contentDescription = stringResource(R.string.lbl_pause),
				tint = EphyroColors.Text,
				modifier = Modifier.size(20.dp),
			)
			PlayerText(title, 15, modifier = Modifier.weight(1f))
			PlayerTimeText(formatPosition(position.active) + " / " + formatPosition(position.duration))
		}
		Box(modifier = Modifier.fillMaxWidth().height(3.dp).background(Color.White.copy(alpha = 0.24f), RoundedCornerShape(2.dp))) {
			Box(
				modifier = Modifier
					.fillMaxWidth(fraction(position.active, position.duration))
					.height(3.dp)
					.background(playerProgressBrush(), RoundedCornerShape(2.dp)),
			)
		}
	}
}
