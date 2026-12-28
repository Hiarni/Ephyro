package org.jellyfin.androidtv.ui.tv.library

import android.view.KeyEvent
import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.LocalTextStyle
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.browsing.composable.inforow.BaseItemInfoRow
import org.jellyfin.androidtv.ui.tv.card.LocalCardEnvironment
import org.jellyfin.androidtv.ui.tv.card.TvCard
import org.jellyfin.androidtv.ui.tv.focus.AnchorTarget
import org.jellyfin.androidtv.ui.tv.focus.FocusAnchor
import org.jellyfin.androidtv.ui.tv.focus.FocusMemory
import org.jellyfin.androidtv.ui.tv.focus.FollowFocusOnRemoval
import org.jellyfin.androidtv.ui.tv.focus.KeepScrollPosition
import org.jellyfin.androidtv.ui.tv.focus.RestoreFocusOnResume
import org.jellyfin.androidtv.ui.tv.focus.anchorKeys
import org.jellyfin.androidtv.ui.tv.focus.focusAnchorHost
import org.jellyfin.androidtv.ui.tv.focus.rememberFocusAnchorHost
import org.jellyfin.androidtv.ui.tv.header.TvHeaderBar
import org.jellyfin.androidtv.ui.tv.header.endBeforeHeader
import org.jellyfin.androidtv.ui.tv.header.paddedTextStyle
import org.jellyfin.androidtv.ui.tv.list.CenterBringIntoViewSpec
import org.jellyfin.androidtv.ui.tv.list.keyRepeatBrake
import org.jellyfin.androidtv.ui.tv.menu.TvItemMenu
import org.jellyfin.androidtv.ui.tv.menu.TvItemMenus
import org.jellyfin.androidtv.ui.tv.menu.TvMenuAnchor
import org.jellyfin.androidtv.ui.tv.menu.TvMenuAnchorSource
import org.jellyfin.androidtv.ui.tv.menu.itemMenuKeyGuard
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.MediaSourceInfo
import java.util.EnumMap
import kotlin.math.abs
import kotlin.math.roundToInt

// Margins of the old layout (horizontal_grid_browse.xml), in sp like there
private val TitleStart = 50.sp
private val TitleTop = 10.sp
// marginEnd of the old title, which ended there before the now playing field or the clock corner
private val TitleGap = 10.sp
private val InfoTop = 5.sp
private val InfoHeight = 20.sp
// marginStart of the clock corner: RelativeLayout added it to the info row, which ended before the clock (toStartOf)
private val ClockGap = 8.sp
// marginEnd of the clock corner; a horizontal grid ends there too
private val ClockEnd = 40.sp
private val CounterBottom = 13.sp
// The counter stands under the letter bar: position over a fine line over the total, centred on the bar's letters
private val CounterPositionSize = 18.sp
private val CounterPositionLine = 22.sp
private val CounterTotalSize = 12.sp
private val CounterTotalLine = 15.sp
private val CounterRuleGap = 3.dp
private val CounterRuleMinWidth = 20.dp
// Centre of the letters from the screen's end: the bar's space minus its start padding and half its width (6 + 12 dp)
private val CounterCentreFromEnd = (LETTER_RAIL_SPACE_DP - 18).dp
// Least room between the count and the screen's edge
private val CounterMinEnd = 6.dp
// Widest the counter gets: centred on the letters, it then keeps 2 dp from the grid; wider counts get a smaller font
private val CounterMaxWidth = (CounterCentreFromEnd - CounterMinEnd) * 2
// Room between the last letter and the counter
private val RailCounterGap = 6.dp
// The letter bar starts 16 + 12 = 28 dp below the chips (marginTop 28dp), the footer below the grid is 31 dp high
private val RailTop = 12.dp
private val FooterHeight = 31.dp
private val ChipNormal get() = EphyroColors.Accent.copy(alpha = 0.15f)
private val ChipText get() = EphyroColors.OnTint
private val RailText get() = EphyroColors.TextFaint
private val RailActive get() = EphyroColors.Second.copy(alpha = 0.25f)
private val CounterMuted get() = RailText
// Tiles while the first page loads: the cards' surface, a little lighter than the ground
private val PlaceholderColor get() = EphyroColors.Surface
private val ChipRadius = 18.dp
// Space before every chip but the first (marginStart 8dp); the settings button had none
private val ChipGap = 8.dp
// Button.Icon at most 26 dp high with 4 dp padding: the 24 dp icon shrinks to 18 dp
private val SettingsSize = 26.dp
private val SettingsPadding = 4.dp
// Selector fade between normal, switched on and focused (button_fade_duration)
private const val CHIP_FADE_MS = 200
private val LetterShape = RoundedCornerShape(7.dp)

/** What the library screen shows of the item that has the focus; set by [TvLibraryPage]. */
class LibraryHeader(
	val title: String,
	/** Item for the info row, only after the selection rested for a moment. */
	val detail: BaseItemDto?,
	/**
	 * The media details of [detail] for the end of the info row, null while they are not there (yet): the pages of the
	 * grid come without them, the header asks for them on its own (LibraryBrowseViewModel.mediaDetails). Read while
	 * composing, so the row follows once they come.
	 */
	val mediaSource: () -> MediaSourceInfo? = { detail?.mediaSources?.firstOrNull() },
)

data class LibraryChips(
	val sortLabel: String,
	val sortDescending: Boolean,
	/** Null hides the chip (artist grids, which have no played state). */
	val unwatched: Boolean?,
	val favorites: Boolean,
	val genre: String?,
	val letters: Boolean,
	/** The start letter the A–Z chip filters by, null without a filter. */
	val activeLetter: String?,
	/** The settings button at the end; only libraries with display preferences have one (displayPreferencesId). */
	val showSettings: Boolean = true,
	/** "Surprise me", only in film libraries ([offersSurprise]). */
	val surprise: Boolean = false,
)

/** The chips of the library screen, see [LibraryOverlayAnchors]. */
enum class LibraryChipId { SORT, UNWATCHED, FAVORITES, GENRE, LETTERS, SURPRISE, SETTINGS }

/**
 * Where the chips of the library screen are, for what the screen shows above itself (its overlay): the sort and genre
 * choices open beside their chip, the settings dialog over the grid. Bounds are measured only when a source is asked.
 * Once such a popover or dialog is closed, [restoreChipFocus] gives the focus back to the chip that opened it.
 */
@Stable
class LibraryOverlayAnchors internal constructor() {
	private val placed = EnumMap<LibraryChipId, LayoutCoordinates>(LibraryChipId::class.java)
	private val requesters = LibraryChipId.entries.associateWith { FocusRequester() }
	private var row: LayoutCoordinates? = null

	/** The whole chip row (the old popup menus opened at it). */
	val chipRow: TvMenuAnchorSource = TvMenuAnchorSource { anchorOf(row) }
	val sortChip: TvMenuAnchorSource = chip(LibraryChipId.SORT)
	val genreChip: TvMenuAnchorSource = chip(LibraryChipId.GENRE)

