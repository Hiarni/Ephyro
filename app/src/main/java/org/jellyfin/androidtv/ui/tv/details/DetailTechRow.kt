package org.jellyfin.androidtv.ui.tv.details

import android.content.Context
import android.text.format.Formatter
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.focus.FocusFrameSettings
import org.jellyfin.androidtv.ui.base.focus.focusFrame
import org.jellyfin.androidtv.ui.base.motion.MotionSettings
import org.jellyfin.androidtv.ui.card.MediaInfoCard
import org.jellyfin.androidtv.ui.card.MediaInfoFormat
import org.jellyfin.androidtv.ui.composable.modifier.drawZoom
import org.jellyfin.androidtv.ui.playback.transcodeReasonResources
import org.jellyfin.androidtv.ui.tv.focus.FollowFocusOnRemoval
import org.jellyfin.androidtv.ui.tv.focus.KeepScrollPosition
import org.jellyfin.androidtv.ui.tv.focus.anchorKeys
import org.jellyfin.androidtv.ui.tv.focus.focusAnchor
import org.jellyfin.androidtv.ui.tv.focus.focusAnchorHost
import org.jellyfin.androidtv.ui.tv.focus.rememberFocusAnchorHost
import org.jellyfin.androidtv.ui.tv.list.CenterBringIntoViewSpec
import org.jellyfin.androidtv.ui.tv.rows.RowPaddingStart
import org.jellyfin.androidtv.ui.tv.rows.TvColumnRow
import org.jellyfin.androidtv.ui.tv.rows.TvRowScope
import org.jellyfin.androidtv.util.locale
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.extensions.ticks
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import org.koin.compose.koinInject
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.time.Duration

/** The texts of one card of the technical details. */
@Immutable
data class TechCard(
	val key: String,
	@DrawableRes val icon: Int,
	val kind: String,
	val title: String,
	val lines: List<TechLine>,
	val pills: List<String> = emptyList(),
	/** Something here costs quality or work. */
	val warns: Boolean = false,
)

@Immutable
data class TechLine(
	val label: String,
	val value: String,
	val warns: Boolean = false,
	/** A long label is cut instead of a long value. */
	val labelGivesWay: Boolean = false,
)

/** The technical details of one version of the title. */
@Immutable
data class DetailTechRow(
	override val key: String,
	val title: String,
	val cards: List<TechCard>,
) : TvColumnRow {
	companion object {
		/** One row per version that has tracks. */
		fun of(
			context: Context,
			title: BaseItemDto,
			versions: List<MediaSourceInfo>,
			playback: Map<String, PlaybackAnswer>,
		): List<DetailTechRow> = versions.mapIndexedNotNull { index, source ->
			val texts = TechCards(context)
			val tracks = MediaInfoFormat.cards(source).map { texts.of(it) }
			val cards = listOf(texts.playback(source.id in playback, playback[source.id]?.playback)) + tracks + texts.file(title, source)
			if (tracks.isEmpty()) null
			else DetailTechRow("tech-$index", MediaInfoFormat.header(context, source, withName = versions.size > 1), cards)
		}
	}
}

/** Puts the tracks of a file into words. */
private class TechCards(private val context: Context) {
	private fun string(id: Int, vararg arguments: Any) = context.getString(id, *arguments)

	fun of(card: MediaInfoCard): TechCard {
		val stream = card.streams.first()
		return when (card.type) {
			MediaStreamType.VIDEO -> video(card.number, stream)
			MediaStreamType.AUDIO -> audio(card.number, stream)
			else -> subtitles(card.streams)
		}
	}

