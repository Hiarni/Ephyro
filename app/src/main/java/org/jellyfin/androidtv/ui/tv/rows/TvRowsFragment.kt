package org.jellyfin.androidtv.ui.tv.rows

import android.os.Bundle
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.unit.Density
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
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
import org.jellyfin.androidtv.data.service.BackgroundService
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.ui.GridButton
import org.jellyfin.androidtv.ui.itemhandling.ItemLauncher
import org.jellyfin.androidtv.ui.settings.compat.SettingsViewModel
import org.jellyfin.androidtv.ui.tv.card.CardImagePrefetcher
import org.jellyfin.androidtv.ui.tv.focus.TvFocusViewModel
import org.jellyfin.androidtv.ui.tv.menu.TvItemMenus
import org.jellyfin.androidtv.util.KeyProcessor
import org.jellyfin.androidtv.util.newMessages
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.activityViewModel
import java.util.UUID

/**
 * What the screens of rows (home, favorites, search, overviews) share: the actions of the cards, the backdrop of the selected
 * item, the preferences the cards are built from and the covers loaded ahead. The focused row and card and all scroll
 * positions live in [TvFocusViewModel], so they survive the trip to a details page and back.
 */
abstract class TvRowsFragment : Fragment() {
	protected val userPreferences by inject<UserPreferences>()
	protected val backgroundService by inject<BackgroundService>()
	private val customMessageRepository by inject<CustomMessageRepository>()
	private val itemLauncher by inject<ItemLauncher>()
	private val keyProcessor by inject<KeyProcessor>()
	private val imageLoader by inject<ImageLoader>()
	private val settingsViewModel by activityViewModel<SettingsViewModel>()
	protected val focusMemory by viewModels<TvFocusViewModel>()

	protected abstract val rows: List<TvColumnRow>
	protected abstract val selector: RowSelector

	/** The preferences behind the cards changed: build them anew. */
	protected abstract fun createCards(density: Density, lightMode: Boolean)

	/** Favorite or played was set from the menu. */
	protected abstract fun onItemChanged(id: UUID)

	/** A button in a row was pressed; false leaves it to the item launcher. */
	protected open fun onButton(button: GridButton): Boolean = false

	/** The settings lay over the screen and closed. */
	protected open fun onSettingsClosed() = Unit

	protected val menus by lazy { TvItemMenus(keyProcessor, requireActivity()) }
	protected val gap = mutableIntStateOf(0)
	private var cardSettings: Pair<Density, Boolean>? = null

	private val prefetcher by lazy {
		RowPrefetcher(CardImagePrefetcher(requireContext().applicationContext, imageLoader), focusMemory.rows)
	}

	protected open val actions: TvRowActions by lazy {
		ItemRowActions(
			context = requireActivity(),
			rows = { rows },
			itemLauncher = itemLauncher,
			menus = menus,
			owner = { viewLifecycleOwner },
			focused = { rowKey, key ->
				selector.onFocused(rowKey, key)
				prefetcher.onRow(rows, rowKey)
			},
			onButton = ::onButton,
		)
	}

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		applySettings()

		// The settings lie over the screen: what changed there shows once they close
		settingsViewModel.visible
			.drop(1)
			.filter { !it }
			.onEach {
				applySettings()
				onSettingsClosed()
			}
			.launchIn(lifecycleScope)

		// Header and backdrop follow the same delayed selection, not every card a held key passes
		lifecycleScope.launch {
			repeatOnLifecycle(Lifecycle.State.RESUMED) {
				// Nothing selected: the backdrop of the screen before does not belong here
				selector.selection.collect { showBackdrop(it ?: RowSelection.None) }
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
		val settings = density to userPreferences[UserPreferences.lightModeEnabled]
		if (settings == cardSettings) return
		cardSettings = settings
		createCards(settings.first, settings.second)
	}

	protected open fun showBackdrop(selection: RowSelection) {
		val item = selection.entry?.row?.baseItem
		if (item != null) backgroundService.setBackground(item) else backgroundService.clearBackgrounds()
	}

	override fun onResume() {
		super.onResume()
		applySettings()
	}

	override fun onDestroyView() {
		super.onDestroyView()
		prefetcher.cancel()
	}
}
