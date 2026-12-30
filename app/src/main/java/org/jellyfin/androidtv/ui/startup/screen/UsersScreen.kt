package org.jellyfin.androidtv.ui.startup.screen

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.model.ApiClientErrorLoginState
import org.jellyfin.androidtv.auth.model.AuthenticatedState
import org.jellyfin.androidtv.auth.model.AuthenticatingState
import org.jellyfin.androidtv.auth.model.LoginState
import org.jellyfin.androidtv.auth.model.PrivateUser
import org.jellyfin.androidtv.auth.model.RequireSignInState
import org.jellyfin.androidtv.auth.model.Server
import org.jellyfin.androidtv.auth.model.ServerUnavailableState
import org.jellyfin.androidtv.auth.model.ServerVersionNotSupported
import org.jellyfin.androidtv.auth.model.User
import org.jellyfin.androidtv.auth.repository.ServerRepository
import org.jellyfin.androidtv.data.service.BackgroundService
import org.jellyfin.androidtv.ui.base.Icon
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
import org.jellyfin.androidtv.ui.startup.composable.USER_CARD_ZOOM
import org.jellyfin.androidtv.ui.startup.composable.UserCard
import org.jellyfin.androidtv.ui.startup.composable.rememberListFocus
import org.jellyfin.androidtv.ui.tv.details.SummaryDialog
import org.jellyfin.androidtv.util.MarkdownRenderer
import org.koin.compose.koinInject
import kotlinx.coroutines.cancelAndJoin
import org.jellyfin.androidtv.ui.base.dialog.PinDialog
import java.util.UUID

private val ActionsWidth = 500.dp

/** "Who is watching?": the users of a server, to sign in with one press if this device knows them. */
@Composable
fun UsersScreen(viewModel: StartupViewModel, serverId: UUID) {
	val servers by viewModel.storedServers.collectAsState()
	val server = servers.firstOrNull { it.id == serverId }
	if (server == null) {
		// It was removed
		LaunchedEffect(Unit) { viewModel.pages.replace(StartupPage.Servers) }
		return
	}

	val background = koinInject<BackgroundService>()
	val lifecycle = LocalLifecycleOwner.current.lifecycle
	LaunchedEffect(lifecycle, serverId) {
		lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
			background.clearBackgrounds()
			viewModel.loadUsers(server)
			viewModel.updateServer(server)
		}
	}

	val known by viewModel.users.collectAsState()
	val users = known?.takeIf { it.serverId == serverId }?.users
	val list = rememberLazyListState()
	val focus = rememberListFocus(users?.map { it.id.toString() }, list)

	val context = LocalContext.current
	val scope = rememberCoroutineScope()
	var signingIn by remember { mutableStateOf<Pair<UUID, Job>?>(null) }
	fun signIn(user: User) {
		val before = signingIn
		if (before != null && before.second.isActive && before.first == user.id) return
		signingIn = user.id to scope.launch {
			// The last choice counts. Ended first: a sign in that is given up closes the session behind it
			before?.second?.cancelAndJoin()
			viewModel.authenticate(server, user).collect { state ->
				if (state == RequireSignInState) viewModel.pages.show(StartupPage.Login(server.id, user.name))
				state.failure(context)?.let { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
			}
		}
	}

	/** A sign in still on its way would bring the account back. */
	fun afterSignIn(block: () -> Unit) {
		scope.launch {
			signingIn?.second?.cancelAndJoin()
			block()
		}
	}

	var asking by remember { mutableStateOf<User?>(null) }
	fun choose(user: User) {
		if (viewModel.asksPin(user)) asking = user else signIn(user)
	}

	// Who is signed in by itself is asked without being chosen
	val locked by viewModel.lockedAccount.collectAsState()
	LaunchedEffect(locked, users) {
		val account = locked?.takeIf { it.serverId == serverId } ?: return@LaunchedEffect
		if (asking == null) asking = users?.firstOrNull { it.id == account.userId && viewModel.asksPin(it) }
	}
	asking?.let { user ->
		fun close() {
			viewModel.forgetLockedAccount()
			asking = null
		}

		val wrong = stringResource(R.string.pin_wrong)
		PinDialog(
			title = stringResource(R.string.pin_of, user.name),
			onPin = { pin ->
				if (!viewModel.isPin(user, pin)) return@PinDialog wrong
				close()
				signIn(user)
				null
			},
			onClose = ::close,
			alternative = stringResource(R.string.pin_forgotten),
			onAlternative = {
				close()
				viewModel.pages.show(StartupPage.Login(server.id, user.name))
			},
		)
	}

	Column(
		horizontalAlignment = Alignment.CenterHorizontally,
		modifier = Modifier
			.fillMaxSize()
			.then(with(focus) { Modifier.listFocusPage() })
	) {
		ServerNotice(server)
		StartupHeading(stringResource(R.string.who_is_watching))

		Box(
			contentAlignment = Alignment.Center,
			modifier = Modifier
				.fillMaxWidth()
				.height(170.dp)
		) {
			if (users?.isEmpty() == true) Text(
				text = stringResource(R.string.no_user_warning),
				fontSize = 14.sp,
				color = JellyfinTheme.colorScheme.onBackground,
				textAlign = TextAlign.Center,
			) else LazyRow(
				state = list,
				horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
				contentPadding = PaddingValues(horizontal = 48.dp),
				modifier = Modifier.fillMaxWidth(),
			) {
				items(users.orEmpty(), key = { it.id.toString() }) { user ->
					UserEntry(
						user = user,
						image = viewModel.getUserImage(server, user),
						onClick = { choose(user) },
						onSignOut = { afterSignIn { viewModel.signOut(server, user) } },
						onRemove = { afterSignIn { viewModel.removeUser(server, it) } },
						modifier = with(focus) { Modifier.listFocusEntry(user.id.toString()) },
					)
				}
			}
		}

		Row(
			horizontalArrangement = Arrangement.spacedBy(16.dp),
			verticalAlignment = Alignment.CenterVertically,
			modifier = Modifier
				.width(ActionsWidth)
				.padding(8.dp),
		) {
			Button(
				onClick = { viewModel.pages.show(StartupPage.Login(server.id, null)) },
				modifier = Modifier
					.height(51.dp)
					.focusRequester(focus.fallback),
			) {
				Icon(
					imageVector = ImageVector.vectorResource(R.drawable.ic_user_add),
					contentDescription = null,
					modifier = Modifier.size(24.dp),
				)
				Spacer(Modifier.width(8.dp))
				Text(stringResource(R.string.add_user))
			}
			ServerButton(
				server = server,
				state = ServerButtonState.EDIT,
				onClick = { viewModel.pages.show(StartupPage.Servers) },
				modifier = Modifier.weight(1f),
			)
		}

		server.loginDisclaimer?.takeIf { it.isNotBlank() }?.let { Disclaimer(it) }
	}
}

