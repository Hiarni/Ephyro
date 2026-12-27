package org.jellyfin.androidtv.ui.settings.screen.about

import android.content.ClipData
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import org.jellyfin.androidtv.BuildConfig
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.Routes
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.androidtv.ui.settings.util.copyAction

@Composable
fun SettingsAboutScreen(launchedFromLogin: Boolean = false) {
	val router = LocalRouter.current

	SettingsColumn(
		title = stringResource(R.string.pref_about_title),
		overline = stringResource(if (launchedFromLogin) R.string.pref_servers_accounts else R.string.settings),
	) {
		if (!launchedFromLogin) item { UpdateListButton() }

		item {
			val heading = stringResource(R.string.about_version)
			val caption = "${org.jellyfin.androidtv.Ephyro.NAME} ${BuildConfig.VERSION_NAME} ${BuildConfig.BUILD_TYPE}"
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_ephyro), contentDescription = null) },
				headingContent = { Text(heading) },
				captionContent = { Text(caption) },
				onClick = copyAction(ClipData.newPlainText(heading, caption)),
				modifier = Modifier.focusKey("version")
			)
		}

		item {
			val heading = stringResource(R.string.pref_device_model)
			val caption = "${Build.MANUFACTURER} ${Build.MODEL}"
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_tv), contentDescription = null) },
				headingContent = { Text(heading) },
				captionContent = { Text(caption) },
				onClick = copyAction(ClipData.newPlainText(heading, caption)),
				modifier = Modifier.focusKey("device_model")
			)
		}

		item {
			val heading = stringResource(R.string.about_based_on)
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_ephyro), contentDescription = null) },
				headingContent = { Text(heading) },
				captionContent = { Text(stringResource(R.string.about_based_on_caption)) },
				onClick = copyAction(ClipData.newPlainText(heading, org.jellyfin.androidtv.Ephyro.UPSTREAM_URL)),
				modifier = Modifier.focusKey("based_on")
			)
		}

		if (!launchedFromLogin) {
			item {
				ListButton(
					leadingContent = { Icon(painterResource(R.drawable.ic_github), contentDescription = null) },
					headingContent = { Text(stringResource(R.string.pref_github)) },
					captionContent = { Text(stringResource(R.string.pref_github_caption)) },
					onClick = { router.push(Routes.GITHUB) },
					modifier = Modifier.focusKey(Routes.GITHUB)
				)
			}

			item {
				ListButton(
					leadingContent = { Icon(painterResource(R.drawable.ic_error), contentDescription = null) },
					headingContent = { Text(stringResource(R.string.pref_telemetry_category)) },
					onClick = { router.push(Routes.TELEMETRY) },
					modifier = Modifier.focusKey(Routes.TELEMETRY)
				)
			}
		}

		item {
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_guide), contentDescription = null) },
				headingContent = { Text(stringResource(R.string.licenses_link)) },
				onClick = { router.push(Routes.LICENSES) },
				modifier = Modifier.focusKey(Routes.LICENSES)
			)
		}

		if (!launchedFromLogin) item {
			ListButton(
				leadingContent = { Icon(painterResource(R.drawable.ic_flask), contentDescription = null) },
				headingContent = { Text(stringResource(R.string.pref_developer_link)) },
				onClick = { router.push(Routes.DEVELOPER) },
				modifier = Modifier.focusKey(Routes.DEVELOPER)
			)
		}
	}
}
