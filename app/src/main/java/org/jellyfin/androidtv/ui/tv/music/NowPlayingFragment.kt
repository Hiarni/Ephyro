package org.jellyfin.androidtv.ui.tv.music

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.compose.content
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.composable.modifier.drawFade
import org.jellyfin.androidtv.ui.itemhandling.ItemMenuAction
import org.jellyfin.androidtv.ui.itemhandling.ItemMenuModel
import org.jellyfin.androidtv.ui.itemhandling.audioState
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.playback.MediaManager
import org.jellyfin.androidtv.ui.tv.card.CardListStyle
import org.jellyfin.androidtv.ui.tv.card.CardModelFactory
import org.jellyfin.androidtv.ui.tv.card.ProvideCardEnvironment
import org.jellyfin.androidtv.ui.tv.focus.FocusAnchor
import org.jellyfin.androidtv.ui.tv.focus.anchorKeys
import org.jellyfin.androidtv.ui.tv.focus.rememberFocusAnchorHost
import org.jellyfin.androidtv.ui.tv.header.TvHeaderBar
import org.jellyfin.androidtv.ui.tv.menu.TvMenuAnchorSource
import org.jellyfin.androidtv.ui.tv.rows.ItemRow
import org.jellyfin.androidtv.ui.tv.rows.RowEntry
import org.jellyfin.androidtv.ui.tv.rows.RowSelection
import org.jellyfin.androidtv.ui.tv.rows.TvColumnRow
import org.jellyfin.androidtv.ui.tv.rows.TvRowActions
import org.jellyfin.androidtv.ui.tv.rows.TvRows
import org.jellyfin.androidtv.ui.tv.rows.TvRowsFragment
import org.jellyfin.androidtv.ui.tv.rows.TvRowsState
import org.jellyfin.androidtv.ui.tv.rows.findEntry
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.sdk.api.client.ApiClient
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel
import java.util.UUID

private const val QUEUE_CARD_HEIGHT = 140
private const val CLOCK_FADE_MS = 200

/** The music player: the current track with its buttons, below it the queue. */
class NowPlayingFragment : TvRowsFragment() {
	private val api by inject<ApiClient>()
	private val navigationRepository by inject<NavigationRepository>()
	private val mediaManager by inject<MediaManager>()
	private val playbackManager by inject<PlaybackManager>()
	private val model: NowPlayingViewModel by viewModel()
	private val rowsState by lazy { TvRowsState(focusMemory.list, focusMemory.rows) }

	override val rows: List<TvColumnRow> get() = listOfNotNull(model.queue.value)
	override val selector get() = model.selector

	/** OK does not play a track of the queue at once, it asks what to do with it. */
	override val actions: TvRowActions by lazy {
		object : TvRowActions by super@NowPlayingFragment.actions {
			override fun onClick(rowKey: String, key: String, anchor: TvMenuAnchorSource) = showMenu(rowKey, key, anchor)
			override fun onMenu(rowKey: String, key: String, anchor: TvMenuAnchorSource) = showMenu(rowKey, key, anchor)

			// Goes on to the player
			override fun takesPlay(rowKey: String, key: String) = false
		}
	}

	private fun showMenu(rowKey: String, key: String, anchor: TvMenuAnchorSource) {
		val rowItem = rows.findEntry(rowKey, key)?.row ?: return
		val entries = ItemMenuModel.menu(rowItem, rowItem.baseItem?.userData, mediaManager.audioState())
			// This is the page it leads to
			.filter { it.action != ItemMenuAction.GoToNowPlaying }
		menus.show(rowItem, entries, anchor) { false }
	}

	override fun createCards(density: Density, lightMode: Boolean) {
		val cards = CardModelFactory(requireContext().applicationContext, api, density, lightMode)
		model.setFactory { track, key -> RowEntry(track, cards.create(track, CardListStyle(staticHeight = QUEUE_CARD_HEIGHT), key)) }
	}

	override fun onItemChanged(id: UUID) = model.onItemChanged(id)

	/** The backdrop belongs to the track that plays, whatever has the focus. */
	override fun showBackdrop(selection: RowSelection) = Unit

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		val header = focusMemory.rows[NOW_PLAYING_HEADER]
		if (header.anchor == null) header.anchor = FocusAnchor(NowPlayingAction.PLAY, NowPlayingAction.PLAY.ordinal)

