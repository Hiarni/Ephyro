package org.jellyfin.androidtv.ui.settings.screen.backup

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.preference.SettingsBackup
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.koin.compose.koinInject
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.system.exitProcess

/** Saves the settings to the account on the server and takes them over from there. */
@Composable
fun SettingsBackupScreen() {
	val context = LocalContext.current
	val backup = koinInject<SettingsBackup>()
	val scope = rememberCoroutineScope()
	var state by remember { mutableStateOf<SettingsBackup.Result?>(null) }
	var busy by remember { mutableStateOf(false) }
	var saved by remember { mutableStateOf(false) }
	var confirm by remember { mutableStateOf(false) }

	LaunchedEffect(backup) { state = backup.info() }

	fun run(block: suspend () -> Unit) {
		if (busy) return
		busy = true
		scope.launch {
			try {
				block()
			} finally {
				busy = false
			}
		}
	}

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.settings).uppercase()) },
				headingContent = { Text(stringResource(R.string.pref_backup)) },
				captionContent = { Text(stringResource(R.string.pref_backup_description)) },
			)
		}

		item {
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_upload), contentDescription = null) },
				headingContent = { Text(stringResource(R.string.pref_backup_save)) },
				captionContent = {
					Text(if (saved) stringResource(R.string.pref_backup_saved) else stateLabel(state))
				},
				onClick = {
					run {
						confirm = false
						saved = false
						state = backup.save(Build.MODEL).also { saved = it is SettingsBackup.Result.Done }
					}
				},
				modifier = Modifier.focusKey("backup_save", initialFocus = true),
			)
		}

		val current = state
		if (current is SettingsBackup.Result.Done || current == SettingsBackup.Result.Newer) item {
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_download), contentDescription = null) },
				headingContent = { Text(stringResource(R.string.pref_backup_restore)) },
				captionContent = {
					Text(
						when {
							current == SettingsBackup.Result.Newer -> stringResource(R.string.pref_backup_newer)
							confirm -> stringResource(R.string.pref_backup_restore_confirm)
							else -> stringResource(R.string.pref_backup_restore_description)
						}
					)
				},
				onClick = {
					if (!confirm) confirm = true
					else run {
						val result = backup.restore()
						if (result is SettingsBackup.Result.Done) context.restartApp()
						confirm = false
						state = result
					}
				},
				modifier = Modifier.focusKey("backup_restore"),
			)
		}
	}
}

@Composable
private fun stateLabel(state: SettingsBackup.Result?): String = when (state) {
	null -> stringResource(R.string.loading)
	is SettingsBackup.Result.Done -> {
		val time = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
			.format(state.info.saved.atZone(ZoneId.systemDefault()))
		stringResource(R.string.pref_backup_last, time, state.info.device)
	}

	SettingsBackup.Result.Failed -> stringResource(R.string.pref_backup_failed)
	SettingsBackup.Result.None, SettingsBackup.Result.Newer -> stringResource(R.string.pref_backup_none)
}

/** The settings are read once when the app starts. */
private fun Context.restartApp() {
	val launch = packageManager.getLeanbackLaunchIntentForPackage(packageName) ?: packageManager.getLaunchIntentForPackage(packageName)
	launch?.component?.let { startActivity(Intent.makeRestartActivityTask(it)) }
	exitProcess(0)
}
