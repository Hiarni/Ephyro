package org.jellyfin.androidtv.ui.settings.composable

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.base.motion.transitionsEnabled
import org.jellyfin.androidtv.ui.tv.list.CenterBringIntoViewSpec
import org.jellyfin.design.Tokens

/** What is [SettingsColumn.pinned] stays above the list only if the page has room for that list too. */
private val PinnedMinHeight = 440.dp

private val GaugeWidth = 16.dp
private val GaugeLine = 3.dp
private val GaugeGap = 5.dp
private val GaugeKnob = 4.dp
private val GaugeGlow = 8.dp
private val HintHeight = 40.dp

/** An entry counts as hidden once more than this part of it is cut off, or covered by the hint itself. */
private const val CUT_OFF = 0.4f

/**
 * A page of the settings: [title] with the page it belongs to ([overline]) and the place of the focus always in view,
 * below it the entries. How much is left above and below is written at the edges, and the depth gauge on the right shows
 * where in the page and in which of its groups the focus is. [pinned] is for a preview: it stays in view as well.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SettingsColumn(
	title: String,
	overline: String? = null,
	caption: String? = null,
	pinned: (@Composable () -> Unit)? = null,
	content: SettingsListScope.() -> Unit,
) = BoxWithConstraints(Modifier.fillMaxSize()) {
	val inList = pinned?.takeIf { maxHeight < PinnedMinHeight }
	val page by rememberUpdatedState<SettingsListScope.() -> Unit> {
		if (inList != null) note(inList)
		content()
	}
	val outline by remember { derivedStateOf { SettingsListScope().apply { page() }.outline } }
	val state = rememberLazyListState()
	var focused by remember { mutableIntStateOf(-1) }

	Column(Modifier.padding(start = Tokens.Space.spaceSm, top = Tokens.Space.spaceSm)) {
		ListSection(
			modifier = Modifier.padding(end = Tokens.Space.spaceSm),
			overlineContent = {
				Row(horizontalArrangement = Arrangement.spacedBy(Tokens.Space.spaceSm)) {
					Text(
						text = overline.orEmpty().uppercase(),
						maxLines = 1,
						overflow = TextOverflow.Ellipsis,
						modifier = Modifier.weight(1f),
					)
					PositionText(outline, focused)
				}
			},
			headingContent = { Text(title) },
			captionContent = caption?.let { { Text(it) } },
		)

		if (pinned != null && inList == null) Box(Modifier.padding(end = Tokens.Space.spaceSm)) { pinned() }

		Row(Modifier.weight(1f)) {
			Box(Modifier.weight(1f)) {
				// The focus stays in the middle, so there is as much to see before it as after it
				CompositionLocalProvider(LocalBringIntoViewSpec provides CenterBringIntoViewSpec) {
					LazyColumn(
						state = state,
						verticalArrangement = Arrangement.spacedBy(Tokens.Space.spaceXs),
						modifier = Modifier.fillMaxSize().padding(bottom = Tokens.Space.spaceSm),
					) {
						SettingsListScope(this) { focused = it }.page()
					}
				}
				MoreHints(state, outline)
			}
			DepthGauge(state, outline, focused)
		}
	}
}

/** "Look · 3 of 15" */
@Composable
private fun PositionText(outline: SettingsOutline, focused: Int) {
	val position = outline.position(focused)?.takeIf { outline.entries > 1 } ?: return
	Text(
		text = when (position.title) {
			null -> stringResource(R.string.settings_position, position.number, outline.entries)
			else -> stringResource(R.string.settings_position_group, position.title.text(), position.number, outline.entries)
		},
		color = EphyroColors.AccentLight,
		maxLines = 1,
	)
}

/**
 * How many entries there are beyond the edges of the list. Nothing at an edge where the page ends, and only the arrow
 * where it goes on with no more than a heading or the rest of an entry.
 */
