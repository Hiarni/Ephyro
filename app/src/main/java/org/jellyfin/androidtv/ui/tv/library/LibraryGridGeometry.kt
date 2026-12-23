package org.jellyfin.androidtv.ui.tv.library

import org.jellyfin.androidtv.constant.ImageType
import org.jellyfin.androidtv.constant.PosterSize
import org.jellyfin.androidtv.preference.constant.FocusFrameStyle
import org.jellyfin.androidtv.ui.base.focus.focusFrameReachDp
import org.jellyfin.androidtv.ui.tv.focus.ScrollPosition
import org.jellyfin.androidtv.util.ImageHelper
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Space of the letter bar (24 dp) with its margin at the right edge of a vertical grid. */
const val LETTER_RAIL_SPACE_DP = 40
const val GRID_SIDE_MARGIN_DP = 48

/** Letters of the letter bar: "#" and A–Z. */
const val LETTER_RAIL_COUNT = 27

/** Height of one letter of the letter bar when all of them fit, and the least it shrinks to. */
const val LETTER_RAIL_CELL_DP = 14f
const val LETTER_RAIL_MIN_CELL_DP = 8f

/**
 * Height of one letter of the letter bar when [availableDp] are left for [count] letters, as the leanback grid's
 * fitLetterRail: 14 dp while all fit, smaller with a larger interface, but never below 8 dp. The text shrinks with it.
 */
fun letterRailCell(availableDp: Float, count: Int = LETTER_RAIL_COUNT): Float =
	(availableDp / count.coerceAtLeast(1)).coerceIn(LETTER_RAIL_MIN_CELL_DP, LETTER_RAIL_CELL_DP)

/** Fewest cards a single row of a horizontal grid shows. */
private const val MIN_NUM_CARDS = 5

/** Many rows with titles on a small screen: the covers stay at least this high. */
private const val MIN_CARD_HEIGHT_DP = 24.0

/** Extra space above the first line of a vertical grid, for the focused card's title. */
private const val VERTICAL_TOP_EXTRA_DP = 12

/**
 * Room a vertical grid needs beyond its padding, above the first and below the last line, so the glow of the widest
 * focus frame ([focusFrameReachDp], zoomed with the card by [focusScale]) ends before the grid's own clip. Half a dp
 * more for the padding, which is the zoom's overhang rounded to whole dp.
 */
fun verticalGlowRoomDp(focusScale: Double): Int {
	val reach = FocusFrameStyle.entries.maxOf { focusFrameReachDp(it) } * max(focusScale, 1.0)
	return max(ceil(reach + 0.5).toInt() - VERTICAL_TOP_EXTRA_DP, 0)
}

/** Free space between the library's chip row and its grid. */
const val GRID_TOP_GAP_DP = 16

/**
 * The viewport of a vertical grid given [heightPx] of place, relative to that place, with [roomPx] of glow room
 * ([LibraryGridGeometry.glowRoomDp]): it reaches up into the free space below the chip row ([GRID_TOP_GAP_DP]), but
 * not down, where the footer's status line and counter are drawn over whatever lies there. Below the last line the
 * grid's larger padding alone gives the glow its room.
 */
fun glowRoomViewport(heightPx: Int, roomPx: Int): IntRange = -max(roomPx, 0) until heightPx

/**
 * Scroll distance that puts a focused line of [size] at [offset] in the middle of the grid's place, for a viewport of
 * [containerSize] that reaches [startRoomPx] above that place ([glowRoomViewport]): the middle stays where it was
 * without the room, as [org.jellyfin.androidtv.ui.tv.list.CenterBringIntoViewSpec] has it.
 */
fun centreInPlace(offset: Float, size: Float, containerSize: Float, startRoomPx: Float): Float =
	offset + size / 2f - (containerSize + startRoomPx) / 2f

/**
 * Size of the cards of a library grid and the space around them, as the leanback library grid computed it: the poster
 * size step gives the number of columns (vertical) or rows (horizontal) for a 100 % interface, the fine adjustment
 * (50–200 %) the exact card size.
 */