	/** The bounds of [id], null while that chip is not shown. */
	fun chip(id: LibraryChipId): TvMenuAnchorSource = TvMenuAnchorSource { anchorOf(placed[id]) }

	/**
	 * Focuses [chip], or the sort chip if [chip] is not shown (any more); call it once the popover or dialog is gone.
	 * Returns whether a chip took the focus.
	 */
	fun restoreChipFocus(chip: LibraryChipId): Boolean {
		val target = if (placed[chip]?.isAttached == true) chip else LibraryChipId.SORT
		return runCatching { requesters.getValue(target).requestFocus() }.getOrDefault(false)
	}

	internal fun requester(id: LibraryChipId): FocusRequester = requesters.getValue(id)

	internal fun place(id: LibraryChipId, coordinates: LayoutCoordinates) {
		placed[id] = coordinates
	}

	internal fun placeRow(coordinates: LayoutCoordinates) {
		row = coordinates
	}

	private fun anchorOf(coordinates: LayoutCoordinates?): TvMenuAnchor? {
		if (coordinates == null || !coordinates.isAttached) return null
		val bounds = coordinates.boundsInWindow()
		// Chips don't zoom when focused
		return TvMenuAnchor(bounds.left, bounds.top, bounds.right, bounds.bottom, zoom = 1f)
	}
}

class LibraryActions(
	val onClick: (Int) -> Unit,
	val onMenu: (Int, TvMenuAnchorSource) -> Unit,
	val onPlay: (Int, TvMenuAnchorSource) -> Unit,
	val takesPlay: (Int) -> Boolean,
	val onFocused: (Int) -> Unit,
	/**
	 * A step towards the end at the last loaded line: loads the next page now, also after it failed. True while more is
	 * coming (the step waits for it), false when everything is there.
	 */
	val onMoreAtEnd: () -> Boolean,
	val onSort: () -> Unit,
	val onUnwatched: () -> Unit,
	val onFavorites: () -> Unit,
	val onGenre: () -> Unit,
	val onJump: () -> Unit,
	val onSurprise: () -> Unit,
	val onSettings: () -> Unit,
	/** A letter of the letter bar: the grid goes to the first title with it (no filter). */
	val onLetter: (String) -> Unit,
	/** The grid went to a jump of the letter bar, or gave it up. */
	val onJumpHandled: (LibraryJump) -> Unit,
)

/**
 * The library grid in Compose: header (title, info row, filter chips), the grid, the letter bar at the right, counter
 * and status line. Everything that changes while the focus moves is read in the small composables that show it
 * ([LibraryTitle], [LibraryCounter]), so moving the focus recomposes neither the grid nor the screen.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
@Composable
fun TvLibraryScreen(
	page: LibraryPage,
	geometry: LibraryGridGeometry,
	gridState: LazyGridState,
	prefetch: LinePrefetch,
	focusedIndex: MutableIntState,
	focusMemory: FocusMemory,
	header: () -> LibraryHeader,
	chips: LibraryChips,
	status: String,
	actions: LibraryActions,
	menus: TvItemMenus,
	/**
	 * What the screen shows above everything else (sort and genre choices, the settings dialog), drawn last in the
	 * screen's box; [LibraryOverlayAnchors] tells where the chips are and gives the focus back to them.
	 */
	overlay: @Composable BoxScope.(LibraryOverlayAnchors) -> Unit = {},
	/**
	 * True once after the query was changed from the chips (sort, genre, letter, unwatched, favorites): its first page
	 * leaves the focus on the chip, and the grid starts at its first card, which down from the chips leads to.
	 */
	keepChipFocus: () -> Boolean = { false },
	/** Where the letter bar wants the grid to go, see [LibraryJump]. */
	jump: LibraryJump? = null,
) {
	val anchors = remember { LibraryOverlayAnchors() }
	// The chips take the focus when the grid has nothing to show
	val chipsFocus = remember { FocusRequester() }
	val chipsFocused = remember { mutableStateOf(false) }
	// Up from the chips into the header bar, down from there back to the chip the focus came from
	val headerFocus = remember { FocusRequester() }
	val chipReturn = remember { FocusRequester() }
	// The letter in the bar that right from the last chip lands on (horizontal grids only, see chipsLeadToRail)
	val railFocus = remember { FocusRequester() }
	val railFromChips = chipsLeadToRail(geometry.vertical, chips.letters)
	// The bar is entered only from the chips: up from the top of the grid or the letter bar ends at the chips even where
	// the bar lies closer, because down from the bar leads back to a chip and not to the card
	val contentFocused = remember { mutableStateOf(false) }
	// Width of the header bar with its end padding, read only where the title is measured
	val headerWidth = remember { mutableIntStateOf(0) }
	val density = LocalDensity.current
	// A vertical grid without the letter bar (not sorted by name) takes the bar's space too and shares it out between
	// its columns, so both side margins stay equal; columns and card size stay as they are (leanback: marginEnd 0)
	val shown = remember(geometry, chips.letters, density.density) { geometry.withRail(chips.letters, density.density) }

	Box(
		modifier = Modifier
			.fillMaxSize()
			.itemMenuKeyGuard(menus),
	) {
		Column(modifier = Modifier.fillMaxSize()) {
			LibraryTitle(header, headerWidth = { headerWidth.intValue })
			LibraryChipRow(
				chips,
				actions,
				chipsFocus,
				chipsFocused,
				headerFocus,
				chipReturn,
				railFocus.takeIf { railFromChips },
				gridEmpty = page.entries.isEmpty(),
				anchors,
			)

			Row(
				modifier = Modifier
					.weight(1f)
					.fillMaxWidth()
					.padding(top = GRID_TOP_GAP_DP.dp)
					.onFocusChanged { contentFocused.value = it.hasFocus },
			) {
				Box(
					modifier = Modifier
						.weight(1f)
						.fillMaxSize(),
				) {
					LibraryGrid(
						page = page,
						geometry = shown,
						gridState = gridState,
						prefetch = prefetch,
						focusedIndex = focusedIndex,
						actions = actions,
						menus = menus,
						focusMemory = focusMemory,
						fallback = { chipsFocused.value || runCatching { chipsFocus.requestFocus() }.getOrDefault(false) },
						keepChipFocus = keepChipFocus,
						railFocus = railFocus.takeIf { chips.letters },
						jump = jump,
						modifier = Modifier.fillMaxSize(),
					)
					// Until the first page of a query is there, quiet placeholders show where its cards will be
					// Also between two tries of a first page that failed: the library asks for it again by itself
					if (page.entries.isEmpty() && (page.loading || page.generation == 0 || page.error != null)) {
						LibraryPlaceholders(shown, Modifier.fillMaxSize())
					}
				}
				Box(
					modifier = Modifier
						.width(if (keepsRailSpace(geometry.vertical, chips.letters)) LETTER_RAIL_SPACE_DP.dp else 0.dp)
						.fillMaxHeight(),
				) {
					if (chips.letters) {
						LetterRail(
							active = { focusedRailLetter(page.entries, focusedIndex.intValue) ?: chips.activeLetter },
							onLetter = actions.onLetter,
							entryFocus = railFocus,
						)
					}
				}
			}

			Box(modifier = Modifier.height(FooterHeight))
		}

		Text(
			text = status,
			fontSize = 12.sp,
			fontFamily = FontFamily.SansSerif,
			fontWeight = FontWeight.Light,
			color = EphyroColors.Text.copy(alpha = 0.6f),
			maxLines = 1,
			overflow = TextOverflow.Ellipsis,
			modifier = Modifier
				.align(Alignment.BottomStart)
				.padding(start = with(density) { TitleStart.toDp() }, bottom = 13.dp, end = 200.dp),
		)
		LibraryCounter(
			focusedIndex = focusedIndex,
			total = page.total,
			modifier = Modifier
				.align(Alignment.BottomEnd)
				.padding(bottom = with(density) { CounterBottom.toDp() })
				.centredAtEnd(CounterCentreFromEnd, CounterMinEnd),
		)

		LibraryHeaderBar(
			headerWidth = headerWidth,
			focusRequester = headerFocus,
			downFocus = chipReturn,
			reachable = { !contentFocused.value },
		)

		overlay(anchors)
	}
}

