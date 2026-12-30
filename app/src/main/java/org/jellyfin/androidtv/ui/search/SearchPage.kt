package org.jellyfin.androidtv.ui.search

import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.ui.base.EphyroColors
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.navigation.page.PageHost
import org.jellyfin.androidtv.ui.search.composable.RecentSearches
import org.jellyfin.androidtv.ui.search.composable.SearchTextInput
import org.jellyfin.androidtv.ui.search.composable.SearchVoiceInput
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbar
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbarActiveButton
import org.jellyfin.androidtv.ui.tv.card.CardSettings
import org.jellyfin.androidtv.ui.tv.card.ProvideCardEnvironment
import org.jellyfin.androidtv.ui.tv.menu.TvMenuAnchorSource
import org.jellyfin.androidtv.ui.tv.rows.CardGroupRowFactory
import org.jellyfin.androidtv.ui.tv.rows.TvColumnRow
import org.jellyfin.androidtv.ui.tv.rows.TvRowActions
import org.jellyfin.androidtv.ui.tv.rows.TvRows
import org.jellyfin.androidtv.ui.tv.rows.TvRowsPage
import org.jellyfin.androidtv.ui.tv.rows.TvRowsState
import org.jellyfin.androidtv.util.speech.rememberSpeechRecognizerAvailability
import org.jellyfin.sdk.api.client.ApiClient
import org.koin.core.component.inject
import java.util.UUID

class SearchPage(host: PageHost, private val openedWith: String?) : TvRowsPage(host) {
	private val api by inject<ApiClient>()
	private val dataRefreshService by inject<DataRefreshService>()
	private val viewModel by viewModel<SearchViewModel>()

	override val rows: List<TvColumnRow> get() = viewModel.results.value.rows
	override val selector get() = viewModel.selector

	override fun createCards(settings: CardSettings) =
		viewModel.setFactory(CardGroupRowFactory(context, api, settings))

	override fun onItemChanged(id: UUID) = viewModel.onItemChanged(id)

	override fun onResume() {
		super.onResume()
		// Left in the service: the screens further back drop the item as well
		dataRefreshService.lastDeletedItemId?.let(viewModel::onItemDeleted)
		viewModel.onResumed()
	}

	override fun onPause() {
		viewModel.onPaused()
		super.onPause()
	}

	override val actions: TvRowActions by lazy {
		val cards = super.actions
		object : TvRowActions by cards {
			override fun onClick(rowKey: String, key: String, anchor: TvMenuAnchorSource) {
				viewModel.remember(viewModel.results.value.query)
				cards.onClick(rowKey, key, anchor)
			}
		}
	}

	@Composable
	override fun Content() {
		val results by viewModel.results.collectAsState()
		val recent by viewModel.recent.collectAsState()
		var query by rememberSaveable { mutableStateOf(openedWith.orEmpty()) }
		val textInputFocusRequester = remember { FocusRequester() }
		val waitingFocusRequester = remember { FocusRequester() }
		val recentFocusRequester = remember { FocusRequester() }
		val speechRecognizerAvailability = rememberSpeechRecognizerAvailability()

		// Every search has a position of its own, so new results start at the top
		val rowsState = remember(results.generation) { TvRowsState(focusMemory.rows["search-${results.generation}"], focusMemory.rows) }
		// Read when submitting: the text field may hold on to a submit() from before the results came
		val currentRowsState by rememberUpdatedState(rowsState)
		// Whether the focus belongs into the results: after submitting, and back from one of them
		var intoResults by remember { mutableStateOf(query.isNotBlank()) }
		// New results take the place of the ones with the focus: they get it then, or the search field when there are none
		var inResults by remember { mutableStateOf(false) }
		val replacesFocused = remember(results.generation) { inResults }
		LaunchedEffect(results.generation) {
			if (replacesFocused && results.rows.isEmpty()) textInputFocusRequester.requestFocus()
		}
		// The results are not there yet: something else has to hold the focus until then
		var waiting by remember { mutableStateOf(false) }

		fun submit() {
			viewModel.searchImmediately(query)
			viewModel.remember(query)
			intoResults = true
			// Note: We MUST change the focus to somewhere else when the keyboard is submitted because some vendors (like Amazon)
			// will otherwise just keep showing a (fullscreen) keyboard, soft-locking the app.
			if (results.query == query.trim() && results.rows.isNotEmpty()) {
				currentRowsState.focusRequester.requestFocus()
			} else {
				waiting = true
				waitingFocusRequester.requestFocus()
			}
		}

		LaunchedEffect(Unit) {
			// Opened with a query (voice search of the launcher), or restored after the app was ended; nothing new otherwise
			viewModel.searchImmediately(query)
			when {
				// Not the search field: the keyboard of a Fire TV would cover the last searches
				!intoResults && recent.isNotEmpty() -> recentFocusRequester.requestFocus()
				!intoResults -> textInputFocusRequester.requestFocus()
				results.rows.isEmpty() -> {
					waiting = true
					waitingFocusRequester.requestFocus()
				}
			}
		}

		Column {
			MainToolbar(MainToolbarActiveButton.Search)

			Row(
				horizontalArrangement = Arrangement.spacedBy(12.dp),
				verticalAlignment = Alignment.CenterVertically,
				modifier = Modifier
					.focusRestorer(textInputFocusRequester)
					.focusGroup()
					.padding(horizontal = 48.dp)
			) {
				if (speechRecognizerAvailability) {
					SearchVoiceInput(
						onQueryChange = { query = it },
						onQuerySubmit = ::submit,
					)
				}

				SearchTextInput(
					query = query,
					onQueryChange = {
						query = it
						// Results of typing leave the focus in the text field
						intoResults = false
						viewModel.searchDebounced(it)
					},
					onQuerySubmit = ::submit,
					modifier = Modifier
						.weight(1f)
						.focusRequester(textInputFocusRequester),
				)
			}

			if (query.isBlank() && recent.isNotEmpty()) RecentSearches(
				searches = recent,
				focusRequester = recentFocusRequester,
				onPick = {
					query = it
					submit()
				},
				onForget = {
					textInputFocusRequester.requestFocus()
					viewModel.forgetRecent()
				},
			)

			Box(modifier = Modifier.fillMaxSize()) {
				Box(
					contentAlignment = Alignment.Center,
					modifier = Modifier
						.fillMaxSize()
						.focusRequester(waitingFocusRequester)
						.focusProperties { canFocus = waiting }
						.onFocusChanged {
							// Moved on before the results came: they leave the focus alone then
							if (waiting && !it.isFocused) {
								waiting = false
								intoResults = false
							}
						}
						.focusable()
				) {
					if (results.rows.isEmpty() && results.query.isNotEmpty() && results.query == query.trim()) Text(
						text = stringResource(if (results.failed) R.string.server_connection_failed else R.string.lbl_no_items),
						style = JellyfinTheme.typography.default,
						color = EphyroColors.TextSecondary,
					)
				}

				ProvideCardEnvironment {
					key(results.generation) {
						TvRows(
							rows = results.rows,
							state = rowsState,
							gap = gap.intValue,
							actions = actions,
							menus = menus,
							fallbackFocus = { textInputFocusRequester.requestFocus() },
							modifier = Modifier
								.fillMaxSize()
								.onFocusChanged { inResults = it.hasFocus },
							takeFocus = intoResults || replacesFocused,
						)
					}
				}
			}
		}
	}
}
