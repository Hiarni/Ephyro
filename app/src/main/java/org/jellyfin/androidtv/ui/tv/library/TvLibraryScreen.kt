package org.jellyfin.androidtv.ui.tv.library

import android.view.KeyEvent
import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.LocalTextStyle
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.browsing.composable.inforow.BaseItemInfoRow
import org.jellyfin.androidtv.ui.tv.card.LocalCardEnvironment
import org.jellyfin.androidtv.ui.tv.card.TvCard
import org.jellyfin.androidtv.ui.tv.focus.FocusMemory
import org.jellyfin.androidtv.ui.tv.focus.FollowFocusOnRemoval
import org.jellyfin.androidtv.ui.tv.focus.RestoreFocusOnResume
import org.jellyfin.androidtv.ui.tv.focus.KeepScrollPosition
import org.jellyfin.androidtv.ui.tv.focus.anchorKeys
import org.jellyfin.androidtv.ui.tv.focus.focusAnchorHost
import org.jellyfin.androidtv.ui.tv.focus.rememberFocusAnchorHost
import org.jellyfin.androidtv.ui.tv.header.TvHeaderBar
import org.jellyfin.androidtv.ui.tv.list.CenterBringIntoViewSpec
import org.jellyfin.androidtv.ui.tv.list.keyRepeatBrake
import org.jellyfin.androidtv.ui.tv.menu.TvItemMenu
import org.jellyfin.androidtv.ui.tv.menu.TvItemMenus
import org.jellyfin.androidtv.ui.tv.menu.TvMenuAnchor
import org.jellyfin.androidtv.ui.tv.menu.TvMenuAnchorSource
import org.jellyfin.androidtv.ui.tv.menu.itemMenuKeyGuard
import org.jellyfin.sdk.model.api.BaseItemDto
import java.util.EnumMap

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
private val CounterEnd = 60.sp
private val CounterBottom = 13.sp
// The letter bar starts 16 + 12 = 28 dp below the chips (marginTop 28dp), the footer below the grid is 31 dp high
private val RailTop = 12.dp
private val FooterHeight = 31.dp
private val ChipNormal = Color(0x26A78BFA)
private val ChipText = Color(0xFFE4DDFF)
private val RailText = Color(0xFF7A84AD)
private val RailActive = Color(0x40F472B6)
// Tiles while the first page loads: the cards' surface, a little lighter than the ground
private val PlaceholderColor = EphyroColors.Surface
private val ChipRadius = 18.dp
// Space before every chip but the first (marginStart 8dp); the settings button had none
private val ChipGap = 8.dp
// Button.Icon at most 26 dp high with 4 dp padding: the 24 dp icon shrinks to 18 dp
private val SettingsSize = 26.dp
private val SettingsPadding = 4.dp
// Selector fade between normal, switched on and focused (button_fade_duration)
private const val CHIP_FADE_MS = 200
private val LetterShape = RoundedCornerShape(7.dp)

/**
 * TextView measured a line from the font's top to its bottom (includeFontPadding), Compose only from ascent to descent:
 * with the font padding titles, chips and counter are as high as the old ones and everything below stays in place.
 */
private val FontPadding = PlatformTextStyle(includeFontPadding = true)

@Composable
@ReadOnlyComposable
private fun paddedTextStyle() = LocalTextStyle.current.copy(platformStyle = FontPadding)

/** Measures the content at most so wide that it ends [gap] before the header bar, whose width [headerWidth] gives. */
private fun Modifier.endBeforeHeader(headerWidth: () -> Int, gap: TextUnit) = layout { measurable, constraints ->
	val end = headerWidth() + gap.roundToPx()
	val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = (constraints.maxWidth - end).coerceAtLeast(0)))
	layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

/** What the library screen shows of the item that has the focus; set by [TvLibraryFragment]. */
class LibraryHeader(
	val title: String,
	/** Item for the info row, only after the selection rested for a moment. */
	val detail: BaseItemDto?,
)

data class LibraryChips(
	val sortLabel: String,
	/** Null hides the chip (artist grids, which have no played state). */
	val unwatched: Boolean?,
	val favorites: Boolean,
	val genre: String?,
	val letters: Boolean,
	val activeLetter: String?,
	/** The settings button at the end; only libraries with display preferences have one (displayPreferencesId). */
	val showSettings: Boolean = true,
)

