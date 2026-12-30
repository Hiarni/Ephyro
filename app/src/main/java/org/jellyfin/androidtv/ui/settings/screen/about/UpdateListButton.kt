package org.jellyfin.androidtv.ui.settings.screen.about

import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.update.UpdateState
import org.jellyfin.androidtv.update.Updater
import kotlin.math.roundToInt

/** One row in the about screen: searches, offers, downloads and installs updates. */
@Composable
fun UpdateListButton() {
	val context = LocalContext.current
	val scope = rememberCoroutineScope()
	val state by Updater.state.collectAsState()

	LaunchedEffect(Unit) { Updater.restore(context) }
	LaunchedEffect(state is UpdateState.Installing) { Updater.awaitStale() }

	val check = stringResource(R.string.update_check)
	val (heading, caption) = if (!Updater.supported) check to stringResource(R.string.update_debug) else when (val s = state) {
		UpdateState.Idle -> check to null
		is UpdateState.Checking -> s.info?.let { stringResource(R.string.update_available, it.version) to stringResource(R.string.update_checking) }
			?: (stringResource(R.string.update_checking) to null)
		UpdateState.UpToDate -> check to stringResource(R.string.update_up_to_date)
		is UpdateState.Available -> {
			val size = stringResource(R.string.update_available_caption, Formatter.formatShortFileSize(context, s.info.size))
			val notes = Updater.notesFor(s.info).take(3)
			stringResource(R.string.update_available, s.info.version) to (listOf(size) + notes).joinToString(" · ")
		}

		is UpdateState.Downloading -> stringResource(R.string.update_downloading, s.info.version, (s.progress * 100).roundToInt()) to null
		is UpdateState.Installing -> stringResource(R.string.update_installing) to null
		is UpdateState.Failed -> (s.info?.let { stringResource(R.string.update_available, it.version) } ?: check) to stringResource(s.message)
	}

	ListButton(
		leadingContent = { Icon(painterResource(R.drawable.ic_update), contentDescription = null) },
		headingContent = { Text(heading) },
		captionContent = caption?.let { { Text(it) } },
		enabled = Updater.supported,
		onClick = {
			// An install prompt that was left without an answer is offered again
			Updater.releaseStale()
			scope.launch {
				if (Updater.available != null) Updater.install(context)
				else Updater.check(context)
			}
		},
		modifier = Modifier.focusKey("update"),
	)
}
