package org.jellyfin.androidtv.ui.tv.header

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.NowPlayingComposable
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.LocalTextStyle
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import org.jellyfin.androidtv.ui.base.button.IconButton
import org.jellyfin.androidtv.ui.composable.rememberCurrentTime
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.koin.compose.koinInject

// Sizes of the old clock corner (layout clock_user_bug) and of the now playing field next to it
private val HomeSize = 41.dp
private val HomePadding = 4.dp
private val CornerTop = 7.dp
private val CornerEnd = 8.dp
private val ClockStart = 24.dp
private val NowPlayingTop = 2.dp

/**
 * Gap between the now playing field and the home button on the old detail and list screens (marginEnd 25dp at the field,
 * or marginStart 25dp at the clock corner, which RelativeLayout adds to it).
 */
val NowPlayingGapDefault = 25.dp

// TextClock with shadowRadius 4 and no offset
private val ClockShadow = Shadow(color = Color.Black, blurRadius = 4f)

/**
 * Header bar for the top right corner of the new screens: the now playing field (only while a music queue exists), the
 * home button and the clock, laid out like the old clock corner with the now playing field to its left.
 *
 * The caller places the bar. [nowPlayingGap] is the space between the now playing field and the home button, which the old
 * screens didn't all have the same. [focusRequester] lets the screen send the focus up into the bar, which lands on the button
 * that had it last, the first time on home. Down from the bar goes to [downFocus]; left, right and up lead nowhere, so
 * the focus search can't jump from here to whatever lies far away in that direction. While [reachable] is false the
 * buttons are no focus targets, so the search from the screen's content below passes them by and stops at what lies
 * between, instead of entering a bar that down would leave somewhere else.
 *
 * Nothing in here depends on the screen's content: the bar is skipped while the screen recomposes, and only the clock
 * itself recomposes once a minute.
 *
 * [onCornerWidth] gets the width in pixels of the clock corner alone (home button and clock with their end margin,
 * without the now playing field), for content that ends at the clock like the old screens' info rows did.
 */
@Composable
fun TvHeaderBar(
	modifier: Modifier = Modifier,
	nowPlayingGap: Dp = NowPlayingGapDefault,
	focusRequester: FocusRequester? = null,
	downFocus: FocusRequester = FocusRequester.Default,
	reachable: () -> Boolean = { true },
	videoPlayer: Boolean = false,
	onCornerWidth: ((Int) -> Unit)? = null,
) {
	val userPreferences = koinInject<UserPreferences>()
	// Read once, like the old clock corner: the setting is changed on another screen
	val visibility = remember(videoPlayer) { headerVisibility(userPreferences[UserPreferences.clockBehavior], videoPlayer) }
	val homeFocus = remember { FocusRequester() }

	// Two groups: the focus restorer uses the exit callback of its own group, so the outer one filters the directions
	Row(
		modifier = modifier
			.focusProperties {
				onExit = {
					when (requestedFocusDirection) {
						FocusDirection.Left, FocusDirection.Right, FocusDirection.Up -> cancelFocusChange()
						else -> Unit
					}
				}
			}
			.focusGroup(),
	) {
		Row(
			modifier = Modifier
				.then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
				.focusRestorer(if (visibility.home) homeFocus else FocusRequester.Default)
				.focusGroup(),
			verticalAlignment = Alignment.Top,
		) {
			if (visibility.nowPlaying) {
				// Without a container colour, as in the main toolbar
				JellyfinTheme(colorScheme = JellyfinTheme.colorScheme.copy(button = Color.Transparent)) {
					NowPlayingComposable(
						onFocusableChange = {},
						modifier = Modifier
							.padding(top = NowPlayingTop, end = nowPlayingGap)
							.focusProperties {
								canFocus = reachable()
								down = downFocus
							},
					)
				}
			}

			Row(
				modifier = Modifier
					.then(if (onCornerWidth != null) Modifier.onSizeChanged { onCornerWidth(it.width) } else Modifier)
					.padding(top = CornerTop, end = CornerEnd),
				verticalAlignment = Alignment.CenterVertically,
			) {
				if (visibility.home) {
					HomeButton(
						modifier = Modifier
							.focusRequester(homeFocus)
							.focusProperties {
								canFocus = reachable()
								down = downFocus
							},
					)
				}
				if (visibility.clock) HeaderClock(modifier = Modifier.padding(start = ClockStart))
			}
		}
	}
}

@Composable
private fun HomeButton(modifier: Modifier) {
	val navigationRepository = koinInject<NavigationRepository>()
	IconButton(
		// Back to the one home screen with an empty history, so back from there leaves the app
		onClick = { navigationRepository.reset(Destinations.home, clearHistory = true) },
		shape = CircleShape,
		colors = ButtonDefaults.colors(containerColor = Color.Transparent),
		contentPadding = PaddingValues(HomePadding),
		modifier = modifier.size(HomeSize),
	) {
		Icon(
			imageVector = ImageVector.vectorResource(R.drawable.ic_house),
			contentDescription = stringResource(R.string.lbl_home),
			modifier = Modifier.fillMaxSize(),
		)
	}
}

@Composable
private fun HeaderClock(modifier: Modifier) {
	val time by rememberCurrentTime()
	Text(
		text = time,
		fontSize = 20.sp,
		fontFamily = FontFamily.SansSerif,
		fontWeight = FontWeight.Light,
		color = Color.White,
		style = LocalTextStyle.current.copy(shadow = ClockShadow),
		modifier = modifier,
	)
}