data class LibraryGridGeometry(
	val vertical: Boolean,
	/** Columns of a vertical grid or rows of a horizontal one. */
	val lines: Int,
	/** Card height in dp (all cards of a grid have it, their width follows the aspect ratio). */
	val cardHeightDp: Int,
	val gapDp: Int,
	/**
	 * Side padding of a vertical grid in px, so the columns fill the width exactly; 0 for horizontal grids, which start
	 * below the title and end at the clock's margin (50 sp / 40 sp, set by the screen).
	 */
	val paddingStartPx: Int,
	val paddingEndPx: Int,
	val paddingTopDp: Int,
	/** Rough number of cards one screen shows, for prefetching. */
	val cardsPerScreen: Int,
	/** Width to height of the cards (2:3 posters, square in music, 16:9 thumbs, banners). */
	val aspectRatio: Double = ImageHelper.ASPECT_RATIO_2_3,
	/**
	 * Whether the letter bar shows right of a vertical grid. When it does, the grid ends before its space; when it
	 * doesn't, the grid takes the whole width and that space is shared out between the columns (see [withRail]).
	 */
	val railVisible: Boolean = true,
	/** Added to the gap between the columns of a vertical grid without letter bar, in px. */
	val columnSpacingExtraPx: Int = 0,
	/**
	 * Room in dp by which a vertical grid reaches above its place ([glowRoomViewport]), with as much more padding at the
	 * top and the bottom, so the focus frame's glow at the first and last line is not cut off ([verticalGlowRoomDp]).
	 * The cards stay where they are; only at the end of the list the last line ends that much higher.
	 */
	val glowRoomDp: Int = 0,
	/** Height of the title below every card, 0 for none. */
	val titleDp: Int = 0,
) {
	/** A card with its title. */
	val cellHeightDp: Int get() = cardHeightDp + titleDp
}

/**
 * The same grid with the letter bar shown or hidden. Columns and card size stay the same, as in the leanback grid: a
 * vertical grid without the bar got the bar's space too (marginEnd 0), its columns became railPx / n wider and the
 * cards sat in their middle, so both side margins stayed equal. Here the extra space goes into the gaps and half a
 * share to each side, which puts every card where leanback had it. [density] is the screen's, as for [calculate].
 */
fun LibraryGridGeometry.withRail(visible: Boolean, density: Float): LibraryGridGeometry {
	if (visible == railVisible) return this
	if (!vertical) return copy(railVisible = visible)
	val railPx = (LETTER_RAIL_SPACE_DP * density).roundToInt()
	val columns = max(lines, 1)
	return if (visible) {
		// Back to the space the bar takes: the shares in the gaps and at the sides return to it
		val extra = columnSpacingExtraPx
		copy(
			railVisible = true,
			paddingStartPx = paddingStartPx - extra / 2,
			paddingEndPx = paddingEndPx - railPx + (columns - 1) * extra + extra / 2,
			columnSpacingExtraPx = 0,
		)
	} else {
		val extra = railPx / columns
		copy(
			railVisible = false,
			paddingStartPx = paddingStartPx + extra / 2,
			paddingEndPx = paddingEndPx + railPx - (columns - 1) * extra - extra / 2,
			columnSpacingExtraPx = extra,
		)
	}
}

/**
 * Where a new grid state of this shape starts: at [saved] (the first visible item and its offset), as long as the card
 * at [anchorIndex] (the remembered focus, -1 without one) is in view there; else with the anchor's line about in the
 * middle, so that the card the counter names is on screen and down from the chips lands on it. Lines in view are
 * reckoned from [LibraryGridGeometry.cardsPerScreen] less a line that may be cut off. [sameShape]: [saved] comes from
 * a grid of this shape; the offset of another shape (other card size) is dropped.
 */
fun LibraryGridGeometry.startPosition(saved: ScrollPosition, anchorIndex: Int, sameShape: Boolean): ScrollPosition {
	val lines = max(this.lines, 1)
	val start = if (sameShape) saved else ScrollPosition(saved.index)
	if (anchorIndex < 0) return start
	val linesInView = max(cardsPerScreen / lines - 1, 1)
	val firstLine = max(start.index, 0) / lines
	val anchorLine = anchorIndex / lines
	if (anchorLine >= firstLine && anchorLine < firstLine + linesInView) return start
	return ScrollPosition(max(anchorLine - (linesInView - 1) / 2, 0) * lines)
}

/**
 * The cards a jump of the letter bar to [index] shows: the grid scrolls the card's line in, then its focus brings the
 * line to the middle (LibraryScrollSpec), so the lines in view lie around it, with one line more before and after for
 * a line cut off at the edges. At the start and, with [count] known (-1 when not), at the end the grid can not scroll
 * on, so the window keeps its size and moves away from the edge.
 */
