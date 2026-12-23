package org.jellyfin.androidtv.ui.startup.screen

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.BuildConfig
import org.jellyfin.androidtv.Ephyro
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.model.ConnectedState
import org.jellyfin.androidtv.auth.model.ConnectingState
import org.jellyfin.androidtv.auth.model.Server
import org.jellyfin.androidtv.auth.model.ServerAdditionState
import org.jellyfin.androidtv.auth.model.UnableToConnectState
import org.jellyfin.androidtv.data.repository.NotificationsRepository
import org.jellyfin.androidtv.ui.base.CircularProgressIndicator
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.startup.StartupPage
import org.jellyfin.androidtv.ui.startup.StartupViewModel
import org.jellyfin.androidtv.ui.startup.composable.ServerButton
import org.jellyfin.androidtv.ui.startup.composable.ServerButtonState
import org.jellyfin.androidtv.ui.startup.composable.StartupMenu
import org.jellyfin.androidtv.ui.startup.composable.StartupMenuEntry
import org.jellyfin.androidtv.ui.startup.composable.StartupMenuState
import org.jellyfin.androidtv.ui.startup.composable.rememberListFocus
import org.koin.compose.koinInject
import java.util.UUID

/** The saved servers at the left, those found in the network at the right. */
@Composable
fun ServersScreen(viewModel: StartupViewModel) {
	val stored by viewModel.storedServers.collectAsState()
	val list = rememberLazyListState()
	val focus = rememberListFocus(stored.map { it.id.toString() }, list)

	val lifecycle = LocalLifecycleOwner.current.lifecycle
	LaunchedEffect(lifecycle) {
		lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
			viewModel.reloadStoredServers()
			viewModel.loadDiscoveryServers()
		}
	}

	Row(
		horizontalArrangement = Arrangement.spacedBy(16.dp),
		modifier = Modifier
			.fillMaxSize()
			.padding(start = 48.dp, end = 48.dp, bottom = 27.dp)
			.then(with(focus) { Modifier.listFocusPage() })
	) {
		Column(Modifier.weight(1f)) {
			if (stored.isEmpty()) {
				StartupHeading(stringResource(R.string.welcome_title))
				Text(
					text = stringResource(R.string.welcome_content),
					fontSize = 14.sp,
					color = JellyfinTheme.colorScheme.onBackground,
					modifier = Modifier.padding(vertical = 8.dp),
				)
			} else {
				StartupHeading(stringResource(R.string.saved_servers))
				LazyColumn(
					state = list,
					verticalArrangement = Arrangement.spacedBy(8.dp),
					contentPadding = PaddingValues(vertical = 8.dp),
					modifier = Modifier.weight(1f),
				) {
					items(stored, key = { it.id.toString() }) { server ->
						StoredServer(
							server = server,
							onClick = { viewModel.pages.show(StartupPage.Users(server.id)) },
							onRemove = { viewModel.deleteServer(server.id) },
							modifier = with(focus) { Modifier.listFocusEntry(server.id.toString()) },
						)
					}
				}
			}

			Button(
				onClick = { viewModel.pages.show(StartupPage.AddServer) },
				modifier = Modifier
					.padding(top = 4.dp)
					.fillMaxWidth()
					.focusRequester(focus.fallback),
			) {
				Text(stringResource(R.string.connect_manually_by_address))
			}
		}

		Column(Modifier.weight(1f)) {
			PublicNotifications()
			DiscoveredServers(viewModel, Modifier.weight(1f))
			Text(
				text = "${Ephyro.NAME} ${BuildConfig.VERSION_NAME} ${BuildConfig.BUILD_TYPE}",
				fontSize = 14.sp,
				color = JellyfinTheme.colorScheme.listOverline,
				modifier = Modifier
					.padding(top = 6.dp)
					.align(Alignment.End),
			)
		}
	}
}

@Composable
private fun StoredServer(server: Server, onClick: () -> Unit, onRemove: () -> Unit, modifier: Modifier) {
	val menu = remember { StartupMenuState() }
	ServerButton(
		server = server,
		onClick = onClick,
		onLongClick = menu::open,
		modifier = modifier
			.then(with(menu) { Modifier.menuAnchor() })
			.fillMaxWidth(),
	)
	StartupMenu(
		state = menu,
		title = server.name,
		subtitle = server.address,
		entries = listOf(StartupMenuEntry(R.string.lbl_remove, R.drawable.ic_trash, onRemove)),
	)
}

@Composable
private fun DiscoveredServers(viewModel: StartupViewModel, modifier: Modifier) = Column(modifier) {
	val context = LocalContext.current
	val scope = rememberCoroutineScope()
	val servers by viewModel.discoveredServers.collectAsState()
	val discovering by viewModel.discovering.collectAsState()
	val states = remember { mutableStateMapOf<UUID, ServerAdditionState>() }

	fun connect(server: Server) {
		// One after the other, each opens its users when it is there
		if (states.values.any { it is ConnectingState }) return
		scope.launch {
			viewModel.addServer(server.address).collect { state ->
				states[server.id] = state
				if (state is ConnectedState) viewModel.pages.show(StartupPage.Users(state.id))
				if (state is UnableToConnectState) Toast.makeText(context, state.message(context), Toast.LENGTH_LONG).show()
			}
		}
	}

	Row(verticalAlignment = Alignment.CenterVertically) {
		StartupHeading(stringResource(R.string.discovered_servers_title), Modifier.weight(1f))
		if (discovering) CircularProgressIndicator(
			color = JellyfinTheme.colorScheme.onBackground,
			modifier = Modifier
				.padding(end = 6.dp)
				.size(18.dp),
		)
	}

	if (servers.isEmpty() && !discovering) Text(
		text = stringResource(R.string.discovered_servers_empty),
		fontSize = 14.sp,
		color = JellyfinTheme.colorScheme.listCaption,
		textAlign = TextAlign.Center,
		modifier = Modifier
			.padding(top = 32.dp)
			.fillMaxWidth(),
	) else LazyColumn(
		verticalArrangement = Arrangement.spacedBy(8.dp),
		contentPadding = PaddingValues(vertical = 8.dp),
	) {
		items(servers.distinctBy { it.id }, key = { it.id.toString() }) { server ->
			ServerButton(
				server = server,
				state = when (states[server.id]) {
					is ConnectingState -> ServerButtonState.CONNECTING
					is UnableToConnectState -> ServerButtonState.ERROR
					else -> ServerButtonState.DEFAULT
				},
				onClick = { connect(server) },
				modifier = Modifier.fillMaxWidth(),
			)
		}
	}
}

/** What concerns the device, nothing about a server. */
@Composable
private fun PublicNotifications() {
	val repository = koinInject<NotificationsRepository>()
	val notifications by repository.notifications.collectAsState()
	Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
		notifications.filter { it.public }.forEach { notification ->
			Text(
				text = notification.message,
				fontSize = 14.sp,
				color = JellyfinTheme.colorScheme.onBackground,
				modifier = Modifier
					.fillMaxWidth()
					.background(JellyfinTheme.colorScheme.surface, JellyfinTheme.shapes.medium)
					.padding(10.dp),
			)
		}
		// Apart from the servers below
		if (notifications.any { it.public }) Spacer(Modifier.height(8.dp))
	}
}
