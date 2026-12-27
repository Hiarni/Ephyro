package org.jellyfin.androidtv.ui.settings.composable

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.form.Checkbox
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.navigation.LocalRouter
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.compat.rememberPreference
import org.jellyfin.preference.Preference
import org.koin.compose.koinInject

/** Opens the page at [route]. [caption] says what is chosen there, on one line. */
@Composable
fun SettingsLink(
	@StringRes title: Int,
	route: String,
	caption: String? = null,
	@DrawableRes icon: Int? = null,
	trailingContent: (@Composable () -> Unit)? = null,
) {
	val router = LocalRouter.current
	ListButton(
		leadingContent = icon?.let { { Icon(painterResource(it), contentDescription = null) } },
		headingContent = { Text(stringResource(title)) },
		captionContent = caption?.takeIf { it.isNotBlank() }?.let { { Text(it, maxLines = 1, overflow = TextOverflow.Ellipsis) } },
		trailingContent = trailingContent,
		onClick = { router.push(route) },
		modifier = Modifier.focusKey(route),
	)
}

/** Turns [preference] on and off. */
@Composable
fun SettingsSwitch(preference: Preference<Boolean>, @StringRes title: Int, @StringRes description: Int? = null) {
	var checked by rememberPreference(koinInject<UserPreferences>(), preference)
	ListButton(
		headingContent = { Text(stringResource(title)) },
		captionContent = description?.let { { Text(stringResource(it)) } },
		trailingContent = { Checkbox(checked = checked) },
		onClick = { checked = !checked },
		modifier = Modifier.focusKey(preference.key),
	)
}