/**
 * What the library screen shows while its settings load, before it knows sort, chips and card size: the library's
 * name and the header bar with clock and home, at the same places as [TvLibraryScreen], so nothing moves once the
 * rest follows. Shown inside the same theme as the screen.
 */
@Composable
fun TvLibraryLoading(title: String) {
	val headerWidth = remember { mutableIntStateOf(0) }
	val header = remember(title) { LibraryHeader(title, null) }
	Box(modifier = Modifier.fillMaxSize()) {
		LibraryTitle({ header }, headerWidth = { headerWidth.intValue })
		LibraryHeaderBar(headerWidth = headerWidth)
	}
}

/** The header bar at the top right of the library screen, as the old clock corner with the now playing field. */
@Composable
private fun BoxScope.LibraryHeaderBar(
	headerWidth: MutableIntState,
	focusRequester: FocusRequester? = null,
	downFocus: FocusRequester = FocusRequester.Default,
	reachable: () -> Boolean = { true },
) {
	val density = LocalDensity.current
	TvHeaderBar(
		modifier = Modifier
			.align(Alignment.TopEnd)
			.onSizeChanged { headerWidth.intValue = it.width }
			// The clock corner lined up with the top of the title
			.padding(top = with(density) { TitleTop.toDp() }, end = with(density) { ClockEnd.toDp() }),
		// marginEnd 15dp of the field plus marginStart 8sp of the clock corner, which RelativeLayout added to it
		nowPlayingGap = 15.dp + with(density) { ClockGap.toDp() },
		focusRequester = focusRequester,
		downFocus = downFocus,
		reachable = reachable,
	)
}

@Composable
private fun LibraryTitle(header: () -> LibraryHeader, headerWidth: () -> Int) {
	val current = header()
	val density = LocalDensity.current
	Column(modifier = Modifier.padding(start = with(density) { TitleStart.toDp() }, top = with(density) { TitleTop.toDp() })) {
		Text(
			text = current.title,
			fontSize = 32.sp,
			fontFamily = FontFamily.SansSerif,
			fontWeight = FontWeight.Light,
			color = EphyroColors.Text,
			maxLines = 1,
			overflow = TextOverflow.Ellipsis,
			style = paddedTextStyle(),
			// The header bar grows with the now playing field, so the title ends before its measured width and not a fixed one
			modifier = Modifier.endBeforeHeader(headerWidth, TitleGap),
		)
		// The info row ends at the header bar as well, not at a fixed distance. The old one ended at the clock corner only
		// (toStartOf clock), so while the now playing field shows it ends earlier than there; matching it needs the width of
		// the clock corner from TvHeaderBar
		Box(
			modifier = Modifier
				.padding(top = with(density) { InfoTop.toDp() })
				.endBeforeHeader(headerWidth, ClockGap)
				.height(with(density) { InfoHeight.toDp() }),
			contentAlignment = Alignment.CenterStart,
		) {
			current.detail?.let { item ->
				val mediaSource = current.mediaSource()
				// Media details that come after the rest of the row fade in at its end, where nothing moves for them
				val late = remember(item) { mediaSource == null }
				BaseItemInfoRow(item = item, mediaSource = mediaSource, includeRuntime = true, fadeInMediaDetails = late)
			}
		}
	}
}

@Composable
private fun LibraryChipRow(
	chips: LibraryChips,
	actions: LibraryActions,
	focusRequester: FocusRequester,
	focused: MutableState<Boolean>,
	headerFocus: FocusRequester,
	returnFocus: FocusRequester,
	/** Where right from the last chip goes; null leaves it to the focus search. */
	railFocus: FocusRequester?,
	/** Down stays on the chips then: the focus search would end in the letter bar, which has nothing to jump to. */
	gridEmpty: Boolean,
	anchors: LibraryOverlayAnchors,
) {
	// The chip that had the focus last takes it back when the focus comes down from the header bar
	val lastChip = remember { mutableIntStateOf(0) }
	val count = 3 + (if (chips.unwatched != null) 1 else 0) + (if (chips.letters) 1 else 0) +
		(if (chips.surprise) 1 else 0) + (if (chips.showSettings) 1 else 0)
	val returnIndex = lastChip.intValue.takeIf { it < count } ?: 0
	var index = 0
	fun chipModifier(id: LibraryChipId, gap: Boolean = true): Modifier {
		val chip = index++
		return Modifier
			.then(if (chip > 0 && gap) Modifier.padding(start = ChipGap) else Modifier)
			.onPlaced { anchors.place(id, it) }
			.focusRequester(anchors.requester(id))
			.onFocusChanged { if (it.isFocused) lastChip.intValue = chip }
			.then(if (chip == returnIndex) Modifier.focusRequester(returnFocus) else Modifier)
			.focusProperties {
				up = headerFocus
				if (gridEmpty) down = FocusRequester.Cancel
				// The letter bar is at the end side: at the left when the layout runs right to left
				if (chip == count - 1 && railFocus != null) end = railFocus
			}
	}

	Row(
		modifier = Modifier
			.padding(start = with(LocalDensity.current) { TitleStart.toDp() }, top = 8.dp)
			// In a large interface the last chips lie beyond the edge until the focus comes to them
			.horizontalScroll(rememberScrollState())
			.onPlaced { anchors.placeRow(it) }
			.onFocusChanged { focused.value = it.hasFocus }
			.focusRequester(focusRequester)
			.focusGroup(),
		verticalAlignment = Alignment.CenterVertically,
	) {
		LibraryChip(
			icon = if (chips.sortDescending) R.drawable.ic_sort_descending else R.drawable.ic_sort_ascending,
			chips.sortLabel, active = false, chipModifier(LibraryChipId.SORT), onClick = actions.onSort,
		)
		chips.unwatched?.let {
			LibraryChip(
				R.drawable.ic_unwatch,
				stringResource(R.string.lbl_unwatched),
				it,
				chipModifier(LibraryChipId.UNWATCHED),
				actions.onUnwatched,
			)
		}
		LibraryChip(
			R.drawable.ic_heart,
			stringResource(R.string.lbl_favorites),
			chips.favorites,
			chipModifier(LibraryChipId.FAVORITES),
			actions.onFavorites,
		)
		LibraryChip(
			R.drawable.ic_masks,
			chips.genre ?: stringResource(R.string.lbl_genres),
			chips.genre != null,
			chipModifier(LibraryChipId.GENRE),
			actions.onGenre,
		)
		if (chips.letters) {
			LibraryChip(R.drawable.ic_jump_letter, "A–Z", active = false, chipModifier(LibraryChipId.LETTERS), onClick = actions.onJump)
		}
		if (chips.surprise) {
			LibraryChip(
				R.drawable.ic_shuffle,
				stringResource(R.string.surprise_me),
				active = false,
				chipModifier(LibraryChipId.SURPRISE),
				onClick = actions.onSurprise,
			)
		}
		if (chips.showSettings) LibrarySettingsButton(chipModifier(LibraryChipId.SETTINGS, gap = false), onClick = actions.onSettings)
	}
}