fun LibraryGridGeometry.jumpWindow(index: Int, count: Int = -1): IntRange {
	val lines = max(this.lines, 1)
	val linesInView = max(cardsPerScreen / lines - 1, 1)
	val reach = linesInView / 2 + 1
	var firstLine = index / lines - reach
	if (count > 0) firstLine = min(firstLine, (count - 1) / lines - 2 * reach)
	firstLine = max(firstLine, 0)
	return firstLine * lines until (firstLine + 2 * reach + 1) * lines
}

object LibraryGridGeometryCalculator {
	/** Columns of a vertical grid per size step at 100 % interface size: poster, thumb, banner. */
	fun defaultColumns(size: PosterSize, imageType: ImageType): Int = when (size) {
		PosterSize.SMALLEST -> pick(imageType, 15, 11, 6)
		PosterSize.SMALL -> pick(imageType, 13, 9, 5)
		PosterSize.MED -> pick(imageType, 11, 7, 4)
		PosterSize.LARGE -> pick(imageType, 7, 5, 3)
		PosterSize.X_LARGE -> pick(imageType, 5, 3, 2)
	}

	/** Rows of a horizontal grid per size step at 100 % interface size: poster, thumb, banner. */
	fun defaultRows(size: PosterSize, imageType: ImageType): Int = when (size) {
		PosterSize.SMALLEST -> pick(imageType, 5, 7, 13)
		PosterSize.SMALL -> pick(imageType, 4, 6, 11)
		PosterSize.MED -> pick(imageType, 3, 5, 9)
		PosterSize.LARGE -> pick(imageType, 2, 4, 7)
		PosterSize.X_LARGE -> pick(imageType, 1, 2, 5)
	}

	private fun pick(imageType: ImageType, poster: Int, thumb: Int, banner: Int) = when (imageType) {
		ImageType.POSTER -> poster
		ImageType.THUMB -> thumb
		ImageType.BANNER -> banner
	}

	/** Width to height of the cards a grid sizes itself by: posters 2:3 (square in music), thumbs 16:9, banners. */
	fun aspectRatio(imageType: ImageType, squarePosters: Boolean): Double = when (imageType) {
		ImageType.POSTER -> if (squarePosters) 1.0 else ImageHelper.ASPECT_RATIO_2_3
		ImageType.THUMB -> ImageHelper.ASPECT_RATIO_16_9
		ImageType.BANNER -> ImageHelper.ASPECT_RATIO_BANNER
	}

	/** Height of the covers when [rows] of them fill the height, each with its title, and the focused one may grow. */
	private fun rowHeight(gridHeightDp: Int, rows: Int, gap: Int, growth: Double, titleDp: Int): Double =
		((gridHeightDp - (rows - 1) * gap) / (rows + growth) - titleDp).coerceAtLeast(MIN_CARD_HEIGHT_DP)

