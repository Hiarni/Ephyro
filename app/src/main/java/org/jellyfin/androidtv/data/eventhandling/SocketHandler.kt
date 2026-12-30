package org.jellyfin.androidtv.data.eventhandling

import android.content.Context
import android.media.AudioManager
import android.os.SystemClock
import android.widget.Toast
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.coroutineScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.ui.itemhandling.ItemLauncherHelper
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.playback.MediaManager
import org.jellyfin.androidtv.ui.playback.OpenVideoPlayers
import org.jellyfin.androidtv.util.PlaybackHelper
import org.jellyfin.androidtv.util.sdk.SdkPlaybackHelper
import org.jellyfin.androidtv.util.sdk.idsToPlay
import org.jellyfin.androidtv.util.sdk.itemsById
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.extensions.sessionApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.api.sockets.SocketApiState
import org.jellyfin.sdk.api.sockets.subscribe
import org.jellyfin.sdk.api.sockets.subscribeGeneralCommand
import org.jellyfin.sdk.api.sockets.subscribeGeneralCommands
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.GeneralCommandType
import org.jellyfin.sdk.model.api.LibraryChangedMessage
import org.jellyfin.sdk.model.api.LibraryUpdateInfo
import org.jellyfin.sdk.model.api.MediaType
import org.jellyfin.sdk.model.api.PlayCommand
import org.jellyfin.sdk.model.api.PlayMessage
import org.jellyfin.sdk.model.api.UserDataChangedMessage
import org.jellyfin.sdk.model.extensions.get
import org.jellyfin.sdk.model.extensions.getValue
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import timber.log.Timber
import java.time.Instant
import java.util.UUID

/** A first connection this quick has missed nothing. */
private const val FIRST_CONNECTION_MS = 2_000L