	fun playback(asked: Boolean, playback: FilePlayback?): TechCard {
		val title = when (playback?.method) {
			FilePlaybackMethod.DIRECT -> R.string.tech_playback_direct
			FilePlaybackMethod.REPACKED -> R.string.tech_playback_repacked
			FilePlaybackMethod.CONVERTED -> R.string.tech_playback_converted
			FilePlaybackMethod.IMPOSSIBLE -> R.string.tech_playback_impossible
			null -> if (asked) R.string.tech_playback_unknown else R.string.tech_playback_checking
		}
		val known = playback != null && playback.method != FilePlaybackMethod.IMPOSSIBLE && !playback.bySetting
		val reason = when {
			playback == null -> null
			playback.bySetting -> string(R.string.transcode_reason_setting)
			else -> transcodeReasonResources(playback.reasons).joinToString(", ") { string(it) }.ifEmpty { null }
		}
		return TechCard(
			key = "playback",
			icon = R.drawable.ic_play,
			kind = string(R.string.tech_playback),
			title = string(title),
			lines = listOfNotNull(
				if (known) track(R.string.tech_video, playback.videoConverted) else null,
				if (known) track(R.string.tech_sound, playback.audioConverted) else null,
				reason?.let { line(R.string.tech_reason, it) },
			),
			warns = playback?.method == FilePlaybackMethod.CONVERTED || playback?.method == FilePlaybackMethod.IMPOSSIBLE,
		)
	}

	private fun track(label: Int, converted: Boolean) =
		TechLine(string(label), string(if (converted) R.string.tech_converted else R.string.tech_original), warns = converted)

	fun file(title: BaseItemDto, source: MediaSourceInfo): TechCard {
		val runtime = source.runTimeTicks?.ticks?.takeIf { it > Duration.ZERO }
		// Date and chapters are known of the title only, another version may have others
		val isTitle = title.mediaSources.orEmpty().size <= 1 || source.id?.toUUIDOrNull() == title.id
		return TechCard(
			key = "file",
			icon = R.drawable.ic_folder,
			kind = string(R.string.tech_file),
			title = MediaInfoFormat.fileName(source.path) ?: source.name ?: string(R.string.tech_file),
			lines = listOfNotNull(
				runtime?.let { line(R.string.tech_runtime, MediaInfoFormat.duration(it)) },
				title.dateCreated?.takeIf { isTitle }?.let { line(R.string.tech_added, date.format(it)) },
				MediaInfoFormat.bytesPerHour(source.size, runtime)
					?.let { line(R.string.tech_size_per_hour, Formatter.formatShortFileSize(context, it)) },
				title.chapters?.size?.takeIf { isTitle && it > 0 }?.let { line(R.string.chapters, it.toString()) },
			),
		)
	}

	private val date by lazy { DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(context.locale) }

	private fun video(number: Int, stream: MediaStream) = TechCard(
		key = "video-$number",
		icon = R.drawable.ic_movie,
		kind = string(R.string.tech_video),
		title = join(MediaInfoFormat.videoCodec(stream.codec), MediaInfoFormat.resolutionLabel(stream.width, stream.height)).orEmpty(),
		lines = listOfNotNull(
			if (stream.width != null && stream.height != null) line(R.string.tech_resolution, "${stream.width} × ${stream.height}") else null,
			(stream.realFrameRate ?: stream.averageFrameRate)?.let { line(R.string.tech_framerate, MediaInfoFormat.frameRate(it)) },
			MediaInfoFormat.aspectRatio(stream.aspectRatio, stream.width, stream.height)?.let { line(R.string.tech_aspect, it) },
			MediaInfoFormat.dynamicRange(stream)?.let { line(R.string.tech_range, it) },
			MediaInfoFormat.colorSpace(stream.colorPrimaries ?: stream.colorSpace)?.let { line(R.string.tech_colors, it) },
			stream.bitRate?.takeIf { it > 0 }?.let { line(R.string.tech_bitrate, MediaInfoFormat.bitrate(it)) },
		),
		pills = listOfNotNull(
			stream.profile?.takeIf { it.isNotBlank() },
			stream.bitDepth?.takeIf { it > SDR_BITS }?.let { "$it Bit" },
			if (MediaInfoFormat.hasHdr10Plus(stream)) "HDR10+" else null,
			if (stream.isInterlaced) string(R.string.tech_interlaced) else null,
		),
	)