	/**
	 * @param lines the step's count, already adapted to the interface size (UiScale.scaleCount)
	 * @param posterScale fine adjustment in percent, 50–200
	 * @param gridWidthDp width of the screen in dp, [gridHeightDp] the height left for the grid below the header
	 * @param focusScale zoom of a focused card (1.15)
	 * @param railVisible whether the letter bar shows (sorted by name); only a vertical grid changes with it, see
	 * [withRail]. Columns and card size are the same either way.
	 * @param titleDp height of the title below every card, 0 for none
	 */
	@Suppress("LongParameterList")
	fun calculate(
		vertical: Boolean,
		lines: Int,
		posterScale: Int,
		imageType: ImageType,
		squarePosters: Boolean,
		gapDp: Int,
		focusScale: Double,
		gridWidthDp: Int,
		gridHeightDp: Int,
		gridWidthPx: Int,
		density: Float,
		railVisible: Boolean = true,
		titleDp: Int = 0,
	): LibraryGridGeometry {
		val aspect = aspectRatio(imageType, squarePosters)
		val growth = max(focusScale - 1.0, 0.0)
		val gap = max(gapDp, 0)
		val scale = posterScale.coerceIn(50, 200) / 100.0
		val customSize = posterScale != 100

		var rows = 0
		var columns = 0
		var fixedCardHeight = -1.0
		var fixedCardWidth = -1.0

		if (!vertical) {
			// No more rows than fit with the smallest covers: many rows with titles in a small interface ran out of the screen
			val smallest = MIN_CARD_HEIGHT_DP + titleDp
			val most = floor((gridHeightDp + gap - smallest * growth) / (smallest + gap)).toInt()
			rows = min(lines, most).coerceAtLeast(1)
			if (customSize) {
				val baseHeight = rowHeight(gridHeightDp, rows, gap, growth, titleDp)
				val height = baseHeight * scale
				rows = max(floor((gridHeightDp + gap - (height + titleDp) * growth) / (height + titleDp + gap)).toInt(), 1)
				fixedCardHeight = min(height, rowHeight(gridHeightDp, rows, gap, growth, titleDp))
			} else if (rows == 1) {
				// A single row: smaller cards, so at least a few show side by side
				rows = 0
				columns = MIN_NUM_CARDS
			}
		} else {
			columns = max(lines, 1)
			if (customSize) {
				val width = (gridWidthDp - LETTER_RAIL_SPACE_DP - 2 * GRID_SIDE_MARGIN_DP).toDouble()
				val baseWidth = (width - (columns - 1) * gap) / (columns + growth)
				val cardWidth = baseWidth * scale
				columns = max(floor((width + gap - cardWidth * growth) / (cardWidth + gap)).toInt(), 1)
				fixedCardWidth = min(cardWidth, (width - (columns - 1) * gap) / (columns + growth))
			}
		}

		return if (rows > 0) {
			val cardHeight = if (fixedCardHeight > 0) fixedCardHeight else rowHeight(gridHeightDp, rows, gap, growth, titleDp)
			val cardHeightInt = floor(cardHeight).toInt()
			val paddingTop = max((gridHeightDp - ((cardHeightInt + titleDp) * rows + gap * (rows - 1))) / 2, 0)
			val cardWidthInt = (cardHeightInt * aspect).toInt()
			val cardsPerRow = (gridWidthDp.toDouble() / (cardWidthInt + gap) + 0.5).roundToInt()
			LibraryGridGeometry(
				vertical = false,
				lines = rows,
				cardHeightDp = cardHeightInt,
				gapDp = gap,
				paddingStartPx = 0,
				paddingEndPx = 0,
				paddingTopDp = paddingTop,
				cardsPerScreen = rows * cardsPerRow,
				aspectRatio = aspect,
				railVisible = railVisible,
				titleDp = titleDp,
			)
		} else {
			columns = max(columns, 1)
			// A horizontal grid with one row ends up here too: it stays one row, with the card size of [columns] columns
			// and without letter bar
			val rail = if (vertical) LETTER_RAIL_SPACE_DP else 0
			val width = gridWidthDp - rail - 2 * GRID_SIDE_MARGIN_DP
			val cardWidth = if (fixedCardWidth > 0) fixedCardWidth else (width - (columns - 1) * gap) / (columns + growth)
			val cardHeightInt = floor(cardWidth / aspect).toInt()
			// Rounding every card up to whole pixels must not make the row wider than the screen
			val cardPx = ceil(cardHeightInt * aspect * density).toInt() + 1
			val gapPx = (gap * density).roundToInt()
			val railPx = (rail * density).roundToInt()
			val freePx = max(gridWidthPx - railPx - (cardPx * columns + gapPx * (columns - 1)), 0)
			val paddingStart = freePx / 2
			val cardsPerColumn = (gridHeightDp.toDouble() / (cardHeightInt + titleDp + gap) + 0.5).roundToInt()
			if (vertical) LibraryGridGeometry(
				vertical = true,
				lines = columns,
				cardHeightDp = cardHeightInt,
				gapDp = gap,
				paddingStartPx = paddingStart,
				paddingEndPx = freePx - paddingStart,
				paddingTopDp = ((cardHeightInt + titleDp) * growth / 2.0).roundToInt() + VERTICAL_TOP_EXTRA_DP,
				cardsPerScreen = columns * cardsPerColumn,
				aspectRatio = aspect,
				glowRoomDp = verticalGlowRoomDp(focusScale),
				titleDp = titleDp,
			).withRail(railVisible, density) else LibraryGridGeometry(
				vertical = false,
				lines = 1,
				cardHeightDp = cardHeightInt,
				gapDp = gap,
				paddingStartPx = 0,
				paddingEndPx = 0,
				paddingTopDp = max((gridHeightDp - cardHeightInt - titleDp) / 2, 0),
				cardsPerScreen = columns + 1,
				aspectRatio = aspect,
				railVisible = railVisible,
				titleDp = titleDp,
			)
		}
	}
}
