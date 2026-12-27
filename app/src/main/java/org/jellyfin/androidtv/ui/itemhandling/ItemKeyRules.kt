package org.jellyfin.androidtv.ui.itemhandling

import android.view.KeyEvent
import org.jellyfin.androidtv.util.sdk.canPlay
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType
import java.util.UUID

/** What PLAY, PLAY_PAUSE, MENU or Y on a card leads to. */
sealed interface ItemKeyResult {
	/** Not consumed: the key travels on, while music plays to its media session. */
	data object Pass : ItemKeyResult

	/** Consumed without anything to do (MENU on cards that have no menu). */
	data object Consumed : ItemKeyResult

	/** Consumed: show these entries as a menu at the card. */
	data class Menu(val entries: List<ItemMenuEntry>) : ItemKeyResult

	/** Consumed: load the item and play it. */
	data class Play(val itemId: UUID) : ItemKeyResult

	/** Consumed: slideshow from this photo, sorted by name ascending. */
	data class Slideshow(val itemId: UUID) : ItemKeyResult
}

/** The key rules of the cards (formerly KeyProcessor.handleKey), applied on key up. */
object ItemKeyRules {
	private val menuTypes = setOf(
		BaseItemKind.MOVIE,
		BaseItemKind.EPISODE,
		BaseItemKind.TV_CHANNEL,
		BaseItemKind.VIDEO,
		BaseItemKind.PROGRAM,
		BaseItemKind.SERIES,
		BaseItemKind.SEASON,
		BaseItemKind.BOX_SET,
		BaseItemKind.MUSIC_ALBUM,
		BaseItemKind.MUSIC_ARTIST,
		BaseItemKind.PLAYLIST,
		BaseItemKind.AUDIO,
		BaseItemKind.AUDIO_BOOK,
		BaseItemKind.MUSIC_VIDEO,
		BaseItemKind.TRAILER,
	)

	fun decide(keyCode: Int, rowItem: BaseRowItem, audio: AudioState): ItemKeyResult = when (keyCode) {
		KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> play(rowItem, audio)
		// MENU is consumed on every card, also where no menu opens, so it never reaches other handlers
		KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_BUTTON_Y -> menu(rowItem, audio) ?: ItemKeyResult.Consumed
		else -> ItemKeyResult.Pass
	}

	private fun menu(rowItem: BaseRowItem, audio: AudioState): ItemKeyResult? {
		if (rowItem.baseRowType != BaseRowType.BaseItem) return null
		val item = rowItem.baseItem ?: return null
		if (item.type !in menuTypes) return null
		return ItemKeyResult.Menu(ItemMenuModel.menu(rowItem, item.userData, audio))
	}

	private fun play(rowItem: BaseRowItem, audio: AudioState): ItemKeyResult {
		val item = rowItem.baseItem
		val isPhoto = rowItem.baseRowType == BaseRowType.BaseItem && item?.type == BaseItemKind.PHOTO
		// While music plays the media session takes the key (pause, resume); only a photo still starts its slideshow
		if (audio.isPlaying && !isPhoto) return ItemKeyResult.Pass

		return when (rowItem.baseRowType) {
			BaseRowType.BaseItem -> if (item.canPlay()) playItem(rowItem, requireNotNull(item), audio) else ItemKeyResult.Pass
			BaseRowType.LiveTvChannel,
			BaseRowType.LiveTvRecording -> rowItem.itemId?.let(ItemKeyResult::Play) ?: ItemKeyResult.Pass
			// A program plays its channel
			BaseRowType.LiveTvProgram -> item?.channelId?.let(ItemKeyResult::Play) ?: ItemKeyResult.Pass
			BaseRowType.Person,
			BaseRowType.Chapter,
			BaseRowType.GridButton,
			BaseRowType.SeriesTimer -> ItemKeyResult.Pass
		}
	}

	private fun playItem(rowItem: BaseRowItem, item: BaseItemDto, audio: AudioState): ItemKeyResult = when (item.type) {
		BaseItemKind.AUDIO ->
			if (rowItem is AudioQueueBaseRowItem) ItemKeyResult.Menu(ItemMenuModel.menu(rowItem, item.userData, audio))
			else ItemKeyResult.Play(item.id)

		BaseItemKind.MOVIE,
		BaseItemKind.EPISODE,
		BaseItemKind.TV_CHANNEL,
		BaseItemKind.VIDEO,
		BaseItemKind.PROGRAM,
		BaseItemKind.AUDIO_BOOK,
		BaseItemKind.MUSIC_VIDEO,
		BaseItemKind.TRAILER -> ItemKeyResult.Play(item.id)

		BaseItemKind.SERIES,
		BaseItemKind.SEASON,
		BaseItemKind.BOX_SET -> ItemKeyResult.Menu(ItemMenuModel.playMenu(item, isMusic = false))

		BaseItemKind.MUSIC_ALBUM,
		BaseItemKind.MUSIC_ARTIST -> ItemKeyResult.Menu(ItemMenuModel.playMenu(item, isMusic = true))

		BaseItemKind.PLAYLIST -> ItemKeyResult.Menu(ItemMenuModel.playMenu(item, isMusic = item.mediaType == MediaType.AUDIO))
		BaseItemKind.PHOTO -> ItemKeyResult.Slideshow(item.id)
		else -> ItemKeyResult.Pass
	}
}
