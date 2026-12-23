package org.jellyfin.androidtv.ui.startup.screen

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.model.ApiClientErrorLoginState
import org.jellyfin.androidtv.auth.model.AuthenticatedState
import org.jellyfin.androidtv.auth.model.AuthenticatingState
import org.jellyfin.androidtv.auth.model.LoginState
import org.jellyfin.androidtv.auth.model.RequireSignInState
import org.jellyfin.androidtv.auth.model.ServerUnavailableState
import org.jellyfin.androidtv.auth.model.ServerVersionNotSupported
import org.jellyfin.androidtv.auth.model.UnableToConnectState
import org.jellyfin.androidtv.auth.repository.ServerRepository
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.util.getSummary

/** Above a list. */
@Composable
fun StartupHeading(text: String, modifier: Modifier = Modifier) = Text(
	text = text,
	fontSize = 20.sp,
	color = JellyfinTheme.colorScheme.onBackground,
	modifier = modifier,
)

/** The name of a page that asks for something. */
@Composable
fun StartupTitle(text: String, modifier: Modifier = Modifier) = Text(
	text = text,
	fontSize = 40.sp,
	fontFamily = FontFamily.SansSerif,
	fontWeight = FontWeight.Light,
	color = JellyfinTheme.colorScheme.onBackground,
	modifier = modifier,
)

/** The addresses that were tried and what was wrong with each. */
fun UnableToConnectState.message(context: Context): String = context.getString(
	R.string.server_connection_failed_candidates,
	addressCandidates
		.map { (address, issues) -> "$address - ${issues.getSummary(context)}" }
		.joinToString(prefix = "\n", separator = "\n")
)

/** What to tell while signing in, null for nothing. */
@Composable
fun LoginState?.message(): String? = when (this) {
	is ServerVersionNotSupported -> stringResource(
		R.string.server_issue_outdated_version,
		server.version.orEmpty(),
		ServerRepository.recommendedServerVersion.toString(),
	)

	AuthenticatingState -> stringResource(R.string.login_authenticating)
	RequireSignInState -> stringResource(R.string.login_invalid_credentials)
	ServerUnavailableState,
	is ApiClientErrorLoginState -> stringResource(R.string.login_server_unavailable)
	// The home screen opens by itself
	AuthenticatedState, null -> null
}
