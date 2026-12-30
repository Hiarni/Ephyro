package org.jellyfin.androidtv.ui.startup.screen

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.ServerRepository
import org.jellyfin.androidtv.data.service.BackgroundService
import org.jellyfin.androidtv.ui.base.CircularProgressIndicator
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.startup.StartupViewModel
import org.koin.compose.koinInject

/** As in start_window.xml. */
private val LogoWidth = 400.dp

/** Puts what is said below the logo, both stand in the middle. */
private val WakingTop = 270.dp

@Composable
fun SplashScreen(viewModel: StartupViewModel) {
	val serverRepository = koinInject<ServerRepository>()
	val backgroundService = koinInject<BackgroundService>()
	val waking by viewModel.waking.collectAsState()
	val currentServer by serverRepository.currentServer.collectAsState()

	LaunchedEffect(currentServer) {
		currentServer?.let(backgroundService::setBackground) ?: backgroundService.clearBackgrounds()
	}

	// The window that shows the logo before the app draws knows nothing of the size of the interface: here it stays the same
	val screenDensity = LocalContext.current.applicationContext.resources.displayMetrics.density
	val width = LogoWidth * (screenDensity / LocalDensity.current.density)

	Box(
		modifier = Modifier.fillMaxSize(),
		contentAlignment = Alignment.Center,
	) {
		Image(
			painter = painterResource(R.drawable.app_logo),
			contentDescription = stringResource(R.string.app_name),
			modifier = Modifier
				.width(width)
				.fillMaxHeight(),
		)
		waking?.let { Waking(it, onCancel = viewModel::stopWaking, modifier = Modifier.padding(top = WakingTop)) }
	}
}

/** The server is being woken, for so many [seconds] already. */
@Composable
private fun Waking(seconds: Int, onCancel: () -> Unit, modifier: Modifier) {
	val cancel = remember { FocusRequester() }
	LaunchedEffect(Unit) { cancel.requestFocus() }
	Column(
		horizontalAlignment = Alignment.CenterHorizontally,
		verticalArrangement = Arrangement.spacedBy(20.dp),
		modifier = modifier,
	) {
		Row(
			horizontalArrangement = Arrangement.spacedBy(10.dp),
			verticalAlignment = Alignment.CenterVertically,
		) {
			CircularProgressIndicator(Modifier.size(16.dp), color = EphyroColors.Accent)
			Text(stringResource(R.string.server_waking, seconds), fontSize = 15.sp, color = EphyroColors.TextSecondary)
		}
		Button(onClick = onCancel, modifier = Modifier.focusRequester(cancel)) { Text(stringResource(R.string.btn_cancel)) }
	}
}
