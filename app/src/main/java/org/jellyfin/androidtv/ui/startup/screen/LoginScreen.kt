package org.jellyfin.androidtv.ui.startup.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.model.AuthenticatingState
import org.jellyfin.androidtv.auth.model.PendingQuickConnectState
import org.jellyfin.androidtv.auth.model.UnavailableQuickConnectState
import org.jellyfin.androidtv.data.service.BackgroundService
import org.jellyfin.androidtv.ui.base.CircularProgressIndicator
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.LocalTextStyle
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.composable.modifier.overscan
import org.jellyfin.androidtv.ui.startup.StartupPage
import org.jellyfin.androidtv.ui.startup.UserLoginViewModel
import org.jellyfin.androidtv.ui.startup.composable.StartupFieldState
import org.jellyfin.androidtv.ui.startup.composable.StartupTextField
import org.koin.compose.koinInject

/** How many digits of a Quick Connect code stand together: "420 420". */
private const val CODE_GROUP = 3

fun formatQuickConnectCode(code: String) = code.chunked(CODE_GROUP).joinToString(" ")

/** Signs in with a Quick Connect code or a password at the left, the picture of the server stays visible at the right. */
@Composable
fun LoginScreen(viewModel: UserLoginViewModel, page: StartupPage.Login, onCancel: () -> Unit) {
	val background = koinInject<BackgroundService>()
	val server by viewModel.server.collectAsState()
	val quickConnectState by viewModel.quickConnectState.collectAsState()
	val quickConnectAvailable = quickConnectState != UnavailableQuickConnectState
	var wantsPassword by rememberSaveable { mutableStateOf(false) }
	val password = wantsPassword || !quickConnectAvailable
	val switchFocus = remember { FocusRequester() }

	DisposableEffect(page) {
		viewModel.start(page.serverId)
		onDispose { viewModel.cancel() }
	}
	LaunchedEffect(server) {
		server?.let(background::setBackground) ?: background.clearBackgrounds()
	}
	LaunchedEffect(password) {
		// The password form takes the focus itself
		if (!password) switchFocus.requestFocus()
	}

	Column(
		modifier = Modifier
			.fillMaxWidth(0.5f)
			.fillMaxHeight()
			.background(colorResource(R.color.black_transparent_light))
			.overscan()
	) {
		StartupTitle(stringResource(R.string.lbl_sign_in))
		Text(
			text = stringResource(R.string.login_connect_to, server?.name ?: "Jellyfin"),
			fontSize = 14.sp,
			color = JellyfinTheme.colorScheme.listCaption,
			modifier = Modifier.padding(top = 4.dp, bottom = 16.dp),
		)

		Box(Modifier.weight(1f)) {
			if (password) PasswordForm(viewModel, page.username)
			else QuickConnect(viewModel)
		}

		Row(
			horizontalArrangement = Arrangement.spacedBy(8.dp),
			verticalAlignment = Alignment.CenterVertically,
			modifier = Modifier.padding(top = 16.dp),
		) {
			if (!password || quickConnectAvailable) Button(
				onClick = {
					viewModel.clearError()
					wantsPassword = !password
				},
				modifier = Modifier.focusRequester(switchFocus),
			) {
				Text(stringResource(if (password) R.string.action_use_quickconnect else R.string.action_use_password))
			}
			Button(onClick = onCancel) { Text(stringResource(R.string.btn_cancel)) }
		}
	}
}

@Composable
private fun QuickConnect(viewModel: UserLoginViewModel) = Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
	val state by viewModel.quickConnectState.collectAsState()
	val loginState by viewModel.loginState.collectAsState()
	val color = JellyfinTheme.colorScheme.onBackground

	Text(stringResource(R.string.login_quickconnect_step_1), fontSize = 14.sp, color = color)
	Text(stringResource(R.string.login_quickconnect_step_2), fontSize = 14.sp, color = color)
	Text(stringResource(R.string.login_quickconnect_step_3), fontSize = 14.sp, color = color)

	Box(contentAlignment = Alignment.CenterStart, modifier = Modifier.height(64.dp)) {
		when (val current = state) {
			is PendingQuickConnectState -> Text(
				text = formatQuickConnectCode(current.code),
				style = LocalTextStyle.current.copy(fontSize = 48.sp, color = color, textDirection = TextDirection.Ltr),
			)

			else -> CircularProgressIndicator(color = color, modifier = Modifier.size(32.dp))
		}
	}

	loginState.message()?.let { Text(it, fontSize = 14.sp, color = color) }
}

@Composable
private fun PasswordForm(viewModel: UserLoginViewModel, knownUsername: String?) = Column {
	val loginState by viewModel.loginState.collectAsState()
	val keyboard = LocalSoftwareKeyboardController.current
	val username = rememberTextFieldState(knownUsername.orEmpty())
	// Not kept anywhere else than here
	val password = remember { TextFieldState() }
	val usernameField = remember { StartupFieldState() }
	val passwordField = remember { StartupFieldState() }
	var nameMissing by remember { mutableStateOf(false) }

	fun login() {
		if (loginState == AuthenticatingState) return
		keyboard?.hide()
		nameMissing = username.text.isBlank()
		if (!nameMissing) viewModel.login(username.text.toString(), password.text.toString())
	}

	LaunchedEffect(Unit) { (if (knownUsername == null) usernameField else passwordField).requestFocus() }

	StartupTextField(
		state = username,
		label = stringResource(R.string.input_username),
		imeAction = ImeAction.Next,
		onImeAction = passwordField::type,
		field = usernameField,
		autofill = ContentType.Username,
		enabled = knownUsername == null,
	)
	StartupTextField(
		state = password,
		label = stringResource(R.string.input_password),
		imeAction = ImeAction.Done,
		onImeAction = ::login,
		modifier = Modifier.padding(top = 16.dp),
		field = passwordField,
		keyboardType = KeyboardType.Password,
		autofill = ContentType.Password,
		secret = true,
	)
	Row(
		horizontalArrangement = Arrangement.spacedBy(16.dp),
		verticalAlignment = Alignment.CenterVertically,
		modifier = Modifier.padding(top = 16.dp),
	) {
		Button(onClick = ::login) { Text(stringResource(R.string.action_login)) }
		Text(
			text = if (nameMissing) stringResource(R.string.login_username_field_empty) else loginState.message().orEmpty(),
			fontSize = 14.sp,
			color = JellyfinTheme.colorScheme.onBackground,
		)
	}
}