@Composable
private fun MoreHints(state: LazyListState, outline: SettingsOutline) {
	val currentOutline by rememberUpdatedState(outline)
	val covered = with(LocalDensity.current) { HintHeight.roundToPx() / 2 }
	val hidden by remember(state, covered) {
		derivedStateOf {
			val layout = state.layoutInfo
			val start = layout.viewportStartOffset + if (state.canScrollBackward) covered else 0
			val end = layout.viewportEndOffset - if (state.canScrollForward) covered else 0
			val visible = layout.visibleItemsInfo.filter {
				it.offset >= start - it.size * CUT_OFF && it.offset + it.size <= end + it.size * CUT_OFF
			}
			if (visible.isEmpty()) SettingsOutline.Hidden(0, 0)
			else currentOutline.hidden(visible.first().index, visible.last().index)
		}
	}

	Box(Modifier.fillMaxSize()) {
		if (state.canScrollBackward) MoreHint(hidden.above, up = true, modifier = Modifier.align(Alignment.TopCenter))
		if (state.canScrollForward) MoreHint(hidden.below, up = false, modifier = Modifier.align(Alignment.BottomCenter))
	}
}

@Composable
private fun MoreHint(count: Int, up: Boolean, modifier: Modifier = Modifier) {
	val surface = JellyfinTheme.colorScheme.surface
	val fade = arrayOf(0f to surface, 0.6f to surface, 1f to surface.copy(alpha = 0f))
	Box(
		contentAlignment = if (up) Alignment.TopCenter else Alignment.BottomCenter,
		modifier = modifier
			.fillMaxWidth()
			.height(HintHeight)
			.background(
				if (up) Brush.verticalGradient(*fade)
				else Brush.verticalGradient(*fade.map { (stop, color) -> 1f - stop to color }.reversed().toTypedArray())
			),
	) {
		Row(
			verticalAlignment = Alignment.CenterVertically,
			horizontalArrangement = Arrangement.spacedBy(Tokens.Space.spaceXs),
			modifier = Modifier.padding(top = if (up) 2.dp else 0.dp, bottom = if (up) 0.dp else Tokens.Space.spaceSm),
		) {
			Icon(
				painter = painterResource(R.drawable.ic_more_down),
				contentDescription = null,
				tint = EphyroColors.AccentLight,
				modifier = Modifier.size(14.dp).rotate(if (up) 180f else 0f),
			)
			if (count > 0) Text(
				text = stringResource(R.string.settings_more, count),
				style = JellyfinTheme.typography.listCaption,
				color = EphyroColors.AccentLight,
			)
		}
	}
}

/**
 * One line per group of the page, as long as the group has entries. The part above the focus is filled, the glowing dot
 * is the focused entry. On a page that fits as a whole the gauge ends where the entries do.
 */
@Composable
private fun DepthGauge(state: LazyListState, outline: SettingsOutline, focused: Int) {
	val position = outline.position(focused)
	// Runs from entry to entry, so it needs no size to be animated
	val number by animateFloatAsState(
		targetValue = position?.number?.toFloat() ?: 0f,
		animationSpec = if (transitionsEnabled()) spring() else snap(),
	)

	Canvas(
		Modifier
			.width(GaugeWidth)
			.fillMaxHeight()
			.padding(top = Tokens.Space.spaceXs, bottom = Tokens.Space.spaceMd)
	) {
		if (outline.entries < 2) return@Canvas
		val gap = GaugeGap.toPx()
		val line = GaugeLine.toPx()
		val left = (size.width - line) / 2
		val end = state.layoutInfo.visibleItemsInfo.lastOrNull()?.let { it.offset + it.size - Tokens.Space.spaceXs.toPx() * 2 }
		val length = if (end == null || state.canScrollForward || state.canScrollBackward) size.height else end.coerceIn(0f, size.height)
		val point = if (position == null) 0f else outline.point(position.copy(number = 0), length, gap)
			.let { start -> start + number * (outline.point(position.copy(number = 1), length, gap) - start) }

		fun segment(from: Float, to: Float, color: Color) {
			if (to > from) drawRoundRect(color, Offset(left, from), Size(line, to - from), CornerRadius(line / 2))
		}
		outline.segments(length, gap).forEachIndexed { group, part ->
			segment(part.start, part.endInclusive, if (group == position?.group) EphyroColors.Control else EphyroColors.Track)
			segment(part.start, minOf(part.endInclusive, point), EphyroColors.Accent)
		}

		if (position == null) return@Canvas
		val center = Offset(size.width / 2, point)
		val glow = GaugeGlow.toPx()
		drawCircle(
			brush = Brush.radialGradient(
				listOf(EphyroColors.Accent.copy(alpha = 0.7f), EphyroColors.Accent.copy(alpha = 0f)),
				center = center,
				radius = glow,
			),
			radius = glow,
			center = center,
		)
		drawCircle(EphyroColors.AccentLight, GaugeKnob.toPx(), center)
	}
}
