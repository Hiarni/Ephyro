package org.jellyfin.androidtv.ui.tv.guide

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.LocalTextStyle
import org.jellyfin.androidtv.util.getTimeFormatter
import java.time.LocalDateTime

internal val GuideRowHeight = 55.dp
internal val GuideMinuteWidth = 7.dp

private val CellShape = 5.dp
private val CellGap = 1.dp
private val CellPadding = 7.dp
private val TitleTop = 5.dp

/** With less room no letter fits. */
private val MinTextWidth = 18.dp
private val InfoBottom = 6.dp
private val BadgePadding = 4.dp
private val BadgeShape = 3.dp
private val IconHeight = 12.dp
private val InfoGap = 6.dp

private val NoDataColor get() = EphyroColors.Empty
private val SelectedText get() = EphyroColors.Background

/** Where the selection is while the buttons above have the focus. */
private val SelectedOutline = 2.dp

private val GuideCategory.color
	get() = when (this) {
		GuideCategory.MOVIE -> Color(0x4D8E24AA)
		GuideCategory.NEWS -> Color(0x4D43A047)
		GuideCategory.SPORTS -> Color(0x4D3949AB)
		GuideCategory.KIDS -> Color(0x4D039BE5)
	}

private val GuideBadge.color
	get() = when (this) {
		GuideBadge.NEW, GuideBadge.PREMIERE -> Color(0xFF1F6B57)
		GuideBadge.LIVE -> Color(0xFF8C2F5C)
		GuideBadge.REPEAT -> lerp(EphyroColors.Track, EphyroColors.Control, 0.5f)
		GuideBadge.RATING, GuideBadge.HD -> EphyroColors.Control
	}

/** The measured texts of one cell; made when it is drawn for the first time. */
internal class CellTexts(val title: TextLayoutResult, val time: TextLayoutResult?, val badges: List<Pair<GuideBadge, TextLayoutResult>>)

/**
 * Draws the cells of a channel straight onto its row. Hundreds of programs would be thousands of nodes to compose, measure
 * and place while the guide moves; drawn, moving sideways only repeats the drawing.
 */