/** The chips of the library screen, see [LibraryOverlayAnchors]. */
enum class LibraryChipId { SORT, UNWATCHED, FAVORITES, GENRE, LETTERS, SETTINGS }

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
	val onSort: () -> Unit,
	val onUnwatched: () -> Unit,
	val onFavorites: () -> Unit,
	val onGenre: () -> Unit,
	val onJump: () -> Unit,
	val onSettings: () -> Unit,
	val onLetter: (String) -> Unit,
	/** The first page of the query could not be loaded: load it again. */
	val onRetry: () -> Unit = {},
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
	// Width of the clock corner alone, where the info row ends
	val cornerWidth = remember { mutableIntStateOf(0) }
	// Whether a card has the focus; read while composing without observing it (see LibraryGrid's takeFocus)
	val gridFocus = remember { GridFocus() }
	// The first page could not be loaded: a note and a button to try again take the place of the cards
	val failed = page.entries.isEmpty() && page.error != null && !page.loading
	val retryFocus = remember { FocusRequester() }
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
			LibraryTitle(header, headerWidth = { headerWidth.intValue }, cornerWidth = { cornerWidth.intValue })
			LibraryChipRow(
				chips,
				actions,
				chipsFocus,
				chipsFocused,
				headerFocus,
				chipReturn,
				railFocus.takeIf { railFromChips },
				anchors,
			)

			Row(
				modifier = Modifier
					.weight(1f)
					.fillMaxWidth()
					.padding(top = 16.dp)
					.onFocusChanged { contentFocused.value = it.hasFocus },
			) {
				Box(
					modifier = Modifier
						.weight(1f)
						.fillMaxSize()
						.onFocusChanged { gridFocus.focused = it.hasFocus },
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
						fallback = {
							(failed && runCatching { retryFocus.requestFocus() }.getOrDefault(false)) ||
								chipsFocused.value ||
								runCatching { chipsFocus.requestFocus() }.getOrDefault(false)
						},
						// A new direction replaces the grid and the focused card with it: the new grid takes the focus over
						takeFocus = remember(shown.vertical) { gridFocus.focused },
						modifier = Modifier.fillMaxSize(),
					)
					// Until the first page of a query is there, quiet placeholders show where its cards will be
					if (page.entries.isEmpty() && (page.loading || page.generation == 0)) {
						LibraryPlaceholders(shown, Modifier.fillMaxSize())
					}
					if (failed) {
						LibraryLoadFailed(
							focusRequester = retryFocus,
							onRetry = {
								// The button leaves with the note: the chips hold the focus until the cards are there
								runCatching { chipsFocus.requestFocus() }
								actions.onRetry()
							},
							modifier = Modifier.padding(start = with(density) { TitleStart.toDp() }, top = 8.dp),
						)
					}
				}
				Box(
					modifier = Modifier
						.width(if (chips.letters) LETTER_RAIL_SPACE_DP.dp else 0.dp)
						.fillMaxHeight(),
				) {
					if (chips.letters) LetterRail(chips.activeLetter, actions.onLetter, railFocus)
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
				.padding(end = with(density) { CounterEnd.toDp() }, bottom = with(density) { CounterBottom.toDp() }),
		)

		LibraryHeaderBar(
			headerWidth = headerWidth,
			cornerWidth = cornerWidth,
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
	val cornerWidth = remember { mutableIntStateOf(0) }
	val header = remember(title) { LibraryHeader(title, null) }
	Box(modifier = Modifier.fillMaxSize()) {
		LibraryTitle({ header }, headerWidth = { headerWidth.intValue }, cornerWidth = { cornerWidth.intValue })
		LibraryHeaderBar(headerWidth = headerWidth, cornerWidth = cornerWidth)
	}
}

/** The header bar at the top right of the library screen, as the old clock corner with the now playing field. */
@Composable
private fun BoxScope.LibraryHeaderBar(
	headerWidth: MutableIntState,
	cornerWidth: MutableIntState,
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
		onCornerWidth = { cornerWidth.intValue = it },
	)
}

