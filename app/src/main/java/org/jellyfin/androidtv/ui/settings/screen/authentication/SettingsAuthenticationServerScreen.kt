package org.jellyfin.androidtv.ui.settings.screen.authentication

import android.widget.Toast
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.AuthenticationRepository
import org.jellyfin.androidtv.auth.repository.ServerRepository
import org.jellyfin.androidtv.auth.repository.ServerUserRepository
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.ProfilePicture
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.IconButtonDefaults
import org.jellyfin.androidtv.ui.base.dialog.TextInputDialog
import org.jellyfin.androidtv.ui.base.form.Checkbox
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.androidtv.wake.ServerWaker
import org.jellyfin.androidtv.wake.macAddress
import org.koin.compose.koinInject
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.UUID

@Composable
fun SettingsAuthenticationServerScreen(serverId: UUID) {
	val router = LocalRouter.current
	val lifecycleScope = LocalLifecycleOwner.current.lifecycleScope
	val serverRepository = koinInject<ServerRepository>()
	val serverUserRepository = koinInject<ServerUserRepository>()
	val authenticationRepository = koinInject<AuthenticationRepository>()

	LaunchedEffect(serverRepository) { serverRepository.loadStoredServers() }

	val server by remember(serverRepository.storedServers) {
		serverRepository.storedServers.map { it.find { server -> server.id == serverId } }
	}.collectAsState(null)

	val users = remember(server) { server?.let(serverUserRepository::getStoredServerUsers) }

	val context = LocalContext.current
	val waker = koinInject<ServerWaker>()
	var wakes by remember { mutableStateOf(waker.isOn(serverId)) }
	var mac by remember { mutableStateOf(waker.mac(serverId)) }
	var askMac by remember { mutableStateOf(false) }
	LaunchedEffect(server) { server?.let { mac = waker.findMac(it) } }

	if (askMac) TextInputDialog(
		title = stringResource(R.string.server_wake_mac),
		label = stringResource(R.string.server_wake_mac_hint),
		confirm = stringResource(R.string.lbl_ok),
		initial = mac.orEmpty(),
		onText = { text ->
			val address = macAddress(text)
			if (address == null) Toast.makeText(context, R.string.server_wake_mac_wrong, Toast.LENGTH_LONG).show()
			else {
				waker.setMac(serverId, address)
				mac = address
			}
			address != null
		},
		onClose = {
			askMac = false
			// Without the address there is nobody to wake
			if (mac == null) {
				wakes = false
				waker.setOn(serverId, false)
			}
		},
	)

	SettingsColumn(
		title = server?.name.orEmpty(),
		overline = stringResource(R.string.pref_servers_accounts),
		caption = server?.address.orEmpty(),
	) {
		if (!users.isNullOrEmpty()) {
			group(R.string.pref_accounts)

			items(users) { user ->
				ListButton(
					leadingContent = {
						ProfilePicture(
							url = authenticationRepository.getUserImageUrl(requireNotNull(server), user),
							modifier = Modifier
								.size(24.dp)
								.clip(IconButtonDefaults.Shape)
						)
					},
					headingContent = { Text(user.name) },
					captionContent = {
						val lastUsedDate = LocalDateTime.ofInstant(
							Instant.ofEpochMilli(user.lastUsed),
							ZoneId.systemDefault()
						)
						Text(
							stringResource(
								R.string.lbl_user_last_used,
								lastUsedDate.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)),
								lastUsedDate.format(DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT)),
							)
						)
					},
					onClick = {
						router.push(
							route = Routes.AUTHENTICATION_SERVER_USER,
							parameters = mapOf(
								"serverId" to user.serverId.toString(),
								"userId" to user.id.toString(),
							),
						)
					},
					modifier = Modifier.focusKey("user_${user.id}")
				)
			}
		}

		group(R.string.server_wake)

		item {
			ListButton(
				headingContent = { Text(stringResource(R.string.server_wake)) },
				captionContent = { Text(stringResource(R.string.server_wake_description)) },
				trailingContent = { Checkbox(checked = wakes) },
				onClick = {
					wakes = !wakes
					waker.setOn(serverId, wakes)
					if (wakes && mac == null) askMac = true
				},
				modifier = Modifier.focusKey("wake")
			)
		}

		item {
			ListButton(
				headingContent = { Text(stringResource(R.string.server_wake_mac)) },
				captionContent = { Text(stringResource(R.string.server_wake_mac_description)) },
				trailingContent = {
					Text(mac ?: stringResource(R.string.pin_not_set), fontSize = 13.sp, color = JellyfinTheme.colorScheme.listCaption)
				},
				onClick = { askMac = true },
				modifier = Modifier.focusKey("wake_mac")
			)
		}

		item {
			ListButton(
				headingContent = { Text(stringResource(R.string.server_wake_test)) },
				captionContent = { Text(stringResource(R.string.server_wake_test_description)) },
				onClick = {
					if (mac == null) askMac = true
					else lifecycleScope.launch {
						val sent = waker.send(serverId)
						Toast.makeText(context, if (sent) R.string.server_wake_sent else R.string.server_wake_failed, Toast.LENGTH_SHORT).show()
					}
				},
				modifier = Modifier.focusKey("wake_test")
			)
		}

		group(R.string.lbl_server)

		item {
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_delete), contentDescription = null) },
				headingContent = { Text(stringResource(R.string.lbl_remove_server)) },
				captionContent = { Text(stringResource(R.string.lbl_remove_users)) },
				onClick = {
					lifecycleScope.launch {
						serverRepository.deleteServer(server?.id ?: serverId)
						router.back()
					}
				},
				modifier = Modifier.focusKey("remove_server")
			)
		}
	}
}
