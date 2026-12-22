package org.jellyfin.androidtv.ui.itemhandling

import org.jellyfin.androidtv.constant.LiveTvOption
import org.jellyfin.androidtv.constant.QueryType
import org.jellyfin.androidtv.util.sdk.compat.copyWithDisplayPreferencesId
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SeriesTimerInfoDto
import org.jellyfin.sdk.model.api.SortOrder
import java.util.UUID

/** What OK on a card leads to. */
sealed interface ItemLaunchAction {
	/** Nothing (a photo outside a query, a card without the needed ids). */
	data object None : ItemLaunchAction

	/** A library tile: smart screen or grid, by library type and preference. */
	data class UserView(val item: BaseItemDto) : ItemLaunchAction
	data class Details(val itemId: UUID) : ItemLaunchAction
	data class TrackList(val itemId: UUID) : ItemLaunchAction
	data class FolderBrowser(val item: BaseItemDto) : ItemLaunchAction
	data class CollectionBrowser(val item: BaseItemDto) : ItemLaunchAction
	data class LibraryBrowser(val item: BaseItemDto) : ItemLaunchAction
	data class PhotoPlayer(val itemId: UUID, val sortBy: ItemSortBy?, val sortOrder: SortOrder?) : ItemLaunchAction
	data object NowPlaying : ItemLaunchAction
	data class PlayFromQueue(val entry: QueueEntry) : ItemLaunchAction

	/** Only this track (search results). */
	data class PlayTrack(val item: BaseItemDto) : ItemLaunchAction

	/** The tracks of the row, starting at [index]. */
	data class PlayTracks(val items: List<BaseItemDto>, val index: Int) : ItemLaunchAction

	/** Load what to play for [item] (parts, intros) and play it. */
	data class Play(val item: BaseItemDto, val allowIntros: Boolean) : ItemLaunchAction

	/** Load the item and play it from the chapter mark. */
	data class PlayChapter(val itemId: UUID, val positionMs: Int) : ItemLaunchAction
	data class ChannelDetails(val programId: UUID, val channelId: UUID, val program: BaseItemDto) : ItemLaunchAction

	/** Load the channel of a program and play it. */
	data class PlayProgramChannel(val channelId: UUID) : ItemLaunchAction

	/** Load the channel, then what to play for it, and tune in. */
	data class TuneChannel(val channelId: UUID) : ItemLaunchAction

	/** Load the recording and play it. */
	data class PlayRecording(val itemId: UUID) : ItemLaunchAction
	data class SeriesTimerDetails(val itemId: UUID, val seriesTimer: SeriesTimerInfoDto) : ItemLaunchAction
	data object LiveTvGuide : ItemLaunchAction
	data object LiveTvRecordings : ItemLaunchAction
	data object LiveTvSeriesRecordings : ItemLaunchAction
	data object LiveTvSchedule : ItemLaunchAction
}

/** The click rules of the cards (formerly ItemLauncher.launch). */
object ItemLaunchRules {
	private const val TICKS_PER_MS = 10_000L

	fun decide(rowItem: BaseRowItem, context: LaunchContext, audio: AudioState): ItemLaunchAction = when (rowItem.baseRowType) {
		BaseRowType.BaseItem -> rowItem.baseItem?.let { baseItem(rowItem, it, context, audio) } ?: ItemLaunchAction.None
		BaseRowType.Person -> rowItem.itemId?.let(ItemLaunchAction::Details) ?: ItemLaunchAction.None
		BaseRowType.Chapter -> chapter(rowItem)
		BaseRowType.LiveTvProgram -> program(rowItem)
		BaseRowType.LiveTvChannel -> rowItem.baseItem?.let { ItemLaunchAction.TuneChannel(it.id) } ?: ItemLaunchAction.None
		BaseRowType.LiveTvRecording -> recording(rowItem)
		BaseRowType.SeriesTimer -> seriesTimer(rowItem)
		BaseRowType.GridButton -> gridButton(rowItem)
	}

	private fun baseItem(rowItem: BaseRowItem, item: BaseItemDto, context: LaunchContext, audio: AudioState) = when (item.type) {
		BaseItemKind.USER_VIEW, BaseItemKind.COLLECTION_FOLDER -> ItemLaunchAction.UserView(item)
		BaseItemKind.SERIES, BaseItemKind.MUSIC_ARTIST -> ItemLaunchAction.Details(item.id)
		BaseItemKind.MUSIC_ALBUM, BaseItemKind.PLAYLIST -> ItemLaunchAction.TrackList(item.id)
		BaseItemKind.AUDIO -> track(item, context, audio)
		BaseItemKind.SEASON -> ItemLaunchAction.FolderBrowser(item)
		BaseItemKind.BOX_SET -> ItemLaunchAction.CollectionBrowser(item)
		BaseItemKind.PHOTO ->
			if (context.queryType == null) ItemLaunchAction.None
			else ItemLaunchAction.PhotoPlayer(item.id, context.sortBy, context.sortOrder)

		else -> when {
			// The grid keeps size, sort and view under the display preferences id; without one the item id is the
			// key. Users have settings stored under it, so it must never change.
			item.isFolder == true -> ItemLaunchAction.LibraryBrowser(
				if (item.displayPreferencesId == null) item.copyWithDisplayPreferencesId(item.id.toString()) else item
			)

			rowItem.selectAction == BaseRowItemSelectAction.ShowDetails -> ItemLaunchAction.Details(item.id)
			// Intros only before films
			else -> ItemLaunchAction.Play(item, allowIntros = item.type == BaseItemKind.MOVIE)
		}
	}