	private fun audio(number: Int, stream: MediaStream) = TechCard(
		key = "audio-$number",
		icon = R.drawable.ic_select_audio,
		kind = string(R.string.tech_audio, number),
		title = join(
			MediaInfoFormat.language(context, stream.language) ?: string(R.string.tech_unknown_language),
			join(MediaInfoFormat.audioBase(stream), MediaInfoFormat.channels(stream), " "),
		).orEmpty(),
		lines = listOfNotNull(
			stream.title?.takeIf { it.isNotBlank() }?.let { line(R.string.tech_track_name, it) },
			stream.channels?.let { line(R.string.tech_channels, it.toString()) },
			stream.sampleRate?.takeIf { it > 0 }?.let { line(R.string.tech_samplerate, MediaInfoFormat.sampleRate(it)) },
			stream.bitDepth?.takeIf { it > 0 }?.let { line(R.string.tech_bitdepth, "$it Bit") },
			stream.bitRate?.takeIf { it > 0 }?.let { line(R.string.tech_bitrate, MediaInfoFormat.bitrate(it)) },
		),
		pills = listOfNotNull(MediaInfoFormat.spatialSound(stream)) + flags(stream),
	)

	private fun subtitles(streams: List<MediaStream>): TechCard {
		val first = streams.first()
		val others = streams.drop(1)
		val lines = others.take(MAX_SUBTITLES).map {
			TechLine(subtitleName(it), MediaInfoFormat.subtitleCodec(it.codec).orEmpty(), labelGivesWay = true)
		}
		return TechCard(
			key = "subtitles",
			icon = R.drawable.ic_select_subtitle,
			kind = string(R.string.tech_subtitles),
			title = join(subtitleName(first), MediaInfoFormat.subtitleCodec(first.codec)).orEmpty(),
			lines = if (others.size <= MAX_SUBTITLES) lines else lines + TechLine(string(R.string.tech_more, others.size - MAX_SUBTITLES), ""),
			pills = flags(first),
		)
	}

	private fun subtitleName(stream: MediaStream): String {
		val language = MediaInfoFormat.language(context, stream.language) ?: string(R.string.tech_unknown_language)
		return if (stream.isForced) "$language (${string(R.string.tech_forced)})" else language
	}

	private fun flags(stream: MediaStream) = listOfNotNull(
		if (stream.isDefault) string(R.string.tech_default) else null,
		if (stream.isForced && stream.type != MediaStreamType.SUBTITLE) string(R.string.tech_forced) else null,
		if (stream.isExternal) string(R.string.tech_external) else null,
	)

	private fun line(label: Int, value: String) = TechLine(string(label), value)

	private fun join(a: String?, b: String?, separator: String = " · "): String? =
		listOfNotNull(a?.takeIf { it.isNotBlank() }, b?.takeIf { it.isNotBlank() }).joinToString(separator).ifEmpty { null }

	private companion object {
		const val MAX_SUBTITLES = 5
		const val SDR_BITS = 8
	}
}

/** The cards are wide: larger, they would touch their neighbours. */
private const val CARD_MAX_SCALE = 1.14f
private const val CARD_FOCUS_MS = 150
private val CardShape = RoundedCornerShape(12.dp)
private val PillShape = RoundedCornerShape(6.dp)
private val PillColor get() = EphyroColors.Accent.copy(alpha = 0.2f)
private val KindColor get() = EphyroColors.AccentLight
private val WarnColor = Color(0xFFF2C879)

