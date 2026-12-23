package org.jellyfin.androidtv.ui.startup.screen

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.model.ConnectedState
import org.jellyfin.androidtv.auth.model.ConnectingState
import org.jellyfin.androidtv.auth.model.UnableToConnectState
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.composable.modifier.overscan
import org.jellyfin.androidtv.ui.startup.StartupPage
import org.jellyfin.androidtv.ui.startup.StartupViewModel
import org.jellyfin.androidtv.ui.startup.composable.StartupFieldState
import org.jellyfin.androidtv.ui.startup.composable.StartupTextField

/** Asks for the address of a server and tries it. */
@Composable
fun ServerAddScreen(viewModel: StartupViewModel) {
	val context = LocalContext.current
	val scope = rememberCoroutineScope()
	val keyboard = LocalSoftwareKeyboardController.current
	val address = rememberTextFieldState()
	val addressField = remember { StartupFieldState() }
	var connecting by remember { mutableStateOf(false) }
	var message by remember { mutableStateOf("") }

	fun connect() {
		if (connecting) return
		keyboard?.hide()
		val input = address.text.toString().trim()
		if (input.isEmpty()) {
			message = context.getString(R.string.server_field_empty)
			return
		}

		connecting = true
		scope.launch {
			viewModel.addServer(input).collect { state ->
				when (state) {
					is ConnectingState -> message = context.getString(R.string.server_connecting, state.address)
					is UnableToConnectState -> {
						connecting = false
						message = state.message(context)
					}

					is ConnectedState -> viewModel.pages.replace(StartupPage.Users(state.id))
				}
			}
		}
	}

	LaunchedEffect(Unit) { addressField.requestFocus() }

	Column(
		modifier = Modifier
			.fillMaxWidth(0.5f)
			.fillMaxHeight()
			.overscan()
	) {
		StartupTitle(stringResource(R.string.lbl_enter_server_address))
		StartupTextField(
			state = address,
			label = stringResource(R.string.lbl_valid_server_address),
			keyboardType = KeyboardType.Uri,
			imeAction = ImeAction.Done,
			onImeAction = ::connect,
			modifier = Modifier.padding(top = 16.dp),
			field = addressField,
		)
		// Stays focusable while it connects, the focus would be lost
		Button(onClick = ::connect, modifier = Modifier.padding(top = 16.dp)) {
			Text(stringResource(R.string.action_connect))
		}
		Text(
			text = message,
			fontSize = 14.sp,
			color = JellyfinTheme.colorScheme.onBackground,
			modifier = Modifier.padding(top = 16.dp),
		)
	}
}