@Composable
private fun LibraryTitle(header: () -> LibraryHeader, headerWidth: () -> Int, cornerWidth: () -> Int) {
	val current = header()
	val density = LocalDensity.current
	val clockEnd = with(density) { ClockEnd.roundToPx() }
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
		// The info row ends at the clock corner (toStartOf clock), also while the now playing field shows left of it
		Box(
			modifier = Modifier
				.padding(top = with(density) { InfoTop.toDp() })
				.endBeforeHeader({ cornerWidth() + clockEnd }, ClockGap)
				.height(with(density) { InfoHeight.toDp() }),
			contentAlignment = Alignment.CenterStart,
		) {
			current.detail?.let { item ->
				BaseItemInfoRow(item = item, mediaSource = item.mediaSources?.firstOrNull(), includeRuntime = true)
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
	anchors: LibraryOverlayAnchors,
) {
	// The chip that had the focus last takes it back when the focus comes down from the header bar
	val lastChip = remember { mutableIntStateOf(0) }
	val count = 3 + (if (chips.unwatched != null) 1 else 0) + (if (chips.letters) 1 else 0) + (if (chips.showSettings) 1 else 0)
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
				if (chip == count - 1 && railFocus != null) right = railFocus
			}
	}

	Row(
		modifier = Modifier
			.padding(start = with(LocalDensity.current) { TitleStart.toDp() }, top = 8.dp)
			.onPlaced { anchors.placeRow(it) }
			.onFocusChanged { focused.value = it.hasFocus }
			.focusRequester(focusRequester)
			.focusGroup(),
		verticalAlignment = Alignment.CenterVertically,
	) {
		LibraryChip(R.drawable.ic_sort, chips.sortLabel, active = false, chipModifier(LibraryChipId.SORT), onClick = actions.onSort)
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
			active -> EphyroColors.Violet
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
	/** A card had the focus when the grid changed its direction: the new grid puts it on the remembered card. */
	takeFocus: Boolean,
	modifier: Modifier,
) {
	val density = LocalDensity.current
	val gap = geometry.gapDp.dp
	val entries = page.entries
	val keys = remember(entries) { entries.anchorKeys { it.model.key } }
	val focus = rememberFocusAnchorHost(focusMemory, gridState)

	val padding = gridPadding(geometry, density)

	// Leaving the grid: up to the chips, right to the letter bar (vertical grids); at the other edges the focus stays, as
	// in leanback. Coming back in (or back from a details page) lands on the card that had the focus.
	// A step towards the end from the last loaded line waits for the next page and is taken once it is there.
	val pending = remember { PendingStep() }
	val moreComing = !page.fullyLoaded && page.error == null
	val gridModifier = modifier
		.focusAnchorHost(focus, keys)
		.onPreviewKeyEvent { event ->
			val native = event.nativeKeyEvent
			if (native.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
			val index = focusedIndex.intValue
			val edge = gridEdge(native.keyCode, index, entries.size, geometry.lines, geometry.vertical)
			if (edge && pendingStep(native.keyCode, index, entries.size, geometry.lines, geometry.vertical, moreComing)) {
				pending.keep(page.generation, index, entries.size, native.keyCode)
			} else if (native.keyCode in arrowKeys) {
				pending.clear()
			}
			edge
		}
		.keyRepeatBrake(
			layoutInfo = { gridState.layoutInfo },
			focusedIndex = { focusedIndex.intValue },
			vertical = geometry.vertical,
			readyToMove = prefetch::readyToMove,
		)

	// One reuse pool per column (row of a horizontal grid): a pool keeps only a few cards, fewer than a line has, so
	// with one shared pool most cards of every new line were built from scratch
	val lines = geometry.lines
	CompositionLocalProvider(LocalBringIntoViewSpec provides CenterBringIntoViewSpec) {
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
					LibraryCard(index, entry, actions)
				}
			}
		} else {
			LazyHorizontalGrid(
				rows = remember(geometry) { ExactCells(geometry.lines, geometry.cardHeightDp.dp) },
				state = gridState,
				contentPadding = padding,
				horizontalArrangement = Arrangement.spacedBy(gap),
				verticalArrangement = Arrangement.spacedBy(gap, Alignment.CenterVertically),
				modifier = gridModifier,
			) {
				itemsIndexed(entries, key = { _, entry -> entry.model.key }, contentType = { index, _ -> index % lines }) { index, entry ->
					LibraryCard(index, entry, actions)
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
		if (old != null && (old !== prefetch || shown.generation != generation)) {
			// A grid of the other direction is another lazy layout: the old one's lines were disposed with it
			if (shown.vertical != geometry.vertical) old.forgetDisposed() else old.reset()
		}
		shown.prefetch = prefetch
		shown.generation = generation
		shown.vertical = geometry.vertical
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

	focusMemory.KeepScrollPosition(gridState, keys)
	focus.FollowFocusOnRemoval(keys, fallback)
	focus.RestoreFocusOnResume(keys, fallback)

	// The card menu; once it is closed the focus is back on the card it was opened on
	val scope = rememberCoroutineScope()
	TvItemMenu(menus, onClosed = { scope.launch { focus.restoreFocus(fallback = fallback) } })

	// Once the first page of a query is there (or the screen is back), the remembered card gets the focus, the first one
	// after a new query, the chips if nothing was found. Further pages never pull the focus away from the chips or the
	// letter bar.
	val ready = page.generation > 0 && (entries.isNotEmpty() || !page.loading)
	LaunchedEffect(page.generation, ready) {
		if (ready) focus.restoreFocus(keys, fallback)
	}

	// Another direction (settings dialog, or changed elsewhere meanwhile) is a new grid: the focused card was disposed
	LaunchedEffect(geometry.vertical) {
		if (takeFocus && ready) focus.restoreFocus(keys, fallback)
	}
}

/** Whether the grid has the focus, kept outside of the snapshot state so that reading it while composing observes nothing. */
private class GridFocus {
	var focused = false
}

/** Instead of the cards when the first page of the query failed: a short note and a button that loads it again. */
@Composable
private fun LibraryLoadFailed(focusRequester: FocusRequester, onRetry: () -> Unit, modifier: Modifier) {
	Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
		Text(
			text = stringResource(R.string.library_load_failed),
			fontSize = 16.sp,
			fontFamily = FontFamily.SansSerif,
			fontWeight = FontWeight.Light,
			color = EphyroColors.Text.copy(alpha = 0.8f),
			maxLines = 1,
			overflow = TextOverflow.Ellipsis,
		)
		LibraryChip(
			icon = R.drawable.ic_loop,
			label = stringResource(R.string.library_retry),
			active = false,
			modifier = Modifier.focusRequester(focusRequester),
			onClick = onRetry,
		)
	}
}

private fun gridPadding(geometry: LibraryGridGeometry, density: Density) = with(density) {
	if (geometry.vertical) PaddingValues(
		start = geometry.paddingStartPx.toDp(),
		end = geometry.paddingEndPx.toDp(),
		top = geometry.paddingTopDp.dp,
		bottom = geometry.paddingTopDp.dp,
	)
	// Below the title and up to the clock's margin, as the leanback grid (createGrid)
	else PaddingValues(start = TitleStart.toDp(), end = ClockEnd.toDp())
}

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
			modifier = modifier,
		) {
			items(count) { placeholder() }
		}
	} else {
		LazyHorizontalGrid(
			rows = remember(geometry) { ExactCells(geometry.lines, height) },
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

@Composable
private fun LibraryCounter(focusedIndex: MutableIntState, total: Int, modifier: Modifier) {
	val text = counterText(focusedIndex.intValue, total) ?: return
	Text(
		text = text,
		fontSize = 18.sp,
		fontFamily = FontFamily.SansSerif,
		fontWeight = FontWeight.Light,
		color = EphyroColors.Text,
		style = paddedTextStyle(),
		modifier = modifier,
	)
}

/**
 * "Position | total" of the counter. Without a focused card (just loaded, nothing found, focus on the chips) it shows
 * "1 | total", or "0 | 0" for an empty result, as the leanback grid after loading; nothing while the total is unknown.
 */
internal fun counterText(focusedIndex: Int, total: Int): String? = when {
	total < 0 -> null
	focusedIndex >= 0 -> "${focusedIndex + 1} | $total"
	total > 0 -> "1 | $total"
	else -> "0 | 0"
}

@Composable
private fun LetterRail(active: String?, onLetter: (String) -> Unit, entryFocus: FocusRequester) {
	val alphabet = stringResource(R.string.byletter_letters)
	val letters = remember(alphabet) { listOf("#") + alphabet.map { it.toString() } }
	val entry = railEntry(letters, active)
	// With a larger interface not all letters fit at 14 dp: they get smaller instead of being cut off (fitLetterRail,
	// which reckoned from the screen's bottom: the footer below this box belongs to the space)
	BoxWithConstraints(modifier = Modifier.fillMaxHeight()) {
		val available = maxHeight + FooterHeight - RailTop - LETTER_RAIL_BOTTOM_DP.dp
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
				RailLetter(letter, letter == active, cell.dp, fontSize, onLetter, modifier)
			}
		}
	}
}