/** So far apart that the zoomed card does not touch its neighbours. */
private val CardGap = 28.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TvRowScope.DetailTechCards(row: DetailTechRow, actions: DetailHeaderActions, onFocused: (rowKey: String) -> Unit) {
	val rowScope = this
	val keys = remember(row.cards) { row.cards.anchorKeys { it.key } }
	val rowState = remember(memory) {
		val position = memory.initialPosition(keys)
		LazyListState(position.index, position.offset)
	}
	val focus = rememberFocusAnchorHost(memory, rowState)
	memory.KeepScrollPosition(rowState, keys)
	focus.FollowFocusOnRemoval(keys)
	val rowKey = row.key

	Column(modifier = Modifier.playKeys(actions)) {
		Text(
			text = row.title,
			fontSize = 20.sp,
			color = EphyroColors.Text,
			maxLines = 1,
			overflow = TextOverflow.Ellipsis,
			modifier = Modifier.padding(start = RowPaddingStart, bottom = 4.dp),
		)
		CompositionLocalProvider(LocalBringIntoViewSpec provides CenterBringIntoViewSpec) {
			LazyRow(
				state = rowState,
				contentPadding = PaddingValues(horizontal = RowPaddingStart, vertical = 18.dp),
				horizontalArrangement = Arrangement.spacedBy(CardGap),
				modifier = Modifier
					.focusAnchor(rowKey)
					.focusAnchorHost(focus, keys),
			) {
				itemsIndexed(row.cards, key = { _, card -> card.key }) { index, card ->
					TechCardView(
						card = card,
						onFocused = {
							rowScope.focused(rowKey, card.key, index)
							onFocused(rowKey)
						},
					)
				}
			}
		}
	}
}

@Composable
private fun TechCardView(card: TechCard, onFocused: () -> Unit) {
	val interactionSource = remember { MutableInteractionSource() }
	val focused by interactionSource.collectIsFocusedAsState()
	val motion by koinInject<MotionSettings>().motion
	val scale = animateFloatAsState(
		targetValue = if (focused) motion.cardScale.coerceAtMost(CARD_MAX_SCALE) else 1f,
		animationSpec = if (motion.transitions) tween(CARD_FOCUS_MS) else snap(),
	)
	val frame = koinInject<FocusFrameSettings>().look
	Column(
		modifier = Modifier
			.drawZoom { scale.value }
			.focusAnchor(card.key)
			.onFocusChanged { if (it.isFocused) onFocused() }
			// Nothing to open: OK does nothing here
			.focusable(interactionSource = interactionSource)
			.focusFrame(CardShape, frame) { focused }
			.background(if (focused) EphyroColors.SurfaceHigh else EphyroColors.Surface, CardShape)
			.width(250.dp)
			.heightIn(min = 150.dp)
			.padding(horizontal = 14.dp, vertical = 12.dp),
	) {
		Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
			Icon(
				imageVector = ImageVector.vectorResource(card.icon),
				contentDescription = null,
				tint = if (card.warns) WarnColor else KindColor,
				modifier = Modifier.size(16.dp),
			)
			TechText(card.kind, EphyroColors.TextSecondary)
		}
		Text(
			text = card.title,
			fontSize = 16.sp,
			fontFamily = FontFamily.SansSerif,
			fontWeight = FontWeight.Medium,
			color = EphyroColors.Text,
			maxLines = 2,
			overflow = TextOverflow.Ellipsis,
			modifier = Modifier.padding(vertical = 6.dp),
		)
		for (line in card.lines) {
			Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
				TechText(line.label, EphyroColors.TextSecondary, if (line.labelGivesWay) Modifier.weight(1f) else Modifier)
				TechText(
					text = line.value,
					color = if (line.warns) WarnColor else EphyroColors.Text,
					modifier = if (line.labelGivesWay) Modifier else Modifier.weight(1f),
					align = TextAlign.End,
				)
			}
		}
		if (card.pills.isNotEmpty()) {
			Row(modifier = Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
				for (pill in card.pills) {
					TechText(
						text = pill,
						color = EphyroColors.Text,
						modifier = Modifier
							.background(PillColor, PillShape)
							.padding(horizontal = 7.dp, vertical = 1.dp),
					)
				}
			}
		}
	}
}

@Composable
private fun TechText(text: String, color: Color, modifier: Modifier = Modifier, align: TextAlign = TextAlign.Unspecified) = Text(
	text = text,
	textAlign = align,
	fontSize = 12.sp,
	lineHeight = 17.sp,
	fontFamily = FontFamily.SansSerif,
	color = color,
	maxLines = 1,
	overflow = TextOverflow.Ellipsis,
	modifier = modifier,
)
