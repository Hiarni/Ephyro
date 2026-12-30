package org.jellyfin.androidtv.ui.tv.rows

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.unit.Density
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import coil3.ImageLoader
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.constant.CustomMessage
import org.jellyfin.androidtv.data.repository.CustomMessageRepository
import org.jellyfin.androidtv.data.repository.ItemAhead
import org.jellyfin.androidtv.data.service.BackgroundService
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.GridButton
import org.jellyfin.androidtv.ui.itemhandling.ItemLauncher
import org.jellyfin.androidtv.ui.navigation.page.Page
import org.jellyfin.androidtv.ui.navigation.page.PageHost
import org.jellyfin.androidtv.ui.settings.compat.SettingsViewModel
import org.jellyfin.androidtv.ui.tv.card.CardImagePrefetcher
import org.jellyfin.androidtv.ui.tv.card.CardSettings
import org.jellyfin.androidtv.ui.tv.focus.TvFocusViewModel
import org.jellyfin.androidtv.ui.tv.menu.TvItemMenus
import org.jellyfin.androidtv.util.KeyProcessor
import org.jellyfin.androidtv.util.PlaybackHelper
import org.jellyfin.androidtv.util.newMessages
import org.jellyfin.sdk.model.api.BaseItemDto
import org.koin.androidx.viewmodel.ext.android.viewModel
import org.koin.core.component.inject
import java.util.UUID
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.data.repository.latestWatched

/**
 * What the screens of rows (home, favorites, search, overviews) share: the actions of the cards, the backdrop of the selected
 * item, the preferences the cards are built from and the covers loaded ahead. The focused row and card and all scroll
 * positions live in [TvFocusViewModel], so they survive the trip to a details page and back.
 */
abstract class TvRowsPage(host: PageHost) : Page(host) {
	protected val userPreferences by inject<UserPreferences>()
	protected val backgroundService by inject<BackgroundService>()
	private val customMessageRepository by inject<CustomMessageRepository>()
	private val userRepository by inject<UserRepository>()
	private val itemLauncher by inject<ItemLauncher>()
	private val keyProcessor by inject<KeyProcessor>()
	private val imageLoader by inject<ImageLoader>()
	private val itemAhead by inject<ItemAhead>()
	private val cardPlayback by inject<PlaybackHelper>()
	private val settingsViewModel by activity.viewModel<SettingsViewModel>()
	protected val focusMemory by memory<TvFocusViewModel>()

	protected abstract val rows: List<TvColumnRow>
	protected abstract val selector: RowSelector

	/** The preferences behind the cards changed: build them anew. */
	protected abstract fun createCards(settings: CardSettings)

	/** Favorite or played was set from the menu. */
	protected abstract fun onItemChanged(id: UUID)

	/** A button in a row was pressed; false leaves it to the item launcher. */
	protected open fun onButton(button: GridButton): Boolean = false

	/** OK starts [item] in the row [rowKey] instead of opening its page. */
	protected open fun startsOnClick(rowKey: String, item: BaseItemDto): Boolean = false

	/** The settings lay over the screen and closed. */
	protected open fun onSettingsClosed() = Unit

	protected val menus by lazy { TvItemMenus(keyProcessor, activity) }
	protected val gap = mutableIntStateOf(0)
	private var cardSettings: CardSettings? = null

	private val prefetcher by lazy {
		RowPrefetcher(CardImagePrefetcher(context.applicationContext, imageLoader), focusMemory.rows)
	}

	protected open val actions: TvRowActions by lazy {
		ItemRowActions(
			context = activity,
			rows = { rows },
			itemLauncher = itemLauncher,
			menus = menus,
			owner = { shown },
			focused = { rowKey, key ->
				selector.onFocused(rowKey, key)
				prefetcher.onRow(rows, rowKey)
			},
			onButton = ::onButton,
			starts = ::startsOnClick,
			start = { item -> cardPlayback.retrieveAndPlay(item.id, false, activity) },
		)
	}

	override fun onCreate() {
		applySettings()

		// The settings lie over the screen: what changed there shows once they close
		settingsViewModel.visible
			.drop(1)
			.filter { !it }
			.onEach {
				applySettings()
				onSettingsClosed()
				// The backdrop may be off now, or on
				showBackdrop(selector.selection.value ?: RowSelection.None)
			}
			.launchIn(lifecycleScope)

		// A setting of the server: its answer may only come after the settings closed
		userRepository.currentUser
			.filterNotNull()
			.map { it.latestWatched }
			.distinctUntilChanged()
			.drop(1)
			.filter { !settingsViewModel.visible.value }
			.onEach { onSettingsClosed() }
			.launchIn(lifecycleScope)

		// Header and backdrop follow the same delayed selection, not every card a held key passes
		lifecycleScope.launch {
			repeatOnLifecycle(Lifecycle.State.RESUMED) {
				// Nothing selected: the backdrop of the screen before does not belong here
				selector.selection.collect { selection ->
					showBackdrop(selection ?: RowSelection.None)
					selection?.entry?.row?.baseItem?.let(itemAhead::onRest)
				}
			}
		}

		// The changed card, not the focused one: the focus may have moved on
		customMessageRepository.newMessages(lifecycle)
			.onEach { message -> if (message is CustomMessage.RefreshCurrentItem) onItemChanged(message.itemId) }
			.launchIn(lifecycleScope)
	}

	private fun applySettings() {
		gap.intValue = userPreferences[UserPreferences.coverSpacing].coerceAtLeast(0)
		val density = Density(resources.displayMetrics.density, resources.configuration.fontScale)
		val settings = CardSettings(density, userPreferences)
		if (settings == cardSettings) return
		cardSettings = settings
		createCards(settings)
	}

	protected open fun showBackdrop(selection: RowSelection) {
		val item = selection.entry?.row?.baseItem
		if (item != null) backgroundService.setBackground(item) else backgroundService.clearBackgrounds()
	}

	override fun onResume() {
		applySettings()
	}

	override fun onHide() {
		prefetcher.cancel()
	}
}
