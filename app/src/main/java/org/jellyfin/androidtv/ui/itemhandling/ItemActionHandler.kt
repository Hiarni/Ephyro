package org.jellyfin.androidtv.ui.itemhandling

import android.content.Context
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.annotation.StringRes
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.constant.CustomMessage
import org.jellyfin.androidtv.data.repository.CustomMessageRepository
import org.jellyfin.androidtv.data.repository.ItemMutationRepository
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.playback.MediaManager
import org.jellyfin.androidtv.util.PlaybackHelper
import org.jellyfin.androidtv.util.apiclient.Response
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.UserItemDataDto
import timber.log.Timber
import java.util.UUID
import kotlin.coroutines.resume

/** The music player state for [ItemMenuModel], [ItemKeyRules] and [ItemLaunchRules]. */
fun MediaManager.audioState() = AudioState(
	isPlaying = isPlayingAudio,
	hasQueueItems = hasAudioQueueItems(),
	queueSize = currentAudioQueueSize,
	currentItem = currentAudioItem,
	currentEntry = currentAudioEntry,
)

/** The items to play for [item] (PlaybackHelper.getItemsToPlay as a suspend function), null when loading failed. */
@Suppress("DEPRECATION")
suspend fun PlaybackHelper.itemsToPlay(context: Context, item: BaseItemDto, allowIntros: Boolean): List<BaseItemDto>? =
	suspendCancellableCoroutine { continuation ->
		getItemsToPlay(context, item, allowIntros, false, object : Response<List<BaseItemDto>>() {
			override fun onResponse(response: List<BaseItemDto>) = continuation.resume(response)

			override fun onError(exception: Exception) {
				Timber.w(exception, "Unable to get the items to play for %s", item.id)
				continuation.resume(null)
			}
		})
	}

/**
 * Carries out what the card menus and keys ask for: the PLAY and MENU rules of [ItemKeyRules] and the entries of
 * [ItemMenuModel], for every screen.
 */