class SocketHandler(
	private val context: Context,
	private val api: ApiClient,
	private val dataRefreshService: DataRefreshService,
	private val openVideoPlayers: OpenVideoPlayers,
	private val navigationRepository: NavigationRepository,
	private val audioManager: AudioManager,
	private val playbackHelper: PlaybackHelper,
	private val mediaManager: MediaManager,
	private val lifecycle: Lifecycle,
	/** Whether somebody is signed in: the client keeps its access while the next user is chosen. */
	private val isSignedIn: () -> Boolean,
) {
	init {
		lifecycle.coroutineScope.launch(Dispatchers.IO) {
			lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
				subscribe(this)
			}
		}
	}

	suspend fun updateSession() {
		try {
			withContext(Dispatchers.IO) {
				api.sessionApi.postCapabilities(
					playableMediaTypes = listOf(MediaType.VIDEO, MediaType.AUDIO),
					supportsMediaControl = true,
					supportedCommands = buildList {
						add(GeneralCommandType.DISPLAY_CONTENT)
						add(GeneralCommandType.SET_SUBTITLE_STREAM_INDEX)
						add(GeneralCommandType.SET_AUDIO_STREAM_INDEX)

						add(GeneralCommandType.DISPLAY_MESSAGE)
						add(GeneralCommandType.SEND_STRING)

						// Note: These, the tracks and the play state are used in the PlaySessionSocketService
						if (!audioManager.isVolumeFixed) {
							add(GeneralCommandType.VOLUME_UP)
							add(GeneralCommandType.VOLUME_DOWN)
							add(GeneralCommandType.SET_VOLUME)

							add(GeneralCommandType.MUTE)
							add(GeneralCommandType.UNMUTE)
							add(GeneralCommandType.TOGGLE_MUTE)
						}
					},
				)
			}
		} catch (err: ApiClientException) {
			Timber.e(err, "Unable to update capabilities")
		}
	}

	private fun subscribe(coroutineScope: CoroutineScope) = api.webSocket.apply {
		// Library
		subscribe<LibraryChangedMessage>()
			.onEach { message -> message.data?.let(::onLibraryChanged) }
			.launchIn(coroutineScope)

		// Played states and favorites. In the background nobody listened
		dataRefreshService.userDataUnheard()
		subscribe<UserDataChangedMessage>()
			.onEach { message -> dataRefreshService.userDataChanged(message.data?.userDataList.orEmpty().map { it.itemId }) }
			.launchIn(coroutineScope)

		// What happened before a new connection nobody heard. The first one follows at once, unless the server is away
		val start = SystemClock.elapsedRealtime()
		var first = true
		state.map { it is SocketApiState.Connected }
			.distinctUntilChanged()
			.onEach { connected ->
				if (!connected) return@onEach
				if (!first || SystemClock.elapsedRealtime() - start > FIRST_CONNECTION_MS) dataRefreshService.userDataUnheard()
				first = false
			}
			.launchIn(coroutineScope)

		// Media playback
		subscribe<PlayMessage>()
			.onEach { message -> onPlayMessage(message) }
			.launchIn(coroutineScope)

		// General commands
		subscribeGeneralCommand(GeneralCommandType.DISPLAY_CONTENT)
			.onEach { message ->
				val itemId by message
				val itemType by message

				val itemUuid = itemId?.toUUIDOrNull()
				val itemKind = itemType?.let { type ->
					BaseItemKind.entries.find { value ->
						value.serialName.equals(type, true)
					}
				}

				if (itemUuid != null && itemKind != null) onDisplayContent(itemUuid, itemKind)
			}
			.launchIn(coroutineScope)

		subscribeGeneralCommands(setOf(GeneralCommandType.DISPLAY_MESSAGE, GeneralCommandType.SEND_STRING))
			.onEach { message ->
				val header by message
				val text by message
				val string by message

				onDisplayMessage(header, text ?: string)
			}
			.launchIn(coroutineScope)
	}

	private fun onLibraryChanged(info: LibraryUpdateInfo) {
		Timber.d(buildString {
			appendLine("Library changed.")
			appendLine("Added ${info.itemsAdded.size} items")
			appendLine("Removed ${info.itemsRemoved.size} items")
			appendLine("Updated ${info.itemsUpdated.size} items")
		})

		if (info.itemsAdded.any() || info.itemsRemoved.any())
			dataRefreshService.lastLibraryChange = Instant.now()
	}

	private fun onPlayMessage(message: PlayMessage) {
		if (!isSignedIn()) return Timber.i("Not playing: nobody is signed in")
		val itemIds = message.data?.itemIds ?: return
		val command = message.data?.playCommand
		if (command == PlayCommand.PLAY_NEXT || command == PlayCommand.PLAY_LAST) {
			// What plays goes on. A video has no queue to add to
			if (openVideoPlayers.any) return Timber.i("Not queueing items: a video is playing")
			if (mediaManager.hasAudioQueueItems()) return addToQueue(itemIds)
		}

		runCatching {
			playbackHelper.retrieveAndPlay(
				itemIds,
				command == PlayCommand.PLAY_SHUFFLE,
				message.data?.startPositionTicks,
				message.data?.startIndex,
				context
			)
		}.onFailure { Timber.w(it, "Failed to start playback") }
	}

	/** At the end of the queue, also for "play next": it can not take entries in between. */
	private fun addToQueue(itemIds: List<UUID>) {
		lifecycle.coroutineScope.launch(Dispatchers.Main) {
			val items = try {
				withContext(Dispatchers.IO) { api.itemsById(idsToPlay(itemIds, null, SdkPlaybackHelper.ITEM_QUERY_LIMIT)) }
			} catch (err: ApiClientException) {
				return@launch Timber.w(err, "Unable to load items for the queue")
			}
			mediaManager.addToAudioQueue(items.filter { it.mediaType == MediaType.AUDIO })
		}
	}

	private suspend fun onDisplayContent(itemId: UUID, itemKind: BaseItemKind) = withContext(Dispatchers.Main) {
		if (!isSignedIn()) {
			Timber.i("Not launching $itemId: nobody is signed in")
			return@withContext
		}
		if (openVideoPlayers.any) {
			Timber.i("Not launching $itemId: playback in progress")
			return@withContext
		}

		Timber.i("Launching $itemId")

		when (itemKind) {
			BaseItemKind.USER_VIEW,
			BaseItemKind.COLLECTION_FOLDER -> {
				val item = try {
					withContext(Dispatchers.IO) { api.userLibraryApi.getItem(itemId = itemId).content }
				} catch (err: ApiClientException) {
					Timber.w(err, "Unable to load $itemId for remote control")
					return@withContext
				}
				navigationRepository.navigate(ItemLauncherHelper.getUserViewDestination(item))
			}

			else -> navigationRepository.navigate(Destinations.itemDetails(itemId))
		}
	}

	private fun onDisplayMessage(header: String?, text: String?) {
		val toastMessage = buildString {
			if (!header.isNullOrBlank()) append(header, ": ")
			append(text)
		}

		// Don't hold up the socket's message handling until the main thread shows the toast
		lifecycle.coroutineScope.launch(Dispatchers.Main) {
			Toast.makeText(context, toastMessage, Toast.LENGTH_LONG).show()
		}
	}
}