		lifecycleScope.launch {
			repeatOnLifecycle(Lifecycle.State.RESUMED) {
				launch { model.state.filterNotNull().map { it.item }.distinctUntilChanged { old, new -> old.id == new.id }.collect(backgroundService::setBackground) }
				// The menu belongs to the queue it was opened on
				launch { model.state.map { it?.item?.id to it?.shuffle }.distinctUntilChanged().drop(1).collect { menus.dismiss() } }
				launch { model.ended.collect { leave() } }
			}
		}
	}

	override fun onPause() {
		super.onPause()
		menus.dismiss()
	}

	private fun leave() {
		if (navigationRepository.canGoBack) navigationRepository.goBack()
		else navigationRepository.navigate(Destinations.home)
	}

	private val headerActions = object : NowPlayingHeaderActions {
		override fun onFocused(action: NowPlayingAction?, index: Int) {
			if (action != null) focusMemory.rows[NOW_PLAYING_HEADER].anchor = FocusAnchor(action, index)
			focusMemory.list.anchor = FocusAnchor(NOW_PLAYING_HEADER, 0)
			rowsState.focusedRow.intValue = 0
		}

		override fun onButton(action: NowPlayingAction) {
			when (action) {
				NowPlayingAction.PREVIOUS -> mediaManager.prevAudioItem()
				NowPlayingAction.REWIND -> mediaManager.rewind()
				NowPlayingAction.PLAY -> mediaManager.togglePlayPause()
				NowPlayingAction.FAST_FORWARD -> mediaManager.fastForward()
				NowPlayingAction.NEXT -> mediaManager.nextAudioItem()
				NowPlayingAction.REPEAT -> mediaManager.toggleRepeat()
				NowPlayingAction.SHUFFLE -> mediaManager.shuffleAudioQueue()
				NowPlayingAction.ALBUM -> model.state.value?.item?.albumId?.let { navigationRepository.navigate(Destinations.itemList(it)) }
				NowPlayingAction.ARTIST ->
					model.state.value?.item?.albumArtists?.firstOrNull()?.let { navigationRepository.navigate(Destinations.itemDetails(it.id)) }
			}
		}
	}

	override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?) = content {
		JellyfinTheme { NowPlaying() }
	}

	@Composable
	private fun NowPlaying() {
		val state by model.state.collectAsState()
		val queue by model.queue.collectAsState()
		val shown = state ?: return
		val title = stringResource(R.string.current_queue)
		val rows = remember(shown, queue, title) {
			listOfNotNull(NowPlayingHeaderRow(shown), queue?.let { ItemRow(it.key, title, it.entries) })
		}
		val keys = remember(shown) { shown.enabled.anchorKeys { it } }
		val headerFocus = rememberFocusAnchorHost(focusMemory.rows[NOW_PLAYING_HEADER], keys)

		val inQueue by remember { derivedStateOf { rowsState.focusedRow.intValue > 0 } }
		val clock = animateFloatAsState(if (inQueue) 0f else 1f, tween(CLOCK_FADE_MS))

		Box(modifier = Modifier.fillMaxSize()) {
			ProvideCardEnvironment {
				TvRows(
					rows = rows,
					state = rowsState,
					gap = gap.intValue,
					actions = actions,
					menus = menus,
					fallbackFocus = { false },
					modifier = Modifier.fillMaxSize(),
					headerRow = true,
				) { row ->
					if (row is NowPlayingHeaderRow) NowPlayingHeader(row.state, headerFocus, headerActions, playbackManager)
				}
			}
			// Only the clock, as over a video; with the queue the cover moves to its place
			TvHeaderBar(
				modifier = Modifier
					.align(Alignment.TopEnd)
					.drawFade { clock.value }
					.padding(top = 20.dp, end = with(LocalDensity.current) { 40.sp.toDp() }),
				videoPlayer = true,
			)
			QueueCounter(queue, Modifier.align(Alignment.BottomEnd))
		}
	}

	/** Position in the shown part of the queue, while a track of it has the focus. */
	@Composable
	private fun QueueCounter(queue: ItemRow?, modifier: Modifier) {
		val focus by selector.focusChanges.collectAsState()
		if (queue == null || rowsState.focusedRow.intValue != 1) return
		val index = queue.entries.indexOfFirst { it.model.key == focus?.key }
		if (index < 0) return
		Text(
			text = "${index + 1} | ${queue.entries.size}",
			fontSize = 18.sp,
			fontWeight = FontWeight.Light,
			color = EphyroColors.Text,
			modifier = modifier.padding(end = 40.dp, bottom = 25.dp),
		)
	}
}
