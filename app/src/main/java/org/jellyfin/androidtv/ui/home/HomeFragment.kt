@file:OptIn(kotlinx.coroutines.FlowPreview::class)

package org.jellyfin.androidtv.ui.home

import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawWithCache
import android.graphics.PorterDuff
import android.graphics.ComposeShader
import androidx.compose.runtime.Composable
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.Flow
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.fragment.app.Fragment
import androidx.fragment.compose.AndroidFragment
import androidx.fragment.compose.content
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.flowWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import org.jellyfin.androidtv.auth.repository.ServerRepository
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.data.repository.NotificationsRepository
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbar
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbarActiveButton
import org.koin.android.ext.android.inject
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background

class HomeFragment : Fragment() {
	private val sessionRepository by inject<SessionRepository>()
	private val serverRepository by inject<ServerRepository>()
	private val notificationRepository by inject<NotificationsRepository>()

	override fun onCreateView(
		inflater: LayoutInflater,
		container: ViewGroup?,
		savedInstanceState: Bundle?
	) = content {
		val rowsFocusRequester = remember { FocusRequester() }
		LaunchedEffect(rowsFocusRequester) { rowsFocusRequester.requestFocus() }

		var rowsSupportFragment by remember { mutableStateOf<HomeRowsFragment?>(null) }
		// While the D-pad is held the header waits until the selection rests, instead of fading in every card it passes.
		// Collected inside HomeHeroHost, so a new selection redraws only the header and not the toolbar above it.
		val heroItems = remember(rowsSupportFragment) {
			(rowsSupportFragment?.selectedItem ?: MutableStateFlow(null))
				.debounce { if (it == null) 0L else HERO_SETTLE_MS }
		}
		val reloadRows = remember(rowsSupportFragment) { { rowsSupportFragment?.reloadRows(); Unit } }

		// Darken the backdrop towards the left and the bottom: it shows sharp at the top right behind the header
		// Both gradients in one pass over the screen: every full-screen layer costs the weak TV graphics chip a lot
		Box(
			modifier = Modifier
				.fillMaxSize()
				.drawWithCache {
					val left = LinearGradientShader(
						from = Offset.Zero,
						to = Offset(size.width, 0f),
						colors = listOf(HeroScrim, Color.Transparent, Color.Transparent),
						colorStops = listOf(0f, 0.6f, 1f),
					)
					val bottom = LinearGradientShader(
						from = Offset.Zero,
						to = Offset(0f, size.height),
						colors = listOf(Color.Transparent, Color.Transparent, HeroScrim, HeroScrim),
						colorStops = listOf(0f, 0.3f, 0.6f, 1f),
					)
					val scrim = ShaderBrush(ComposeShader(bottom, left, PorterDuff.Mode.SRC_OVER))
					onDrawBehind { drawRect(scrim) }
				}
		)

		Column {
			MainToolbar(
				activeButton = MainToolbarActiveButton.Home,
				onActiveButtonClicked = reloadRows,
			)

			HomeHeroHost(heroItems)

			// The leanback code has its own awful focus handling that doesn't work properly with Compose view inteop to workaround this
			// issue we add custom behavior that only allows focus exit when the current selected row is the first one. Additionally when
			// we do switch the focus, we reset the leanback state so it won't cause weird behavior when focus is regained
			AndroidFragment<HomeRowsFragment>(
				modifier = Modifier
					.focusGroup()
					.focusRequester(rowsFocusRequester)
					.focusProperties {
						onExit = {
							val isFirstRowSelected = rowsSupportFragment?.selectedPosition?.let { it <= 0 } ?: false
							if (requestedFocusDirection != FocusDirection.Up || !isFirstRowSelected) {
								cancelFocusChange()
							} else {
								rowsSupportFragment?.selectedPosition = 0
								rowsSupportFragment?.verticalGridView?.clearFocus()
							}
						}
					}
					.fillMaxSize(),
				maxLifecycle = Lifecycle.State.RESUMED,
				onUpdate = { fragment ->
					rowsSupportFragment = fragment
				}
			)
		}
	}

	override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
		super.onViewCreated(view, savedInstanceState)

		sessionRepository.currentSession
			.flowWithLifecycle(viewLifecycleOwner.lifecycle, Lifecycle.State.STARTED)
			.map { session ->
				if (session == null) null
				else serverRepository.getServer(session.serverId)
			}
			.onEach { server ->
				notificationRepository.updateServerNotifications(server)
			}
			.launchIn(viewLifecycleOwner.lifecycleScope)
	}
}

// Background colour of the app (colorGrey975) at 92 %, so text stays readable on bright backdrops
private val HeroScrim = Color(0xEB0A0E1C)

private const val HERO_SETTLE_MS = 120L

@Composable
private fun HomeHeroHost(items: Flow<BaseRowItem?>) {
	val item by items.collectAsState(null)
	HomeHero(item = item)
}