private fun LoginState.failure(context: Context): String? = when (this) {
	AuthenticatingState, AuthenticatedState, RequireSignInState -> null
	ServerUnavailableState, is ApiClientErrorLoginState -> context.getString(R.string.server_connection_failed)
	is ServerVersionNotSupported -> context.getString(
		R.string.server_issue_outdated_version,
		server.version,
		ServerRepository.recommendedServerVersion.toString(),
	)
}

@Composable
private fun UserEntry(
	user: User,
	image: String?,
	onClick: () -> Unit,
	onSignOut: () -> Unit,
	onRemove: (PrivateUser) -> Unit,
	modifier: Modifier,
) {
	val menu = remember { StartupMenuState() }
	UserCard(
		name = user.name,
		image = image,
		locked = user is PrivateUser && user.hasPin && user.accessToken != null,
		onClick = onClick,
		onLongClick = { menu.open(USER_CARD_ZOOM) },
		modifier = modifier.then(with(menu) { Modifier.menuAnchor(USER_CARD_ZOOM) }),
	)
	// Only users this device knows can be signed out or removed
	if (user is PrivateUser) StartupMenu(
		state = menu,
		title = user.name,
		subtitle = null,
		entries = listOfNotNull(
			StartupMenuEntry(R.string.lbl_sign_out, R.drawable.ic_logout, onSignOut).takeIf { user.accessToken != null },
			StartupMenuEntry(R.string.lbl_remove, R.drawable.ic_trash) { onRemove(user) },
		),
	)
}

/** Why the server will not work, if it is too old or not set up yet. */
@Composable
private fun ServerNotice(server: Server) {
	val text = when {
		!server.versionSupported -> stringResource(
			R.string.server_unsupported_notification,
			server.version.orEmpty(),
			ServerRepository.recommendedServerVersion.toString(),
		)

		!server.setupCompleted -> stringResource(R.string.server_setup_incomplete)
		else -> return
	}
	Text(
		text = text,
		fontSize = 14.sp,
		color = Color.White,
		textAlign = TextAlign.Center,
		modifier = Modifier
			.padding(start = 27.dp, end = 27.dp, bottom = 16.dp)
			.fillMaxWidth()
			.background(colorResource(R.color.red_gradient_end), JellyfinTheme.shapes.medium)
			.padding(16.dp),
	)
}

/** The notice of the server; three lines, OK shows all of it if there is more. */
@Composable
private fun Disclaimer(markdown: String) {
	val renderer = koinInject<MarkdownRenderer>()
	val text = remember(markdown) { renderer.toAnnotatedString(markdown) }
	var ellipsized by remember(text) { mutableStateOf(false) }
	var open by remember { mutableStateOf(false) }
	val interactionSource = remember { MutableInteractionSource() }
	val focused by interactionSource.collectIsFocusedAsState()

	Text(
		text = text,
		fontSize = 14.sp,
		color = JellyfinTheme.colorScheme.onBackground,
		textAlign = TextAlign.Center,
		maxLines = 3,
		overflow = TextOverflow.Ellipsis,
		onTextLayout = { ellipsized = it.hasVisualOverflow },
		modifier = Modifier
			.width(ActionsWidth)
			.clickable(interactionSource, indication = null, enabled = ellipsized) { open = true }
			.background(if (focused) JellyfinTheme.colorScheme.listButtonFocused else Color.Transparent, JellyfinTheme.shapes.small)
			.padding(8.dp),
	)
	if (open) SummaryDialog(text, onClose = { open = false })
}
