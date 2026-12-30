package org.jellyfin.androidtv.ui.startup

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import org.jellyfin.androidtv.ui.shared.toolbar.StartupToolbar
import org.jellyfin.androidtv.ui.startup.screen.HelpScreen
import org.jellyfin.androidtv.ui.startup.screen.LoginScreen
import org.jellyfin.androidtv.ui.startup.screen.ServerAddScreen
import org.jellyfin.androidtv.ui.startup.screen.ServersScreen
import org.jellyfin.androidtv.ui.startup.screen.SplashScreen
import org.jellyfin.androidtv.ui.startup.screen.UsersScreen

/** Shows the page on top of the [StartupViewModel.pages]; Back goes through them step by step. */
@Composable
fun StartupScreen(viewModel: StartupViewModel, loginViewModel: UserLoginViewModel) {
	val pages = viewModel.pages
	val entries by pages.entries.collectAsState()
	val holder = rememberSaveableStateHolder()

	BackHandler(enabled = entries.size > 1) { pages.back() }

	val entry = entries.lastOrNull() ?: return
	key(entry.id) {
		// What a page remembers, like the card that had the focus, lasts as long as Back can return to it
		DisposableEffect(entry) {
			onDispose { if (pages.entries.value.none { it.id == entry.id }) holder.removeState(entry.id) }
		}
		holder.SaveableStateProvider(entry.id) {
			when (val page = entry.page) {
				StartupPage.Splash -> SplashScreen(viewModel)
				StartupPage.Servers -> WithToolbar(viewModel) { ServersScreen(viewModel) }
				is StartupPage.Users -> WithToolbar(viewModel) { UsersScreen(viewModel, page.serverId) }
				StartupPage.AddServer -> ServerAddScreen(viewModel)
				is StartupPage.Login -> LoginScreen(loginViewModel, page, onCancel = { pages.back() })
				StartupPage.Help -> HelpScreen(onClose = { pages.back() })
			}
		}
	}
}

@Composable
private fun WithToolbar(viewModel: StartupViewModel, content: @Composable () -> Unit) = Column(Modifier.fillMaxSize()) {
	StartupToolbar(
		openHelp = { viewModel.pages.show(StartupPage.Help) },
		// Servers and accounts can be removed there
		onSettingsClosed = viewModel::reload,
	)
	Box(
		modifier = Modifier
			.fillMaxWidth()
			.weight(1f)
	) {
		content()
	}
}
