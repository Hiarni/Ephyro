package org.jellyfin.androidtv.ui.itemhandling

import android.content.Context
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.playback.MediaManager
import org.jellyfin.androidtv.ui.playback.PlaybackLauncher
import org.jellyfin.androidtv.ui.presentation.MutableObjectAdapter
import org.jellyfin.androidtv.util.PlaybackHelper
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.BaseItemDto
import timber.log.Timber
import java.util.UUID

/** Opens or plays a clicked card, following [ItemLaunchRules]. */
class ItemLauncher(
	private val api: ApiClient,
	private val navigationRepository: NavigationRepository,
	private val mediaManager: MediaManager,
	private val playbackLauncher: PlaybackLauncher,
	private val playbackHelper: PlaybackHelper,
) {
	/** Leanback screens: the adapter of the clicked row stands for the launch context (until stage 7). */
	fun launch(rowItem: BaseRowItem, adapter: MutableObjectAdapter<Any>?, context: Context) =
		launch(rowItem, LaunchContext.fromAdapter(rowItem, adapter), context)

	/**
	 * Opens or plays [rowItem], the card clicked in [launchContext]. What has to be loaded first runs for [owner], by
	 * default the activity.
	 */
	fun launch(rowItem: BaseRowItem, launchContext: LaunchContext, context: Context, owner: LifecycleOwner? = null) {
		val item = rowItem.baseItem
		if (rowItem.baseRowType == BaseRowType.BaseItem && item != null) Timber.i("Item selected: %s (%s)", item.name, item.type)

		perform(ItemLaunchRules.decide(rowItem, launchContext, mediaManager.audioState()), context, owner)
	}

	@Suppress("CyclomaticComplexMethod")
	private fun perform(action: ItemLaunchAction, context: Context, owner: LifecycleOwner?) {
		val activityOwner = owner ?: context as? LifecycleOwner ?: ProcessLifecycleOwner.get()
		val processOwner = owner ?: ProcessLifecycleOwner.get()
		when (action) {
			ItemLaunchAction.None -> Unit
			is ItemLaunchAction.UserView ->
				loadThen(activityOwner, { ItemLauncherHelper.getUserViewDestination(action.item) }, navigationRepository::navigate)

			is ItemLaunchAction.Details -> navigationRepository.navigate(Destinations.itemDetails(action.itemId))
			is ItemLaunchAction.TrackList -> navigationRepository.navigate(Destinations.itemList(action.itemId))
			is ItemLaunchAction.FolderBrowser -> navigationRepository.navigate(Destinations.folderBrowser(action.item))
			is ItemLaunchAction.CollectionBrowser -> navigationRepository.navigate(Destinations.collectionBrowser(action.item))
			is ItemLaunchAction.LibraryBrowser -> navigationRepository.navigate(Destinations.libraryBrowser(action.item, null))
			is ItemLaunchAction.PhotoPlayer ->
				navigationRepository.navigate(Destinations.photoPlayer(action.itemId, false, action.sortBy, action.sortOrder))

			ItemLaunchAction.NowPlaying -> navigationRepository.navigate(Destinations.nowPlaying)
			is ItemLaunchAction.PlayFromQueue -> {
				Timber.d("playing audio queue item")
				mediaManager.playFrom(action.entry)
			}

			is ItemLaunchAction.PlayTrack -> playbackLauncher.launch(context, listOf(action.item))
			is ItemLaunchAction.PlayTracks -> {
				Timber.d("playing audio item")
				playbackLauncher.launch(context, action.items, 0, false, action.index)
			}

			is ItemLaunchAction.Play -> loadThen(
				activityOwner,
				{ playbackHelper.itemsToPlay(context, action.item, action.allowIntros) },
				{ items -> playbackLauncher.launch(context, items) },
			)

			is ItemLaunchAction.PlayChapter -> loadThen(
				processOwner,
				{ loadItem(action.itemId) },
				{ item -> playbackLauncher.launch(context, listOf(item), action.positionMs) },
			)

			is ItemLaunchAction.ChannelDetails ->
				navigationRepository.navigate(Destinations.channelDetails(action.programId, action.channelId, action.program))

			is ItemLaunchAction.PlayProgramChannel ->
				loadThen(processOwner, { loadItem(action.channelId) }, { channel -> playbackLauncher.launch(context, listOf(channel)) })

			is ItemLaunchAction.TuneChannel -> loadThen(
				processOwner,
				{ loadItem(action.channelId)?.let { channel -> playbackHelper.itemsToPlay(context, channel, allowIntros = false) } },
				{ items -> playbackLauncher.launch(context, items) },
			)

			is ItemLaunchAction.PlayRecording ->
				loadThen(processOwner, { loadItem(action.itemId) }, { item -> playbackLauncher.launch(context, listOf(item)) })

			is ItemLaunchAction.SeriesTimerDetails ->
				navigationRepository.navigate(Destinations.seriesTimerDetails(action.itemId, action.seriesTimer))

			ItemLaunchAction.LiveTvGuide -> navigationRepository.navigate(Destinations.liveTvGuide)
			ItemLaunchAction.LiveTvRecordings -> navigationRepository.navigate(Destinations.liveTvRecordings)
			ItemLaunchAction.LiveTvSeriesRecordings -> navigationRepository.navigate(Destinations.liveTvSeriesRecordings)
			ItemLaunchAction.LiveTvSchedule -> navigationRepository.navigate(Destinations.liveTvSchedule)
		}
	}

	/** Loads in the background, then acts; nothing happens when loading fails. */
	private fun <T : Any> loadThen(owner: LifecycleOwner, load: suspend () -> T?, then: (T) -> Unit) {
		owner.lifecycleScope.launch {
			val result = load() ?: return@launch
			then(result)
		}
	}

	private suspend fun loadItem(itemId: UUID): BaseItemDto? = try {
		withContext(Dispatchers.IO) { api.userLibraryApi.getItem(itemId = itemId).content }
	} catch (err: ApiClientException) {
		Timber.w(err, "Unable to load item %s", itemId)
		null
	}
}
