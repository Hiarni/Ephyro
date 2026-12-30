package org.jellyfin.androidtv.ui.tv.home

import android.content.Context
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.constant.HomeSectionType
import org.jellyfin.androidtv.constant.LiveTvOption
import org.jellyfin.androidtv.data.repository.ItemListStore
import org.jellyfin.androidtv.data.repository.VIEWS_LIST
import org.jellyfin.androidtv.data.repository.latestWatched
import org.jellyfin.androidtv.preference.UserPreferences
import org.jellyfin.androidtv.preference.UserSettingPreferences
import org.jellyfin.androidtv.ui.GridButton
import org.jellyfin.androidtv.ui.itemhandling.AudioQueueBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.BaseItemDtoBaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.BaseRowItem
import org.jellyfin.androidtv.ui.itemhandling.GridButtonBaseRowItem
import org.jellyfin.androidtv.ui.tv.card.CardListStyle
import org.jellyfin.androidtv.ui.tv.card.CardModelFactory
import org.jellyfin.androidtv.ui.tv.card.CardSettings
import org.jellyfin.androidtv.ui.tv.rows.RowEntry
import org.jellyfin.androidtv.util.Utils
import org.jellyfin.playback.core.PlaybackManager
import org.jellyfin.playback.core.queue.queue
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.sockets.SocketApiState
import org.jellyfin.sdk.api.sockets.subscribe
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.LibraryChangedMessage
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.UserDataChangedMessage

/** Tracks of the music queue shown after the current one. */
private const val UPCOMING_TRACKS = 100

/** Reads what the home rows depend on; waits until a user is signed in, however long the server takes. */
fun homeRowSettings(
	userRepository: UserRepository,
	userPreferences: UserPreferences,
	userSettingPreferences: UserSettingPreferences,
): suspend () -> HomeRowSettings = {
	val user = userRepository.currentUser.filterNotNull().first()
	HomeRowSettings(
		sections = userSettingPreferences.activeHomesections,
		libraryTiles = userPreferences[UserPreferences.homeLibraryTilesEnabled],
		nextUpMaxDays = userPreferences[UserPreferences.homeNextUpMaxDays],
		seriesThumbnails = userPreferences[UserPreferences.seriesThumbnailsEnabled],
		looks = HomeRowLooks.parse(userPreferences[UserPreferences.homeRowLooks]),
		liveTvAccess = user.policy?.enableLiveTvAccess == true,
		manageRecordings = Utils.canManageRecordings(user),
		latestExcludes = user.configuration?.latestItemsExcludes.orEmpty(),
		latestCount = userPreferences[UserPreferences.latestCount],
		latestWatched = user.latestWatched,
	)
}

/**
 * Reads the stored lists of the home screen (libraries, rows) into the memory of [store]. Done while the app is still
 * starting, so the home screen finds them ready when it opens. Does nothing while nobody is signed in.
 */
suspend fun readHomeListsAhead(settings: suspend () -> HomeRowSettings, store: ItemListStore) = coroutineScope {
	val libraries = store.key(VIEWS_LIST)?.let { store.read(it) } ?: return@coroutineScope
	HomeRowDefs.of(settings(), libraries).mapNotNull { def -> def.query.cacheName?.let(store::key) }.distinct().forEach { key ->
		launch { store.read(key) }
	}
}

/** The server says that played states, favorites or libraries changed. */
fun homeServerChanges(api: ApiClient): Flow<Unit> = merge(
	api.webSocket.subscribe<UserDataChangedMessage>().map { },
	api.webSocket.subscribe<LibraryChangedMessage>().map { },
	// Connected again: nobody heard what changed in between
	api.webSocket.state.map { it is SocketApiState.Connected }.distinctUntilChanged().filter { it }.drop(1).map { },
)

