package org.jellyfin.androidtv.ui.settings.screen.about

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Intent
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import org.jellyfin.androidtv.Ephyro
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.Icon
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.list.ListButton
import org.jellyfin.androidtv.ui.base.list.ListSection
import org.jellyfin.androidtv.ui.navigation.focus.focusKey
import org.jellyfin.androidtv.ui.settings.composable.SettingsColumn
import org.jellyfin.androidtv.ui.settings.util.copyAction
import timber.log.Timber

/** The pages of the project on GitHub. The codes are drawn from the same addresses. */
private enum class GitHubPage(
	val path: String,
	@StringRes val title: Int,
	@StringRes val caption: Int,
	@DrawableRes val icon: Int,
	@DrawableRes val code: Int,
) {
	REPOSITORY("", R.string.github_repository, R.string.github_repository_caption, R.drawable.ic_github, R.drawable.qr_github_repository),
	RELEASES("/releases", R.string.github_releases, R.string.github_releases_caption, R.drawable.ic_download, R.drawable.qr_github_releases),
	ISSUES("/issues", R.string.github_issues, R.string.github_issues_caption, R.drawable.ic_error, R.drawable.qr_github_issues),
	LICENSE("/blob/main/LICENSE", R.string.github_license, R.string.github_license_caption, R.drawable.ic_guide, R.drawable.qr_github_license),
	;

	val url get() = "${Ephyro.REPOSITORY_URL}$path"
}

/** Ephyro on GitHub: few TVs have a browser, so the code of the focused entry is there for the phone. */
@Composable
fun SettingsGitHubScreen() {
	val context = LocalContext.current
	var focused by rememberSaveable { mutableStateOf(GitHubPage.REPOSITORY) }

	SettingsColumn {
		item {
			ListSection(
				overlineContent = { Text(stringResource(R.string.settings).uppercase()) },
				headingContent = { Text(stringResource(R.string.pref_github)) },
				captionContent = { Text(stringResource(R.string.github_scan)) },
			)
		}

		item {
			Row(
				horizontalArrangement = Arrangement.spacedBy(16.dp),
				verticalAlignment = Alignment.CenterVertically,
				modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
			) {
				Image(
					painter = painterResource(focused.code),
					contentDescription = focused.url,
					modifier = Modifier.size(132.dp).clip(RoundedCornerShape(8.dp)),
				)
				Text(focused.url.removePrefix("https://"), color = JellyfinTheme.colorScheme.listCaption)
			}
		}

		items(GitHubPage.entries) { page ->
			val copy = copyAction(ClipData.newPlainText(stringResource(page.title), page.url))
			ListButton(
				leadingContent = { Icon(painterResource(page.icon), contentDescription = null) },
				headingContent = { Text(stringResource(page.title)) },
				captionContent = { Text(stringResource(page.caption)) },
				onClick = {
					try {
						context.startActivity(Intent(Intent.ACTION_VIEW, page.url.toUri()))
					} catch (error: ActivityNotFoundException) {
						Timber.i(error, "No browser, copying the address instead")
						copy()
					}
				},
				modifier = Modifier
					.focusKey("github_${page.name}", initialFocus = page == GitHubPage.REPOSITORY)
					.onFocusChanged { if (it.isFocused) focused = page }
			)
		}
	}
}