/**
 * A Tiefsee chip: icon and text in a pill, violet when switched on, light lavender when focused. The ground fades
 * between them like the old selector; it is read while drawing, so the fade only redraws the chip.
 */
@Composable
private fun LibraryChip(@DrawableRes icon: Int, label: String, active: Boolean, modifier: Modifier, onClick: () -> Unit) {
	val interactionSource = remember { MutableInteractionSource() }
	val focused by interactionSource.collectIsFocusedAsState()
	val background = animateColorAsState(
		targetValue = when {
			focused -> EphyroColors.Text
			active -> EphyroColors.Accent
			else -> ChipNormal
		},
		animationSpec = tween(CHIP_FADE_MS),
		label = "chip",
	)
	// The text colour switched at once (a colour state list does not fade)
	val content = if (focused || active) EphyroColors.Background else ChipText

	Row(
		modifier = modifier
			.drawBehind {
				val radius = ChipRadius.toPx().coerceAtMost(size.minDimension / 2)
				drawRoundRect(background.value, cornerRadius = CornerRadius(radius))
			}
			.clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
			.padding(horizontal = 12.dp, vertical = 4.dp),
		horizontalArrangement = Arrangement.spacedBy(6.dp),
		verticalAlignment = Alignment.CenterVertically,
	) {
		Icon(
			imageVector = ImageVector.vectorResource(icon),
			contentDescription = label,
			tint = content,
			modifier = Modifier.size(16.dp),
		)
		Text(text = label, fontSize = 13.sp, color = content, maxLines = 1, style = paddedTextStyle())
	}
}

/** The settings button at the end of the chips, as the old Button.Icon: only the icon, an oval ground while focused. */
@Composable
private fun LibrarySettingsButton(modifier: Modifier, onClick: () -> Unit) {
	val interactionSource = remember { MutableInteractionSource() }
	val focused by interactionSource.collectIsFocusedAsState()
	val background = animateColorAsState(
		targetValue = if (focused) EphyroColors.Text else EphyroColors.Text.copy(alpha = 0f),
		animationSpec = tween(CHIP_FADE_MS),
		label = "settings",
	)

	Box(
		modifier = modifier
			.size(SettingsSize)
			.drawBehind { drawOval(background.value) }
			.clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
			.padding(SettingsPadding),
	) {
		Icon(
			imageVector = ImageVector.vectorResource(R.drawable.ic_settings),
			contentDescription = stringResource(R.string.lbl_settings),
			tint = if (focused) EphyroColors.Background else ChipText,
			modifier = Modifier.fillMaxSize(),
		)
	}
}

@OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)
@Composable
private fun LibraryGrid(
	page: LibraryPage,
	geometry: LibraryGridGeometry,
	gridState: LazyGridState,
	prefetch: LinePrefetch,
	focusedIndex: MutableIntState,
	actions: LibraryActions,
	menus: TvItemMenus,
	focusMemory: FocusMemory,
	fallback: () -> Boolean,
	keepChipFocus: () -> Boolean,
	/** The letter in the bar that right from the last card leads to; null without the bar. */
	railFocus: FocusRequester?,
	jump: LibraryJump?,
	modifier: Modifier,
) {
	val density = LocalDensity.current
	// Right to left the grid is mirrored: left and right swap at its edges
	val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
	val gap = geometry.gapDp.dp
	val entries = page.entries
	val keys = remember(entries) { entries.anchorKeys { it.model.key } }
	val focus = rememberFocusAnchorHost(focusMemory, gridState)

	val padding = gridPadding(geometry, density)

	// Leaving the grid: up to the chips, right to the letter bar (vertical grids); at the other edges the focus stays, as
	// in leanback. Coming back in (or back from a details page) lands on the card that had the focus.
	// A step towards the end from the last loaded line waits for the next page and is taken once it is there. It also
	// asks for that page: after a failed page no card changes, so nothing else would try it again. A held key does not
	// try a failed page again on every repeat ([asksForMoreAtEnd]).
	val pending = remember { PendingStep() }
	val scrollSpec = remember { LibraryScrollSpec() }
	// The grid's viewport reaches up by the glow room ([glowRoom]); the focused line stays in the middle of its place
	scrollSpec.startRoom = if (geometry.vertical) with(density) { geometry.glowRoomDp.dp.roundToPx().toFloat() } else 0f
	val moreComing = !page.fullyLoaded
	val gridModifier = modifier
		.glowRoom(geometry)
		.focusAnchorHost(focus, keys)
		.onPreviewKeyEvent { event ->
			val native = event.nativeKeyEvent
			if (native.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
			// The user moves on: the grid follows the focus again
			scrollSpec.hold = false
			val index = focusedIndex.intValue
			val edge = gridEdge(native.keyCode, index, entries.size, geometry.lines, geometry.vertical, rtl)
			if (edge && pendingStep(native.keyCode, index, entries.size, geometry.lines, geometry.vertical, moreComing, rtl)) {
				val asks = asksForMoreAtEnd(native.repeatCount, failed = page.error != null)
				if (asks && actions.onMoreAtEnd()) pending.keep(page.generation, index, entries.size, native.keyCode) else pending.clear()
			} else if (native.keyCode in arrowKeys) {
				pending.clear()
			}
			if (leavesUnfilledLine(native.keyCode, index, entries.size, geometry.lines, geometry.vertical, rtl)) {
				railFocus?.let { runCatching { it.requestFocus() } }
				return@onPreviewKeyEvent true
			}
			edge
		}
		.keyRepeatBrake(
			layoutInfo = { gridState.layoutInfo },
			focusedIndex = { focusedIndex.intValue },
			vertical = geometry.vertical,
			rtl = rtl,
			readyToMove = prefetch::readyToMove,
		)

	// One reuse pool per column (row of a horizontal grid): a pool keeps only a few cards, fewer than a line has, so
	// with one shared pool most cards of every new line were built from scratch
	val lines = geometry.lines
	CompositionLocalProvider(LocalBringIntoViewSpec provides scrollSpec) {
		if (geometry.vertical) {
			LazyVerticalGrid(
				columns = GridCells.Fixed(geometry.lines),
				state = gridState,
				contentPadding = padding,
				horizontalArrangement = Arrangement.spacedBy(columnGap(geometry, density)),
				verticalArrangement = Arrangement.spacedBy(gap),
				modifier = gridModifier,
			) {
				itemsIndexed(entries, key = { _, entry -> entry.model.key }, contentType = { index, _ -> index % lines }) { index, entry ->
					LibraryCard(index, entry, geometry, actions)
				}
			}
		} else {
			LazyHorizontalGrid(
				rows = remember(geometry) { ExactCells(geometry.lines, geometry.cellHeightDp.dp) },
				state = gridState,
				contentPadding = padding,
				horizontalArrangement = Arrangement.spacedBy(gap),
				verticalArrangement = Arrangement.spacedBy(gap, Alignment.CenterVertically),
				modifier = gridModifier,
			) {
				itemsIndexed(entries, key = { _, entry -> entry.model.key }, contentType = { index, _ -> index % lines }) { index, entry ->
					LibraryCard(index, entry, geometry, actions)
				}
			}
		}
	}

	// What was built ahead belongs to these entries: release it when the grid shows others. Not from an onDispose: when
	// the screen is left the grid is detached first, and releasing built lines then throws.
	val generation = page.generation
	val shown = remember { ShownLines() }
	SideEffect {
		val old = shown.prefetch
		if (old != null && (old !== prefetch || shown.generation != generation)) old.reset()
		shown.prefetch = prefetch
		shown.generation = generation
	}
	DisposableEffect(Unit) {
		onDispose { shown.prefetch?.forgetDisposed() }
	}

	// The next page is there: take the step that waited for it, if the focus is still where it was pressed
	val focusManager = LocalFocusManager.current
	LaunchedEffect(page.generation, entries.size) {
		val direction = pending.take(page.generation, entries.size) ?: return@LaunchedEffect
		if (focusedIndex.intValue != pending.index || !focus.hasFocus) return@LaunchedEffect
		// Only on in the own column (row): if the new items don't reach it, the focus stays as in leanback
		if (!hasNextInLine(pending.index, entries.size, geometry.lines)) return@LaunchedEffect
		// One frame for the grid to take the new items, so the search finds the next line
		withFrameNanos { }
		if (focusedIndex.intValue == pending.index && focus.hasFocus) focusManager.moveFocus(direction)
	}

	// The letter bar: to the first title with the letter, once its page is there, and focus it
	val currentKeys = rememberUpdatedState(keys)
	val currentGeneration = rememberUpdatedState(page.generation)
	LaunchedEffect(jump) {
		val target = jump ?: return@LaunchedEffect
		val landed = target.generation == currentGeneration.value && withTimeoutOrNull(JUMP_WAIT_MS) {
			snapshotFlow { currentKeys.value.size }.first { it > target.index }
		} != null
		val going = landed && target.generation == currentGeneration.value
		if (going) {
			val keysNow = currentKeys.value
			focusMemory.anchor = FocusAnchor(keysNow.keyAt(target.index), target.index)
			scrollSpec.hold = false
			focus.restoreFocus(keysNow, fallback, force = true)
		}
		actions.onJumpHandled(target)
	}

	focusMemory.KeepScrollPosition(gridState, keys)
	focus.FollowFocusOnRemoval(keys, fallback)
	focus.RestoreFocusOnResume(keys, fallback)

	// The card menu; once it is closed the focus is back on the card it was opened on
	val scope = rememberCoroutineScope()
	TvItemMenu(menus, onClosed = { scope.launch { focus.restoreFocus(fallback = fallback) } })

	// Once the first page of a query is there (or the screen is back), the remembered card gets the focus, the first one
	// when the library opens, the chips if nothing was found. A query changed from the chips leaves the focus on its chip
	// (the user may go on there) with the grid at its start. Further pages never pull the focus away from the chips or
	// the letter bar.
	val ready = page.generation > 0 && (entries.isNotEmpty() || !page.loading)
	// A first page that failed is asked for again by itself: until it is there nothing is decided, only the chips are reachable
	val failed = entries.isEmpty() && page.error != null
	LaunchedEffect(page.generation, ready, failed) {
		if (!ready) return@LaunchedEffect
		if (failed) {
			fallback()
			return@LaunchedEffect
		}
		if (keepChipFocus()) {
			if (gridState.firstVisibleItemIndex != 0 || gridState.firstVisibleItemScrollOffset != 0) gridState.scrollToItem(0)
			if (entries.isEmpty()) fallback()
			return@LaunchedEffect
		}
		// The first card of a grid at its start is in view already: its focus must not move the grid. Without a key
		// pressed since, the grid stays where the placeholders were (it moved about 90 px to the left on the TV)
		scrollSpec.hold = holdsStart(
			firstVisibleIndex = gridState.firstVisibleItemIndex,
			firstVisibleOffset = gridState.firstVisibleItemScrollOffset,
			targetIndex = (focus.target(keys) as? AnchorTarget.Item)?.index ?: -1,
			lines = geometry.lines,
		)
		focus.restoreFocus(keys, fallback)
	}
}

private fun gridPadding(geometry: LibraryGridGeometry, density: Density) = with(density) {
	if (geometry.vertical) {
		// The grid reaches up by the glow room ([glowRoom]); as much more padding keeps every card where it was. Below the
		// last line the same padding gives the glow its room at the end of the list, the grid's edge stays where it was
		val vertical = (geometry.paddingTopDp.dp.roundToPx() + geometry.glowRoomDp.dp.roundToPx()).toDp()
		PaddingValues(start = geometry.paddingStartPx.toDp(), end = geometry.paddingEndPx.toDp(), top = vertical, bottom = vertical)
	}
	// Below the title and up to the clock's margin, as the leanback grid (createGrid)
	else PaddingValues(start = TitleStart.toDp(), end = ClockEnd.toDp())
}

/**
 * Lets a vertical grid reach [LibraryGridGeometry.glowRoomDp] above the place it is given, into the free space below
 * the chip row, without moving it ([glowRoomViewport]): a lazy grid clips at its own edges in the scroll direction, and
 * its padding alone left too little room there for the glow of a focused card in the first line. [gridPadding] adds
 * the same room to the padding. Its lower edge stays put, as the footer's status line and counter lie below it.
 */
private fun Modifier.glowRoom(geometry: LibraryGridGeometry): Modifier {
	if (!geometry.vertical || geometry.glowRoomDp <= 0) return this
	return layout { measurable, constraints ->
		if (!constraints.hasBoundedHeight) {
			val placeable = measurable.measure(constraints)
			return@layout layout(placeable.width, placeable.height) { placeable.place(0, 0) }
		}
		val room = -glowRoomViewport(constraints.maxHeight, geometry.glowRoomDp.dp.roundToPx()).first
		val placeable = measurable.measure(
			constraints.copy(minHeight = constraints.minHeight + room, maxHeight = constraints.maxHeight + room),
		)
		layout(placeable.width, (placeable.height - room).coerceAtLeast(0)) { placeable.place(0, -room) }
	}
}

/**
 * The scrolling of the library grid: the focused line moves to the middle ([CenterBringIntoViewSpec]) of the grid's
 * place, without the [startRoom] its viewport reaches above it ([glowRoom], [centreInPlace]), except while [hold] is
 * set, when nothing scrolls. Set for the grid's own first focus at its start until a key is pressed.
 */
@OptIn(ExperimentalFoundationApi::class)
private class LibraryScrollSpec : BringIntoViewSpec {
	var hold = false
	var startRoom = 0f

	@Suppress("DEPRECATION")
	override val scrollAnimationSpec: AnimationSpec<Float> = CenterBringIntoViewSpec.scrollAnimationSpec

	override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float =
		if (hold) 0f else centreInPlace(offset, size, containerSize, startRoom)
}

/**
 * True when the grid gives the focus to [targetIndex] by itself while it shows its start (first visible item 0, not
 * scrolled): a card of the first line is fully in view there, so nothing needs to scroll for it.
 */
internal fun holdsStart(firstVisibleIndex: Int, firstVisibleOffset: Int, targetIndex: Int, lines: Int): Boolean =
	firstVisibleIndex == 0 && firstVisibleOffset == 0 && targetIndex in 0 until lines.coerceAtLeast(1)

/** Gap between the columns of a vertical grid: the cover spacing, plus a share of the letter bar's space without it. */
private fun columnGap(geometry: LibraryGridGeometry, density: Density) =
	geometry.gapDp.dp + with(density) { geometry.columnSpacingExtraPx.toDp() }

/**
 * Placeholders in the size and at the places of the cards of [geometry], laid out by the same kind of grid: plain
 * tiles without motion, which the cards replace without anything moving.
 */
@Composable
private fun LibraryPlaceholders(geometry: LibraryGridGeometry, modifier: Modifier) {
	val density = LocalDensity.current
	val shape = LocalCardEnvironment.current.coverShape
	val height = geometry.cardHeightDp.dp
	// As wide as a card of that height (CardModelFactory: static height times the aspect ratio)
	val width = height * geometry.aspectRatio.toFloat()
	val gap = geometry.gapDp.dp
	// One line more than fits, the grid cuts off what lies outside
	val count = geometry.cardsPerScreen + geometry.lines
	val state = rememberLazyGridState()
	val placeholder: @Composable () -> Unit = {
		Box(
			modifier = Modifier
				.padding(bottom = geometry.titleDp.dp)
				.size(width = width, height = height)
				.background(PlaceholderColor, shape),
		)
	}

	if (geometry.vertical) {
		LazyVerticalGrid(
			columns = GridCells.Fixed(geometry.lines),
			state = state,
			contentPadding = gridPadding(geometry, density),
			horizontalArrangement = Arrangement.spacedBy(columnGap(geometry, density)),
			verticalArrangement = Arrangement.spacedBy(gap),
			userScrollEnabled = false,
			modifier = modifier.glowRoom(geometry),
		) {
			items(count) { placeholder() }
		}
	} else {
		LazyHorizontalGrid(
			rows = remember(geometry) { ExactCells(geometry.lines, geometry.cellHeightDp.dp) },
			state = state,
			contentPadding = gridPadding(geometry, density),
			horizontalArrangement = Arrangement.spacedBy(gap),
			verticalArrangement = Arrangement.spacedBy(gap, Alignment.CenterVertically),
			userScrollEnabled = false,
			modifier = modifier,
		) {
			items(count) { placeholder() }
		}
	}
}

@Composable
private fun LibraryCard(index: Int, entry: LibraryEntry, geometry: LibraryGridGeometry, actions: LibraryActions) {
	val model = entry.model
	val cellHeight = geometry.cardHeightDp.toFloat()
	val cellWidth = cellHeight * geometry.aspectRatio.toFloat()
	if (abs(model.widthDp - cellWidth) < 1f && abs(model.heightDp - cellHeight) < 1f) return LibraryCard(index, entry, actions)
	// A cover of another shape than its place (a square album among thumbs, an episode among posters): in the middle of
	// it, or with a title on one line with the titles beside it
	Box(
		contentAlignment = if (geometry.titleDp > 0) Alignment.BottomCenter else Alignment.Center,
		modifier = if (geometry.vertical) Modifier.height(geometry.cellHeightDp.dp) else Modifier,
	) {
		LibraryCard(index, entry, actions)
	}
}

@Composable
private fun LibraryCard(index: Int, entry: LibraryEntry, actions: LibraryActions) {
	TvCard(
		model = entry.model,
		onClick = { actions.onClick(index) },
		onFocused = { actions.onFocused(index) },
		onMenu = { anchor -> actions.onMenu(index, anchor) },
		onPlay = { anchor -> actions.onPlay(index, anchor) },
		takesPlay = { actions.takesPlay(index) },
	)
}

/**
 * The counter at the bottom right, under the letter bar: the position of the focused card, a fine line and the total
 * below it, smaller and muted. Stacked, it stays clear of the last column of covers; the same place in every library and
 * both grid directions.
 */
@Composable
private fun LibraryCounter(focusedIndex: MutableIntState, total: Int, modifier: Modifier) {
	val count = libraryCount(focusedIndex.intValue, total) ?: return
	// Fixed line heights without font padding: the space the letter bar keeps free below itself is reckoned from them
	val lineStyle = LocalTextStyle.current.copy(platformStyle = PlatformTextStyle(includeFontPadding = false))
	// A count wider than the bar's column (from 1000 on) gets a smaller font instead of reaching into the grid
	val measurer = rememberTextMeasurer(cacheSize = 0)
	val maxWidth = with(LocalDensity.current) { CounterMaxWidth.roundToPx() }
	val position = count.position.toString()
	val positionSize = remember(position, maxWidth, lineStyle) {
		CounterPositionSize * counterFontScale(measurer.measureCount(position, lineStyle, CounterPositionSize), maxWidth)
	}
	val totalText = count.total.toString()
	val totalSize = remember(totalText, maxWidth, lineStyle) {
		CounterTotalSize * counterFontScale(measurer.measureCount(totalText, lineStyle, CounterTotalSize), maxWidth)
	}
	Column(
		modifier = modifier
			.widthIn(max = CounterMaxWidth)
			.width(IntrinsicSize.Max),
		horizontalAlignment = Alignment.CenterHorizontally,
	) {
		Text(
			text = position,
			fontSize = positionSize,
			lineHeight = CounterPositionLine,
			fontFamily = FontFamily.SansSerif,
			fontWeight = FontWeight.Light,
			color = EphyroColors.Text,
			maxLines = 1,
			style = lineStyle,
		)
		Box(
			modifier = Modifier
				.padding(vertical = CounterRuleGap)
				.widthIn(min = CounterRuleMinWidth)
				.fillMaxWidth()
				.height(1.dp)
				.background(CounterMuted),
		)
		Text(
			text = totalText,
			fontSize = totalSize,
			lineHeight = CounterTotalLine,
			fontFamily = FontFamily.SansSerif,
			fontWeight = FontWeight.Light,
			color = CounterMuted,
			maxLines = 1,
			style = lineStyle,
		)
	}
}

/** Width in px of one line of the counter in [style] at [size]. */
private fun TextMeasurer.measureCount(text: String, style: TextStyle, size: TextUnit): Int = measure(
	text = text,
	style = style.copy(fontSize = size, fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Light),
	maxLines = 1,
	softWrap = false,
).size.width

/** How much a counter line [width] px wide has to shrink to fit [maxWidth] px: 1 when it fits. */
internal fun counterFontScale(width: Int, maxWidth: Int): Float =
	if (width <= maxWidth || width <= 0 || maxWidth <= 0) 1f else maxWidth.toFloat() / width

/**
 * Whether the column of the letter bar at the right stays free: where the bar shows, and always beside a horizontal
 * grid, whose bottom row would otherwise scroll under the stacked counter; a vertical grid without the bar keeps its
 * side margin there, which leaves the counter room.
 */
internal fun keepsRailSpace(vertical: Boolean, letters: Boolean): Boolean = letters || !vertical

/** What the counter shows: the position of the focused card (from 1) over the [total]. */
internal data class LibraryCount(val position: Int, val total: Int)

/**
 * The counter's values. Without a focused card (just loaded, nothing found, focus on the chips) it shows 1 over the
 * total, or 0 over 0 for an empty result, as the leanback grid after loading; nothing while the total is unknown.
 */
internal fun libraryCount(focusedIndex: Int, total: Int): LibraryCount? = when {
	total < 0 -> null
	focusedIndex >= 0 -> LibraryCount(focusedIndex + 1, total)
	total > 0 -> LibraryCount(1, total)
	else -> LibraryCount(0, 0)
}

/**
 * Places the content with its centre [centre] away from the end of a box aligned at the end, but at least [minEnd] away
 * from that end (a wide count moves inwards instead of running off the screen).
 */
private fun Modifier.centredAtEnd(centre: Dp, minEnd: Dp) = layout { measurable, constraints ->
	val placeable = measurable.measure(constraints.copy(minWidth = 0))
	val end = maxOf((centre.toPx() - placeable.width / 2f).roundToInt(), minEnd.roundToPx())
	layout(placeable.width + end, placeable.height) { placeable.placeRelative(0, 0) }
}

/** Space below the letter bar's last letter: the stacked counter with its margin, and a gap above it. */
private fun Density.railBottomSpace(): Dp =
	CounterBottom.toDp() + CounterPositionLine.toDp() + CounterTotalLine.toDp() + CounterRuleGap * 2 + 1.dp + RailCounterGap

/**
 * The letter bar at the right: a letter goes to the first title with it ([LibraryActions.onLetter]). It marks [active]:
 * the letter of the focused card, read here alone, so moving the focus only redraws the bar when the letter changes.
 */
@Composable
private fun LetterRail(active: () -> String?, onLetter: (String) -> Unit, entryFocus: FocusRequester) {
	val alphabet = stringResource(R.string.byletter_letters)
	val letters = remember(alphabet) { letterPickerLetters(alphabet) }
	val currentActive = rememberUpdatedState(active)
	val marked by remember(letters) { derivedStateOf { railLetter(currentActive.value(), letters) } }
	val entry = railEntry(letters, marked)
	// With a larger interface or a long alphabet not all letters fit at 14 dp: they get smaller instead of being cut
	// off. The footer below this box belongs to the space
	BoxWithConstraints(modifier = Modifier.fillMaxHeight()) {
		val available = maxHeight + FooterHeight - RailTop - with(LocalDensity.current) { railBottomSpace() }
		val cell = letterRailCell(available.value, letters.size)
		val fontSize = RailFontSize * (cell / LETTER_RAIL_CELL_DP)
		Column(
			modifier = Modifier
				.padding(top = RailTop, end = 10.dp, start = 6.dp)
				.width(24.dp)
				.focusGroup(),
			horizontalAlignment = Alignment.CenterHorizontally,
		) {
			letters.forEachIndexed { index, letter ->
				val modifier = if (index == entry) Modifier.focusRequester(entryFocus) else Modifier
				RailLetter(letter, letter == marked, cell.dp, fontSize, onLetter, modifier)
			}
		}
	}
}

private val RailFontSize = 10.sp


/** Longest a jump of the letter bar waits for the grid to have its card. */
private const val JUMP_WAIT_MS = 2_000L

/**
 * True when right from the last chip leads into the letter bar. In a horizontal grid the bar can't be reached from the
 * cards (right at the end and down in the bottom row stay, see [gridEdge]), and the focus search from the last chip ends
 * on home in the header bar, which lies closer; home stays reachable with up from every chip. By the distances of the
 * old layout its focus search ended on home as well (right from the chips, down from home back to a chip), so the A-Z
 * chip was the only way to a letter there. A vertical grid reaches the bar from its last column.
 */
internal fun chipsLeadToRail(vertical: Boolean, letters: Boolean): Boolean = letters && !vertical

/** The letter of the bar the focus enters on: the marked one, "#" without one. */
internal fun railEntry(letters: List<String>, active: String?): Int = letters.indexOf(active).coerceAtLeast(0)

/**
 * The start letter of the card at [index] of [entries] as the server sorts it (by its sort name, else its name), in
 * capitals; null without a focused card.
 */
internal fun focusedRailLetter(entries: List<LibraryEntry>, index: Int): String? {
	val item = entries.getOrNull(index)?.item ?: return null
	return libraryStartLetter(item.sortName, item.name)
}

/** The first letter of [sortName] (else [name]) in capitals, "" when both are empty. */
internal fun libraryStartLetter(sortName: String?, name: String?): String {
	val text = sortName?.trimStart()?.takeIf { it.isNotEmpty() } ?: name?.trimStart().orEmpty()
	return text.take(1).uppercase()
}

/** Which entry of the bar's [letters] shows [letter]: itself, [ALL_LETTERS] for anything else (digits, signs); null for none. */
internal fun railLetter(letter: String?, letters: List<String>): String? = when {
	letter == null -> null
	letter in letters -> letter
	else -> ALL_LETTERS
}

@Composable
private fun RailLetter(
	letter: String,
	active: Boolean,
	height: Dp,
	fontSize: TextUnit,
	onLetter: (String) -> Unit,
	modifier: Modifier = Modifier,
) {
	val interactionSource = remember { MutableInteractionSource() }
	val focused by interactionSource.collectIsFocusedAsState()
	Box(
		modifier = modifier
			// The letters of a long alphabet are small: the focused one shows in full size over its neighbours
			.zIndex(if (focused) 1f else 0f)
			.size(width = 22.dp, height = height)
			.clickable(interactionSource = interactionSource, indication = null) { onLetter(letter) }
			.requiredHeight(if (focused) maxOf(height, LETTER_RAIL_CELL_DP.dp) else height)
			.background(
				when {
					focused -> EphyroColors.Second
					active -> RailActive
					else -> Color.Transparent
				},
				LetterShape,
			),
		contentAlignment = Alignment.Center,
	) {
		Text(
			text = letter,
			fontSize = if (focused) RailFontSize else fontSize,
			color = when {
				focused -> EphyroColors.Background
				active -> EphyroColors.Second
				else -> RailText
			},
		)
	}
}

/** Exactly [count] rows of [size] each; the arrangement centres them in the height of the grid. */
private class ExactCells(private val count: Int, private val size: Dp) : GridCells {
	override fun Density.calculateCrossAxisCellSizes(availableSize: Int, spacing: Int): List<Int> =
		List(count) { size.roundToPx() }

	override fun equals(other: Any?) = other is ExactCells && other.count == count && other.size == size
	override fun hashCode() = 31 * count + size.hashCode()
}

/**
 * True when [keyCode] would leave the grid at an edge where the leanback grid kept the focus. Vertical grids: left in
 * the first column, down where the own column has no card below (right from the last column leads to the letter bar, up
 * from the first row to the chips). Horizontal grids: left in the first column, down in the bottom row or on the last
 * card, right where the own row has no card further right (focusOutEnd was off, so the focus never jumped into the letter
 * bar; up from the top row leads to the chips, right from the last chip into the bar, see [chipsLeadToRail]).
 *
 * Towards the end leanback only looked in the own column (row): with a partly filled last line the focus stayed where it
 * was instead of moving diagonally to the last card, and went on in its column once the next page was there.
 *
 * [rtl]: the layout runs right to left (Arabic, Hebrew, Persian). Compose mirrors the grid, the first column is at the
 * right, so left and right swap: the start is right, the end left (see [logicalKey]).
 */
internal fun gridEdge(keyCode: Int, index: Int, size: Int, lines: Int, vertical: Boolean, rtl: Boolean = false): Boolean {
	if (index < 0 || size == 0) return false
	val lines = lines.coerceAtLeast(1)
	return if (vertical) when (logicalKey(keyCode, rtl)) {
		KeyEvent.KEYCODE_DPAD_LEFT -> index % lines == 0
		KeyEvent.KEYCODE_DPAD_DOWN -> !hasNextInLine(index, size, lines)
		else -> false
	} else when (logicalKey(keyCode, rtl)) {
		KeyEvent.KEYCODE_DPAD_LEFT -> index < lines
		KeyEvent.KEYCODE_DPAD_DOWN -> index % lines == lines - 1 || index == size - 1
		KeyEvent.KEYCODE_DPAD_RIGHT -> !hasNextInLine(index, size, lines)
		else -> false
	}
}

/**
 * True when [keyCode] goes on from the last card of a vertical grid whose last line is not filled. The focus search finds
 * nothing beside it and would jump up diagonally; it goes to the letter bar like from every other line, or stays without one.
 */
internal fun leavesUnfilledLine(keyCode: Int, index: Int, size: Int, lines: Int, vertical: Boolean, rtl: Boolean = false): Boolean =
	vertical && size > 0 && index == size - 1 && size % lines.coerceAtLeast(1) != 0 &&
		logicalKey(keyCode, rtl) == KeyEvent.KEYCODE_DPAD_RIGHT

/**
 * True when a press of [keyCode] that [gridEdge] stopped at [index] is kept and taken once more items are there: it
 * goes towards the end (down in a vertical grid, right in a horizontal one, left when it runs right to left, [rtl]) where
 * the own column (row) has no loaded card any more while the next page is still missing ([moreComing]), like leanback's
 * pending movement.
 */
internal fun pendingStep(
	keyCode: Int,
	index: Int,
	size: Int,
	lines: Int,
	vertical: Boolean,
	moreComing: Boolean,
	rtl: Boolean = false,
): Boolean {
	if (!moreComing || index < 0 || size == 0) return false
	val towardsEnd = if (vertical) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_RIGHT
	return logicalKey(keyCode, rtl) == towardsEnd && !hasNextInLine(index, size, lines)
}

/**
 * Whether a step that waits at the end ([pendingStep]) asks for the next page: a fresh press always, also again after a
 * failed page; a held key ([repeatCount] above 0) only while no page [failed]. Otherwise holding the key without network
 * fired one request per key repeat (about 20 a second) that failed at once, unseen by the user.
 */
internal fun asksForMoreAtEnd(repeatCount: Int, failed: Boolean): Boolean = repeatCount == 0 || !failed

/**
 * The key as it would be pressed in a grid running left to right: in a right to left layout left goes towards the end
 * and right towards the start, so the two swap; every other key stays.
 */
internal fun logicalKey(keyCode: Int, rtl: Boolean): Int = when {
	!rtl -> keyCode
	keyCode == KeyEvent.KEYCODE_DPAD_LEFT -> KeyEvent.KEYCODE_DPAD_RIGHT
	keyCode == KeyEvent.KEYCODE_DPAD_RIGHT -> KeyEvent.KEYCODE_DPAD_LEFT
	else -> keyCode
}

/**
 * True when one of [size] items has a card one line further towards the end in the same column of a vertical grid (row
 * of a horizontal one); items run line by line, so that is the one [lines] places on.
 */
internal fun hasNextInLine(index: Int, size: Int, lines: Int): Boolean = index >= 0 && index + lines.coerceAtLeast(1) < size

private val arrowKeys = setOf(
	KeyEvent.KEYCODE_DPAD_UP,
	KeyEvent.KEYCODE_DPAD_DOWN,
	KeyEvent.KEYCODE_DPAD_LEFT,
	KeyEvent.KEYCODE_DPAD_RIGHT,
)

/** A step towards the end that waits for the next page: the query, the card and the number of items it was pressed at. */
internal class PendingStep {
	var generation = -1
		private set
	var index = -1
		private set
	private var size = -1
	private var keyCode = 0

	fun keep(generation: Int, index: Int, size: Int, keyCode: Int) {
		this.generation = generation
		this.index = index
		this.size = size
		this.keyCode = keyCode
	}

	fun clear() {
		generation = -1
		index = -1
		size = -1
		keyCode = 0
	}

	/**
	 * The direction to move once the query [generation] has more than the [size] items it had when the key was pressed;
	 * null if nothing waits for it. [index] stays readable until the next [keep].
	 */
	fun take(generation: Int, size: Int): FocusDirection? {
		if (keyCode == 0) return null
		if (generation != this.generation) {
			clear()
			return null
		}
		if (size <= this.size) return null
		// The key as pressed: right to left the step towards the end is a left
		val direction = when (keyCode) {
			KeyEvent.KEYCODE_DPAD_DOWN -> FocusDirection.Down
			KeyEvent.KEYCODE_DPAD_LEFT -> FocusDirection.Left
			else -> FocusDirection.Right
		}
		keyCode = 0
		this.size = -1
		return direction
	}
}

/** The prefetch and the entries the grid last showed, to release lines built for entries no longer shown. */
private class ShownLines {
	var prefetch: LinePrefetch? = null
	var generation = 0
}
