package org.jellyfin.androidtv.ui.shared.toolbar

import androidx.activity.compose.LocalActivity
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.ui.NowPlayingComposable
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.ProfilePicture
import org.jellyfin.androidtv.ui.base.ProvideTextStyle
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.base.button.ButtonColors
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import org.jellyfin.androidtv.ui.base.button.IconButton
import org.jellyfin.androidtv.ui.base.button.IconButtonDefaults
import org.jellyfin.androidtv.ui.base.clock.HeaderClock
import org.jellyfin.androidtv.ui.composable.modifier.FadeBringIntoViewSpec
import org.jellyfin.androidtv.ui.composable.modifier.horizontalScrollFade
import org.jellyfin.androidtv.ui.itemhandling.ItemLauncherHelper
import org.jellyfin.androidtv.ui.navigation.ActivityDestinations
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.playback.MediaManager
import org.jellyfin.androidtv.ui.settings.compat.SettingsViewModel
import org.jellyfin.androidtv.ui.tv.header.showsClock
import org.jellyfin.androidtv.update.UpdateState
import org.jellyfin.androidtv.update.Updater
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.apiclient.primaryImage
import org.jellyfin.sdk.api.client.ApiClient
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinActivityViewModel
import java.util.concurrent.atomic.AtomicReference

/** How far the buttons in the middle fade out where they go on beyond the bar. */
private val ToolbarFade = 56.dp

/** Ring around the user picture in its button, and what the icon in its place keeps beyond it. */
private val UserImagePadding = 3.dp
private val UserIconPadding = 7.dp

enum class MainToolbarActiveButton {
	User,
	Home,
	Favorites,
	Watchlist,
	Search,

	None,
}

private val MainToolbarActiveButton.entry: ToolbarEntry?
	get() = when (this) {
		MainToolbarActiveButton.Home -> ToolbarEntry.Home
		MainToolbarActiveButton.Favorites -> ToolbarEntry.Favorites
		MainToolbarActiveButton.Watchlist -> ToolbarEntry.Watchlist
		MainToolbarActiveButton.Search -> ToolbarEntry.Search
		MainToolbarActiveButton.User,
		MainToolbarActiveButton.None -> null
	}