private val RailFontSize = 10.sp

/**
 * True when right from the last chip leads into the letter bar. In a horizontal grid the bar can't be reached from the
 * cards (right at the end and down in the bottom row stay, see [gridEdge]), and the focus search from the last chip ends
 * on home in the header bar, which lies closer; home stays reachable with up from every chip. By the distances of the
 * old layout its focus search ended on home as well (right from the chips, down from home back to a chip), so the A-Z
 * chip was the only way to a letter there. A vertical grid reaches the bar from its last column.
 */
internal fun chipsLeadToRail(vertical: Boolean, letters: Boolean): Boolean = letters && !vertical

/** The letter of the bar the focus enters on: the active one, "#" without a filter. */
internal fun railEntry(letters: List<String>, active: String?): Int = letters.indexOf(active).coerceAtLeast(0)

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
			.size(width = 22.dp, height = height)
			.background(
				when {
					focused -> EphyroColors.Pink
					active -> RailActive
					else -> Color.Transparent
				},
				LetterShape,
			)
			.clickable(interactionSource = interactionSource, indication = null) { onLetter(letter) },
		contentAlignment = Alignment.Center,
	) {
		Text(
			text = letter,
			fontSize = fontSize,
			color = when {
				focused -> EphyroColors.Background
				active -> EphyroColors.Pink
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
 */
internal fun gridEdge(keyCode: Int, index: Int, size: Int, lines: Int, vertical: Boolean): Boolean {
	if (index < 0 || size == 0) return false
	val lines = lines.coerceAtLeast(1)
	return if (vertical) when (keyCode) {
		KeyEvent.KEYCODE_DPAD_LEFT -> index % lines == 0
		KeyEvent.KEYCODE_DPAD_DOWN -> !hasNextInLine(index, size, lines)
		else -> false
	} else when (keyCode) {
		KeyEvent.KEYCODE_DPAD_LEFT -> index < lines
		KeyEvent.KEYCODE_DPAD_DOWN -> index % lines == lines - 1 || index == size - 1
		KeyEvent.KEYCODE_DPAD_RIGHT -> !hasNextInLine(index, size, lines)
		else -> false
	}
}

/**
 * True when a press of [keyCode] that [gridEdge] stopped at [index] is kept and taken once more items are there: it
 * goes towards the end (down in a vertical grid, right in a horizontal one) where the own column (row) has no loaded card
 * any more while the next page is on its way ([moreComing]), like leanback's pending movement.
 */
internal fun pendingStep(keyCode: Int, index: Int, size: Int, lines: Int, vertical: Boolean, moreComing: Boolean): Boolean {
	if (!moreComing || index < 0 || size == 0) return false
	val towardsEnd = if (vertical) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_RIGHT
	return keyCode == towardsEnd && !hasNextInLine(index, size, lines)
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
		val direction = if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) FocusDirection.Down else FocusDirection.Right
		keyCode = 0
		this.size = -1
		return direction
	}
}

/** The prefetch and the entries the grid last showed, to release lines built for entries no longer shown. */
private class ShownLines {
	var prefetch: LinePrefetch? = null
	var generation = 0
	var vertical = false
}