internal class GuidePainter(
	density: Density,
	private val measurer: TextMeasurer,
	style: TextStyle,
	private val noData: String,
	private val loading: String,
	private val badgeText: Map<GuideBadge, String>,
	private val icons: Map<GuideRecording, Painter>,
	private val formatTime: (LocalDateTime) -> String,
) {
	val minuteWidth = with(density) { GuideMinuteWidth.toPx() }

	private val titleStyle = style.copy(fontSize = 16.sp, fontWeight = FontWeight.Normal)
	private val infoStyle = style.copy(fontSize = 12.sp)
	private val badgeStyle = style.copy(fontSize = 10.sp, fontWeight = FontWeight.Medium)

	private fun measure(text: String, style: TextStyle, width: Int = Constraints.Infinity) = measurer.measure(
		text = text,
		style = style,
		maxLines = 1,
		softWrap = false,
		overflow = TextOverflow.Ellipsis,
		constraints = Constraints(maxWidth = width.coerceAtLeast(0)),
	)

	private fun DrawScope.texts(cell: GuideCell): CellTexts {
		val room = ((cell.end - cell.start) * minuteWidth - 2 * CellPadding.toPx()).toInt()
		val title = cell.program?.name ?: noData
		return CellTexts(
			title = measure(if (cell.startsEarlier) "« $title" else title, titleStyle, room),
			time = cell.program?.startDate?.takeIf { cell.startsEarlier }?.let { measure(formatTime(it), infoStyle) },
			badges = cell.badges.map { it to measure(if (it == GuideBadge.RATING) cell.program?.officialRating.orEmpty() else badgeText.getValue(it), badgeStyle) },
		)
	}

	fun DrawScope.drawLoading() = drawText(measure(loading, infoStyle), EphyroColors.TextMuted, Offset(CellPadding.toPx(), TitleTop.toPx()))

	/** [scroll] is how far the guide is moved to the left; [selected] the minute the selection stands at and [now] the one it is, or -1. */
	fun DrawScope.drawCells(row: GuideRow, texts: Array<CellTexts?>, scroll: Float, selected: Int, focused: Boolean, now: Int) {
		val cells = row.cells ?: return
		val selectedIndex = if (selected >= 0) row.indexAt(selected) else -1
		for (index in cells.indices) {
			val cell = cells[index]
			val left = cell.start * minuteWidth - scroll
			val right = cell.end * minuteWidth - scroll
			if (right <= 0f) continue
			if (left >= size.width) break
			val text = texts[index] ?: texts(cell).also { texts[index] = it }
			drawCell(cell, text, left, right, isSelected = index == selectedIndex, focused = focused, running = now >= cell.start && now < cell.end)
		}
	}

	private fun DrawScope.drawCell(cell: GuideCell, texts: CellTexts, left: Float, right: Float, isSelected: Boolean, focused: Boolean, running: Boolean) {
		val gap = CellGap.toPx()
		val topLeft = Offset(left + gap, gap)
		val area = Size((right - left - 2 * gap).coerceAtLeast(1f), size.height - 2 * gap)
		val corner = CornerRadius(CellShape.toPx())
		val filled = isSelected && focused
		drawRoundRect(
			color = when {
				filled -> EphyroColors.Accent
				cell.program == null -> NoDataColor
				running -> EphyroColors.SurfaceHigh
				else -> EphyroColors.Surface
			},
			topLeft = topLeft,
			size = area,
			cornerRadius = corner,
		)
		if (!filled) cell.category?.let { drawRoundRect(it.color, topLeft, area, corner) }
		if (isSelected && !focused) {
			val width = SelectedOutline.toPx()
			drawRoundRect(EphyroColors.Accent, topLeft + Offset(width / 2, width / 2), Size(area.width - width, area.height - width), corner, Stroke(width))
		}

		val padding = CellPadding.toPx()
		// A program that began left of the screen keeps its title in sight
		val start = maxOf(left, 0f) + padding
		if (right - start < MinTextWidth.toPx()) return
		clipRect(left = maxOf(left, 0f), right = minOf(right - padding / 2, size.width)) {
			val color = when {
				filled -> SelectedText
				cell.program == null -> EphyroColors.TextMuted
				else -> EphyroColors.Text
			}
			drawText(texts.title, color, Offset(start, TitleTop.toPx()))
			drawInfo(cell, texts, start, filled)
		}
	}

	private fun DrawScope.drawInfo(cell: GuideCell, texts: CellTexts, start: Float, filled: Boolean) {
		var x = start
		val bottom = size.height - InfoBottom.toPx()
		texts.time?.let {
			drawText(it, if (filled) SelectedText else EphyroColors.TextSecondary, Offset(x, bottom - it.size.height))
			x += it.size.width + InfoGap.toPx()
		}
		for ((badge, text) in texts.badges) {
			val width = text.size.width + 2 * BadgePadding.toPx()
			val top = bottom - text.size.height
			drawRoundRect(badge.color, Offset(x, top), Size(width, text.size.height.toFloat()), CornerRadius(BadgeShape.toPx()))
			drawText(text, EphyroColors.Text, Offset(x + BadgePadding.toPx(), top))
			x += width + InfoGap.toPx()
		}
		cell.recording?.let(icons::get)?.let { icon ->
			val height = IconHeight.toPx()
			val ratio = icon.intrinsicSize.let { if (it.width > 0f && it.height > 0f) it.width / it.height else 1f }
			translate(x, bottom - height) { with(icon) { draw(Size(height * ratio, height)) } }
		}
	}
}

@Composable
internal fun rememberGuidePainter(): GuidePainter {
	val context = LocalContext.current
	val density = LocalDensity.current
	val style = LocalTextStyle.current
	val measurer = rememberTextMeasurer(cacheSize = 0)
	val noData = stringResource(R.string.no_program_data)
	val loading = stringResource(R.string.lbl_loading_elipses)
	val badges = mapOf(
		GuideBadge.NEW to stringResource(R.string.lbl_new),
		GuideBadge.PREMIERE to stringResource(R.string.lbl_premiere),
		GuideBadge.REPEAT to stringResource(R.string.lbl_repeat_program),
		GuideBadge.LIVE to stringResource(R.string.lbl_live),
		GuideBadge.HD to "HD",
	)
	val icons = mapOf(
		GuideRecording.PROGRAM to painterResource(R.drawable.ic_record_red),
		GuideRecording.SERIES to painterResource(R.drawable.ic_record_series),
		GuideRecording.BOTH to painterResource(R.drawable.ic_record_series_red),
	)
	return remember(density, style, measurer, noData, badges, icons) {
		val format = context.getTimeFormatter()
		GuidePainter(density, measurer, style, noData, loading, badges, icons) { format.format(it) }
	}
}