	private fun track(item: BaseItemDto, context: LaunchContext, audio: AudioState): ItemLaunchAction {
		val queue = context.audioQueue
		return when {
			queue != null && audio.hasQueueItems && item.id == audio.currentItem?.id -> ItemLaunchAction.NowPlaying
			queue != null && audio.hasQueueItems && queue.index < audio.queueSize -> ItemLaunchAction.PlayFromQueue(queue.entry)
			context.queryType == QueryType.Search -> ItemLaunchAction.PlayTrack(item)
			else -> playTracks(item, context)
		}
	}

	/**
	 * The tracks of the row from the clicked one. Only tracks: in a folder that mixes songs with sub folders, videos or
	 * photos the queue would otherwise try to play those too. The start position counts the tracks before the click.
	 */
	private fun playTracks(item: BaseItemDto, context: LaunchContext): ItemLaunchAction {
		// The context position, unless it points elsewhere (a leanback adapter position counts cards without an item)
		val clicked = context.index.takeIf { context.items.getOrNull(it)?.baseItem?.id == item.id }
			?: context.items.indexOfFirst { it.baseItem?.id == item.id }
		// Not part of the row: it is all there is to play
		if (clicked < 0) return ItemLaunchAction.PlayTrack(item)

		val tracks = ArrayList<BaseItemDto>(context.items.size)
		var index = 0
		context.items.forEachIndexed { position, rowItem ->
			val track = rowItem.baseItem?.takeIf { it.type == BaseItemKind.AUDIO } ?: return@forEachIndexed
			if (position < clicked) index++
			tracks += track
		}
		return ItemLaunchAction.PlayTracks(tracks, index)
	}

	private fun chapter(rowItem: BaseRowItem): ItemLaunchAction {
		val chapter = (rowItem as? ChapterItemInfoBaseRowItem)?.chapterInfo ?: return ItemLaunchAction.None
		return ItemLaunchAction.PlayChapter(chapter.itemId, (chapter.startPositionTicks / TICKS_PER_MS).toInt())
	}

	private fun program(rowItem: BaseRowItem): ItemLaunchAction {
		val program = rowItem.baseItem ?: return ItemLaunchAction.None
		val channelId = program.channelId ?: return ItemLaunchAction.None
		return when (rowItem.selectAction) {
			BaseRowItemSelectAction.ShowDetails -> ItemLaunchAction.ChannelDetails(program.id, channelId, program)
			BaseRowItemSelectAction.Play -> ItemLaunchAction.PlayProgramChannel(channelId)
		}
	}

	private fun recording(rowItem: BaseRowItem): ItemLaunchAction {
		val recording = rowItem.baseItem ?: return ItemLaunchAction.None
		return when (rowItem.selectAction) {
			BaseRowItemSelectAction.ShowDetails -> ItemLaunchAction.Details(recording.id)
			BaseRowItemSelectAction.Play -> ItemLaunchAction.PlayRecording(recording.id)
		}
	}

	private fun seriesTimer(rowItem: BaseRowItem): ItemLaunchAction {
		val timer = (rowItem as? SeriesTimerInfoDtoBaseRowItem)?.seriesTimerInfo ?: return ItemLaunchAction.None
		val itemId = rowItem.itemId ?: return ItemLaunchAction.None
		return ItemLaunchAction.SeriesTimerDetails(itemId, timer)
	}

	private fun gridButton(rowItem: BaseRowItem) = when ((rowItem as? GridButtonBaseRowItem)?.gridButton?.id) {
		LiveTvOption.LIVE_TV_GUIDE_OPTION_ID -> ItemLaunchAction.LiveTvGuide
		LiveTvOption.LIVE_TV_RECORDINGS_OPTION_ID -> ItemLaunchAction.LiveTvRecordings
		LiveTvOption.LIVE_TV_SERIES_OPTION_ID -> ItemLaunchAction.LiveTvSeriesRecordings
		LiveTvOption.LIVE_TV_SCHEDULE_OPTION_ID -> ItemLaunchAction.LiveTvSchedule
		else -> ItemLaunchAction.None
	}
}