@Composable
fun MainToolbar(
	activeButton: MainToolbarActiveButton = MainToolbarActiveButton.None,
	onActiveButtonClicked: (() -> Unit)? = null,
	/** Asks for the focus on the active button. */
	activeButtonFocus: FocusRequester = remember { FocusRequester() },
) {
	val userRepository = koinInject<UserRepository>()
	val api = koinInject<ApiClient>()

	// Prevent user image to disappear when signing out by skipping null values
	val currentUser by remember { userRepository.currentUser.filterNotNull() }.collectAsState(null)
	val userImage = remember(currentUser) { currentUser?.primaryImage?.getUrl(api) }

	MainToolbar(
		userImage = userImage,
		activeButton = activeButton,
		onActiveButtonClicked = onActiveButtonClicked,
		activeButtonFocus = activeButtonFocus,
	)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MainToolbar(
	userImage: String? = null,
	activeButton: MainToolbarActiveButton,
	onActiveButtonClicked: (() -> Unit)? = null,
	activeButtonFocus: FocusRequester,
) {
	val focusRequester = remember { FocusRequester() }
	val navigationRepository = koinInject<NavigationRepository>()
	val mediaManager = koinInject<MediaManager>()
	val sessionRepository = koinInject<SessionRepository>()
	val settingsViewModel = koinActivityViewModel<SettingsViewModel>()
	val activity = LocalActivity.current
	val userViewsRepository = koinInject<UserViewsRepository>()
	// Known from the screen before, so the buttons do not slide in late; nothing is asked while the app is in the background
	val libraries by remember { userViewsRepository.views }.collectAsStateWithLifecycle(remember { userViewsRepository.knownViews })
	val toolbarChoice by koinInject<ToolbarSettings>().choice
	val entries = remember(toolbarChoice, libraries, activeButton) { toolbarChoice.shown(libraries, activeButton.entry) }
	val scope = rememberCoroutineScope()
	val openingLibrary = remember { AtomicReference<Job?>(null) }
	val activeButtonColors = ButtonDefaults.colors(
		containerColor = JellyfinTheme.colorScheme.buttonActive,
		contentColor = JellyfinTheme.colorScheme.onButtonActive,
	)

	Toolbar(
		modifier = Modifier
			// Coming in starts at the open screen, if it has a button here
			.focusRestorer(
				when (activeButton) {
					MainToolbarActiveButton.Home,
					MainToolbarActiveButton.Favorites,
					MainToolbarActiveButton.Watchlist,
					MainToolbarActiveButton.Search -> activeButtonFocus

					MainToolbarActiveButton.User,
					MainToolbarActiveButton.None -> focusRequester
				}
			)
			.focusGroup(),
		start = {
			ToolbarButtons {
				IconButton(
					onClick = {
						if (activeButton != MainToolbarActiveButton.User) {
							mediaManager.clearAudioQueue()
							sessionRepository.destroyCurrentSession()

							// Open login activity
							activity?.startActivity(ActivityDestinations.startup(activity))
							activity?.finishAfterTransition()
						}
					},
					colors = if (activeButton == MainToolbarActiveButton.User) activeButtonColors else ButtonDefaults.colors(),
					contentPadding = if (userImage != null) PaddingValues(UserImagePadding) else IconButtonDefaults.ContentPadding,
				) {
					ProfilePicture(
						url = userImage,
						// The icon of a picture that is not there (yet) stays as large as the other icons
						iconPadding = if (userImage != null) PaddingValues(UserIconPadding) else PaddingValues.Zero,
						contentDescription = stringResource(R.string.lbl_switch_user),
						modifier = Modifier
							.aspectRatio(1f)
							.clip(IconButtonDefaults.Shape)
					)
				}

				NowPlayingComposable(
				)
			}
		},
		center = {
			val scrollState = rememberScrollState()
			val fade = with(LocalDensity.current) { ToolbarFade.toPx() }
			val bringIntoView = remember(fade) { FadeBringIntoViewSpec(fade) }
			CompositionLocalProvider(LocalBringIntoViewSpec provides bringIntoView) {
				ToolbarButtons(
					modifier = Modifier
						.focusRequester(focusRequester)
						// Many libraries or long names don't fit: the bar then scrolls along with the focus and fades out where it goes on
						.horizontalScrollFade(scrollState, ToolbarFade)
						.horizontalScroll(scrollState)
				) {
					ProvideTextStyle(JellyfinTheme.typography.default.copy(fontWeight = FontWeight.Bold)) {
						// The user's libraries sit right in the toolbar, so the home screen doesn't need a row of library tiles
						entries.forEachIndexed { index, entry ->
							// Lines set the libraries apart
							if (index > 0 && (entry is ToolbarEntry.Library) != (entries[index - 1] is ToolbarEntry.Library)) ToolbarDivider()
							key(entry.key) {
								when (entry) {
									ToolbarEntry.Home -> Button(
										onClick = {
											if (activeButton != MainToolbarActiveButton.Home) {
												// Back to the one home screen with an empty history, instead of stacking another one on top
												navigationRepository.reset()
											} else {
												// Pressing "Home" on the home screen reloads it
												onActiveButtonClicked?.invoke()
											}
										},
										modifier = if (activeButton == MainToolbarActiveButton.Home) Modifier.focusRequester(activeButtonFocus) else Modifier,
										colors = if (activeButton == MainToolbarActiveButton.Home) activeButtonColors else ButtonDefaults.colors(),
										content = { Text(stringResource(R.string.lbl_home)) }
									)

									is ToolbarEntry.Library -> Button(
										onClick = {
											// Its preferences may still load: another press takes the place of the one before, so nothing opens twice
											openingLibrary.getAndSet(
												scope.launch { navigationRepository.navigate(ItemLauncherHelper.getUserViewDestination(entry.item)) }
											)?.cancel()
										},
										content = {
											Text(
												text = entry.item.name.orEmpty(),
												maxLines = 1,
												overflow = TextOverflow.Ellipsis,
												modifier = Modifier.widthIn(max = 220.dp),
											)
										}
									)

									ToolbarEntry.Favorites -> MarkedListButton(
										icon = R.drawable.ic_heart,
										name = R.string.lbl_favorites,
										active = activeButton == MainToolbarActiveButton.Favorites,
										activeFocus = activeButtonFocus,
										activeColors = activeButtonColors,
										onOpen = { navigationRepository.navigate(Destinations.favorites) },
									)

									ToolbarEntry.Watchlist -> MarkedListButton(
										icon = R.drawable.ic_bookmark,
										name = R.string.watchlist,
										active = activeButton == MainToolbarActiveButton.Watchlist,
										activeFocus = activeButtonFocus,
										activeColors = activeButtonColors,
										onOpen = { navigationRepository.navigate(Destinations.watchlist) },
									)

									ToolbarEntry.Search -> Button(
										onClick = {
											if (activeButton != MainToolbarActiveButton.Search) {
												navigationRepository.navigate(Destinations.search())
											}
										},
										modifier = if (activeButton == MainToolbarActiveButton.Search) Modifier.focusRequester(activeButtonFocus) else Modifier,
										colors = if (activeButton == MainToolbarActiveButton.Search) activeButtonColors else ButtonDefaults.colors(),
										content = { Text(stringResource(R.string.lbl_search)) }
									)
								}
							}
						}
					}
				}
			}
		},
		end = {
			ToolbarButtons {
				// A new version is ready: a short note next to the settings, which open on the update
				val context = LocalContext.current
				val updateState by Updater.state.collectAsState()
				LaunchedEffect(Unit) { Updater.restore(context) }
				val update = when (val s = updateState) {
					is UpdateState.Available -> s.info
					is UpdateState.Checking -> s.info
					is UpdateState.Failed -> s.info
					else -> null
				}
				if (update != null) {
					Button(
						onClick = { settingsViewModel.show() },
						colors = activeButtonColors,
					) {
						Icon(
							imageVector = ImageVector.vectorResource(R.drawable.ic_update),
							contentDescription = null,
							modifier = Modifier.size(18.dp),
						)
						Spacer(Modifier.width(6.dp))
						Text(stringResource(R.string.update_toolbar, update.version))
					}
				}

				IconButton(
					onClick = { settingsViewModel.show() },
				) {
					Icon(
						imageVector = ImageVector.vectorResource(R.drawable.ic_settings),
						contentDescription = stringResource(R.string.lbl_settings),
					)
				}

				if (showsClock()) HeaderClock()
			}
		}
	)
}

/** Opens a list of what the user marked: only the sign the marks have everywhere, so the bar keeps room for the libraries. */
@Composable
private fun MarkedListButton(
	@DrawableRes icon: Int,
	@StringRes name: Int,
	active: Boolean,
	activeFocus: FocusRequester,
	activeColors: ButtonColors,
	onOpen: () -> Unit,
) = IconButton(
	onClick = { if (!active) onOpen() },
	modifier = if (active) Modifier.focusRequester(activeFocus) else Modifier,
	colors = if (active) activeColors else ButtonDefaults.colors(),
) {
	Icon(
		imageVector = ImageVector.vectorResource(icon),
		contentDescription = stringResource(name),
	)
}

@Composable
private fun ToolbarDivider() = Box(
	modifier = Modifier
		.size(width = 1.dp, height = 16.dp)
		.background(JellyfinTheme.colorScheme.onBackground.copy(alpha = 0.25f))
)