/** The music queue from the current track on, empty while no music plays. */
@OptIn(ExperimentalCoroutinesApi::class)
fun nowPlayingTracks(playbackManager: PlaybackManager): Flow<List<BaseRowItem>> = combine(
	playbackManager.queue.entry,
	playbackManager.queue.entries,
	playbackManager.queue.additions,
	playbackManager.state.playbackOrder,
	playbackManager.state.repeatMode,
) { current, _, _, _, _ -> current }.mapLatest { current ->
	if (current?.baseItem?.mediaType != MediaType.AUDIO) emptyList()
	else buildList {
		add(AudioQueueBaseRowItem(current))
		// Suspends in case the queue still has to load items
		playbackManager.queue.peekNext(UPCOMING_TRACKS).forEach { if (it.baseItem != null) add(AudioQueueBaseRowItem(it)) }
	}
}

/** The cards of the home rows as the leanback rows had them: image, size and texts per kind of row. */
class CardHomeRowFactory(
	private val context: Context,
	api: ApiClient,
	settings: CardSettings,
) : HomeRowFactory {
	private val cards = CardModelFactory(context.applicationContext, api, settings)

	override fun title(def: HomeRowDef): String = when (def.section) {
		HomeSectionType.LATEST_MEDIA -> context.getString(R.string.lbl_latest_in, def.libraryName)
		HomeSectionType.LIBRARY_TILES_SMALL,
		HomeSectionType.LIBRARY_BUTTONS -> context.getString(R.string.lbl_my_media)

		HomeSectionType.RESUME -> context.getString(R.string.lbl_continue_watching)
		HomeSectionType.RESUME_AUDIO -> context.getString(R.string.continue_listening)
		HomeSectionType.ACTIVE_RECORDINGS -> context.getString(R.string.lbl_recordings)
		HomeSectionType.NEXT_UP -> context.getString(R.string.lbl_next_up)
		HomeSectionType.LIVE_TV ->
			context.getString(if (def.query == HomeRowQuery.OnNow) R.string.lbl_on_now else R.string.pref_live_tv_cat)

		HomeSectionType.WATCHLIST -> context.getString(R.string.watchlist)
		HomeSectionType.FAVORITES -> context.getString(R.string.lbl_favorites)

		HomeSectionType.RESUME_BOOK,
		HomeSectionType.NONE -> ""
	}

	override fun entry(def: HomeRowDef, item: BaseItemDto, key: String): RowEntry {
		val latest = def.query is HomeRowQuery.Latest
		val row = BaseItemDtoBaseRowItem(
			item = item,
			preferParentThumb = def.preferParentThumb,
			staticHeight = true,
			preferSeriesPoster = latest && def.preferParentThumb,
			showParentTitle = latest,
		)
		return RowEntry(row, cards.create(row, style(def), key))
	}

	private fun style(def: HomeRowDef) = CardListStyle(
		staticHeight = def.cardHeight,
		recordings = def.query is HomeRowQuery.Recordings,
		shape = def.shape,
	)

	override fun buttons(def: HomeRowDef, manage: Boolean): List<RowEntry> = buildList {
		add(LiveTvOption.LIVE_TV_GUIDE_OPTION_ID to R.string.lbl_live_tv_guide)
		add(LiveTvOption.LIVE_TV_RECORDINGS_OPTION_ID to R.string.lbl_recorded_tv)
		if (manage) {
			add(LiveTvOption.LIVE_TV_SCHEDULE_OPTION_ID to R.string.lbl_schedule)
			add(LiveTvOption.LIVE_TV_SERIES_OPTION_ID to R.string.lbl_series)
		}
	}.map { (id, text) ->
		val row = GridButtonBaseRowItem(GridButton(id, context.getString(text)))
		RowEntry(row, cards.button(row, "button-$id"))
	}

	override val nowPlayingTitle: String get() = context.getString(R.string.lbl_now_playing)

	override fun track(track: BaseRowItem, key: String) =
		RowEntry(track, cards.create(track, CardListStyle(staticHeight = HomeRowDef.BUTTON_HEIGHT), key))
}
