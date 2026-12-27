package org.jellyfin.androidtv.ui.playback.nextup

import android.widget.Toast
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.repository.offersWatchlist
import org.jellyfin.androidtv.data.repository.onWatchlist
import org.jellyfin.androidtv.data.service.BackgroundService
import org.jellyfin.androidtv.ui.background.AppBackground
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.LocalTextStyle
import org.jellyfin.androidtv.ui.base.ProvideTextStyle
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.composable.RemoteImage
import org.jellyfin.androidtv.ui.composable.modifier.overscan
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.tv.menu.ItemMenuHeaders
import org.jellyfin.androidtv.ui.tv.menu.runtimeText
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.apiclient.itemImages
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.ImageType
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject
import java.util.UUID

/** After a film that belongs to a series: the next part [itemId]. It waits for the user and never starts by itself. */
@Composable
fun NextFilmPartScreen(itemId: UUID) {
	val context = LocalContext.current
	val api = koinInject<ApiClient>()
	val navigationRepository = koinInject<NavigationRepository>()
	val backgroundService = koinInject<BackgroundService>()
	val viewModel = koinViewModel<NextFilmPartViewModel>()
	val film by viewModel.film.collectAsState()
	val close by viewModel.close.collectAsState()

	// Fading out after BACK the page has no say anymore
	val page = remember { navigationRepository.backStack.value.last().id }
	fun here() = navigationRepository.backStack.value.last().id == page
	fun leave() {
		if (here()) navigationRepository.leave()
	}

	LaunchedEffect(itemId) { viewModel.load(itemId) }
	LaunchedEffect(close) { if (close) leave() }
	LaunchedEffect(viewModel) { viewModel.messages.collect { Toast.makeText(context, it, Toast.LENGTH_LONG).show() } }

	val item = film ?: return
	LaunchedEffect(item.id) { backgroundService.setBackground(item) }

	Box {
		AppBackground()

		item.itemImages[ImageType.LOGO]?.let { logo ->
			RemoteImage(
				modifier = Modifier
					.align(Alignment.TopStart)
					.overscan()
					.height(75.dp),
				url = logo.getUrl(api),
				blurHash = logo.blurHash,
				aspectRatio = logo.aspectRatio ?: 1f,
			)
		}

		NextFilmPartOverlay(
			modifier = Modifier.align(Alignment.BottomCenter),
			item = item,
			onPlay = { viewModel.play(context, ::here) },
			onWatchlist = viewModel::toggleWatchlist,
			onDone = ::leave,
		)
	}
}

@Composable
private fun NextFilmPartOverlay(
	item: BaseItemDto,
	onPlay: () -> Unit,
	onWatchlist: () -> Unit,
	onDone: () -> Unit,
	modifier: Modifier = Modifier,
) = ProvideTextStyle(JellyfinTheme.typography.default.copy(color = Color.White)) {
	val api = koinInject<ApiClient>()
	val initialFocus = remember { FocusRequester() }
	LaunchedEffect(initialFocus) { initialFocus.requestFocus() }

	Row(
		horizontalArrangement = Arrangement.spacedBy(16.dp),
		modifier = modifier
			.overscan()
			.fillMaxWidth(),
	) {
		item.itemImages[ImageType.PRIMARY]?.let { poster ->
			RemoteImage(
				modifier = Modifier
					.align(Alignment.Bottom)
					.height(180.dp)
					.aspectRatio(poster.aspectRatio ?: POSTER_RATIO)
					.clip(JellyfinTheme.shapes.extraSmall),
				url = poster.getUrl(api),
				blurHash = poster.blurHash,
				aspectRatio = poster.aspectRatio ?: POSTER_RATIO,
			)
		}

		Column(
			modifier = Modifier
				.align(Alignment.Bottom)
				.weight(1f),
			horizontalAlignment = Alignment.End,
		) {
			Text(
				text = stringResource(R.string.next_film_part),
				style = LocalTextStyle.current.copy(fontSize = 16.sp),
			)
			Text(
				text = item.name.orEmpty(),
				style = LocalTextStyle.current.copy(fontSize = 34.sp),
				overflow = TextOverflow.Ellipsis,
				maxLines = 1,
			)
			ItemMenuHeaders.subtitle(item, LocalContext.current::runtimeText)?.let { text ->
				Spacer(Modifier.height(4.dp))
				Text(text = text, style = LocalTextStyle.current.copy(fontSize = 16.sp))
			}

			// Stays while the page is open: taken off the list, a seen film would lose the button under the focus
			val offersWatchlist = remember(item.id) { item.offersWatchlist() }
			Row(
				horizontalArrangement = Arrangement.spacedBy(8.dp),
				modifier = Modifier
					.padding(top = 16.dp)
					.focusRestorer(initialFocus)
					.focusGroup(),
			) {
				Button(onClick = onPlay, modifier = Modifier.focusRequester(initialFocus)) { Text(stringResource(R.string.lbl_play)) }
				if (offersWatchlist) {
					val text = if (item.userData.onWatchlist) R.string.watchlist_marked else R.string.watchlist_mark
					Button(onClick = onWatchlist) { Text(stringResource(text)) }
				}
				Button(onClick = onDone) { Text(stringResource(R.string.next_film_part_done)) }
			}
		}
	}
}

private const val POSTER_RATIO = 2f / 3f