class ItemActionHandler(
	private val api: ApiClient,
	private val mediaManager: MediaManager,
	private val navigationRepository: NavigationRepository,
	private val itemMutationRepository: ItemMutationRepository,
	private val customMessageRepository: CustomMessageRepository,
	private val playbackHelper: PlaybackHelper,
) {
	/** The menu of a card (item menu, or queue menu for entries of the music queue). */
	fun menu(rowItem: BaseRowItem, userData: UserItemDataDto? = rowItem.baseItem?.userData) =
		ItemMenuModel.menu(rowItem, userData, mediaManager.audioState())

	/** What [keyCode] on [rowItem] leads to, without doing it (a card asks this on key down). */
	fun decide(keyCode: Int, rowItem: BaseRowItem): ItemKeyResult = ItemKeyRules.decide(keyCode, rowItem, mediaManager.audioState())

	/**
	 * Applies the key rules: playback and slideshows start right here, a [ItemKeyResult.Menu] is for the caller to show
	 * at the card, [ItemKeyResult.Pass] means the key was not consumed.
	 */
	fun onKey(keyCode: Int, rowItem: BaseRowItem, activity: ComponentActivity): ItemKeyResult {
		if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_BUTTON_Y) {
			Timber.d("Menu for: %s", rowItem.getFullName(activity))
		}

		val result = ItemKeyRules.decide(keyCode, rowItem, mediaManager.audioState())
		when (result) {
			is ItemKeyResult.Play -> playbackHelper.retrieveAndPlay(result.itemId, false, activity)
			is ItemKeyResult.Slideshow -> navigationRepository.navigate(
				Destinations.photoPlayer(result.itemId, true, ItemSortBy.SORT_NAME, SortOrder.ASCENDING)
			)

			ItemKeyResult.Pass, ItemKeyResult.Consumed, is ItemKeyResult.Menu -> Unit
		}
		return result
	}

	/** Runs a menu entry the user picked on [rowItem]. */
	fun perform(action: ItemMenuAction, rowItem: BaseRowItem, activity: ComponentActivity): Boolean {
		when (action) {
			ItemMenuAction.GoToNowPlaying -> navigationRepository.navigate(Destinations.nowPlaying)
			ItemMenuAction.ShuffleQueue -> mediaManager.shuffleAudioQueue()
			ItemMenuAction.ClearQueue -> mediaManager.clearAudioQueue()
			ItemMenuAction.RemoveFromQueue -> (rowItem as? AudioQueueBaseRowItem)?.let { mediaManager.removeFromAudioQueue(it.queueEntry) }
			ItemMenuAction.PlayFromHere -> (rowItem as? AudioQueueBaseRowItem)?.let { mediaManager.playFrom(it.queueEntry) }
			else -> return rowItem.baseItem?.let { performOnItem(action, it, activity) } ?: false
		}
		return true
	}

	private fun performOnItem(action: ItemMenuAction, item: BaseItemDto, activity: ComponentActivity): Boolean {
		when (action) {
			ItemMenuAction.Play -> playbackHelper.retrieveAndPlay(item.id, false, activity)
			ItemMenuAction.PlayFromBeginning -> playbackHelper.retrieveAndPlay(item.id, false, activity, fromBeginning = true)
			ItemMenuAction.PlayShuffle -> playbackHelper.retrieveAndPlay(item.id, true, activity)
			ItemMenuAction.PlayShuffleUnwatched -> playbackHelper.retrieveAndPlay(item.id, true, activity, unwatchedOnly = true)
			ItemMenuAction.AddToQueue -> addToQueue(item, activity)
			ItemMenuAction.InstantMix -> playbackHelper.playInstantMix(activity, item)
			ItemMenuAction.PlayFirstUnwatched -> playFirstUnwatched(item.id, activity)
			ItemMenuAction.MarkFavorite -> setFavorite(item.id, true, activity)
			ItemMenuAction.UnmarkFavorite -> setFavorite(item.id, false, activity)
			ItemMenuAction.AddToWatchlist -> setWatchlist(item.id, true, activity)
			ItemMenuAction.RemoveFromWatchlist -> setWatchlist(item.id, false, activity)
			ItemMenuAction.MarkPlayed -> setPlayed(item.id, true, activity)
			ItemMenuAction.UnmarkPlayed -> setPlayed(item.id, false, activity)
			ItemMenuAction.RemoveFromResume -> removeFromResume(item.id, activity)
			else -> return false
		}
		return true
	}

	private fun addToQueue(item: BaseItemDto, activity: ComponentActivity) {
		activity.lifecycleScope.launch {
			val items = playbackHelper.itemsToPlay(activity, item, allowIntros = false)
			// As before: an answer that arrives while the app is in the background is dropped
			if (!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@launch
			if (items != null) mediaManager.addToAudioQueue(items)
			else showToast(activity, R.string.msg_cannot_play_time)
		}
	}

	private fun playFirstUnwatched(parentId: UUID, activity: ComponentActivity) {
		fun page() = navigationRepository.backStack.value.last().id
		val page = page()
		activity.lifecycleScope.launch {
			val result = runCatching {
				withContext(Dispatchers.IO) {
					api.itemsApi.getItems(
						parentId = parentId,
						recursive = true,
						isMissing = false,
						sortBy = setOf(ItemSortBy.SORT_NAME),
						sortOrder = setOf(SortOrder.ASCENDING),
						limit = 1,
						excludeItemTypes = setOf(),
						// A season counts as unwatched, however much of it was seen, and sorts before its episodes
						filters = setOf(ItemFilter.IS_UNPLAYED, ItemFilter.IS_NOT_FOLDER),
					).content.items.firstOrNull()
				}
			}
			ensureActive()
			// With a slow server the player would open over the page the user went on to
			if (page() != page) return@launch

			// Back on the main thread for the messages
			result.fold(
				onSuccess = { item ->
					if (item == null) showToast(activity, R.string.msg_no_items)
					else playbackHelper.retrieveAndPlay(item.id, false, activity)
				},
				onFailure = { error ->
					Timber.e(error, "Error trying to play first unwatched")
					showToast(activity, R.string.msg_video_playback_error)
				},
			)
		}
	}

	private fun setFavorite(itemId: UUID, favorite: Boolean, activity: ComponentActivity) =
		change(activity, R.string.favorite_change_failed) { markFavorite(itemId, favorite) }

	private fun setPlayed(itemId: UUID, played: Boolean, activity: ComponentActivity) =
		change(activity, R.string.played_change_failed) { markPlayed(itemId, played) }

	private fun setWatchlist(itemId: UUID, marked: Boolean, activity: ComponentActivity) =
		change(activity, R.string.watchlist_change_failed) {
			itemMutationRepository.setWatchlist(itemId, marked)
			customMessageRepository.pushMessage(CustomMessage.RefreshCurrentItem(itemId))
		}

	private fun removeFromResume(itemId: UUID, activity: ComponentActivity) =
		change(activity, R.string.resume_remove_failed) {
			itemMutationRepository.forgetPosition(itemId)
			customMessageRepository.pushMessage(CustomMessage.RefreshCurrentItem(itemId))
		}

	/** A failed server call must not end the app, it says [failed]. */
	private fun change(activity: ComponentActivity, @StringRes failed: Int, request: suspend () -> Unit) {
		activity.lifecycleScope.launch {
			try {
				request()
			} catch (err: ApiClientException) {
				Timber.w(err, "Unable to change an item")
				showToast(activity, failed)
			}
		}
	}

	/** Sets the favorite state; the item changed event follows only once the server took it. */
	internal suspend fun markFavorite(itemId: UUID, favorite: Boolean) {
		itemMutationRepository.setFavorite(itemId, favorite)
		// Sent earlier, the screens' refresh could still read the old state
		customMessageRepository.pushMessage(CustomMessage.RefreshCurrentItem(itemId))
	}

	/** Sets the played state; the item changed event follows only once the server took it. */
	internal suspend fun markPlayed(itemId: UUID, played: Boolean) {
		itemMutationRepository.setPlayed(itemId, played)
		customMessageRepository.pushMessage(CustomMessage.RefreshCurrentItem(itemId))
	}

	private fun showToast(context: Context, @StringRes message: Int) {
		Toast.makeText(context, message, Toast.LENGTH_LONG).show()
	}
}
