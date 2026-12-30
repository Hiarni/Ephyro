package org.jellyfin.androidtv.ui.tv.details

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.repository.fitsPlaylist
import org.jellyfin.androidtv.data.repository.offersWatchlist
import org.jellyfin.androidtv.data.repository.onWatchlist
import org.jellyfin.androidtv.util.sdk.canPlay
import org.jellyfin.androidtv.util.sdk.compat.canResume
import org.jellyfin.androidtv.util.sdk.isLiveTv
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType
import java.time.LocalDateTime
import kotlin.time.Duration
import org.jellyfin.androidtv.data.repository.ExternalPlayer
import org.jellyfin.androidtv.ui.playback.hasTrackChoice

/** The buttons of a details page, in the order they stand in. */
enum class DetailAction(@StringRes val text: Int, @DrawableRes val icon: Int, val iconPadding: Int = 0) {
	RESUME(R.string.lbl_play_next_up, R.drawable.ic_resume, 2),
	PLAY(R.string.lbl_play, R.drawable.ic_play, 2),
	QUEUE(R.string.button_queue, R.drawable.ic_add, 2),
	SHUFFLE(R.string.lbl_shuffle_all, R.drawable.ic_shuffle, 2),
	INSTANT_MIX(R.string.lbl_instant_mix, R.drawable.ic_mix),
	VERSIONS(R.string.select_version, R.drawable.ic_guide),
	TRACKS(R.string.detail_tracks, R.drawable.ic_tune),
	TRAILER(R.string.lbl_play_trailers, R.drawable.ic_trailer),
	RECORD(R.string.lbl_record, R.drawable.ic_record, 4),
	RECORD_SERIES(R.string.lbl_record_series, R.drawable.ic_record_series, 4),
	SERIES_SETTINGS(R.string.lbl_series_settings, R.drawable.ic_settings, 2),
	WATCHLIST(R.string.watchlist_mark, R.drawable.ic_bookmark, 2),
	WATCHED(R.string.lbl_watched, R.drawable.ic_watch),
	FAVORITE(R.string.lbl_favorite, R.drawable.ic_heart, 2),
	PLAYLIST(R.string.playlist_button, R.drawable.ic_add, 2),
	PREVIOUS_EPISODE(R.string.lbl_previous_episode, R.drawable.ic_previous_episode, 3),
	GO_TO_SERIES(R.string.lbl_goto_series, R.drawable.ic_tv),
	OPEN_ARTIST(R.string.lbl_open_artist, R.drawable.ic_user, 4),
	DELETE(R.string.lbl_delete, R.drawable.ic_delete),
	CANCEL_SERIES(R.string.lbl_cancel_series, R.drawable.ic_trash),
	MORE(R.string.lbl_other_options, R.drawable.ic_more),

	/** Only in the menu of [MORE], once for each installed player. */
	PLAY_WITH(R.string.play_with, R.drawable.ic_play),
}

/** What the wide button in front says. */
sealed interface ResumeLabel {
	/** With the [minutesLeft] when the episode was started. */
	data class Episode(val season: Int, val episode: Int, val minutesLeft: Int? = null) : ResumeLabel
	data object NextUp : ResumeLabel
	data class Position(val position: Duration) : ResumeLabel

	/** In a playlist. */
	data class Title(val number: Int, val total: Int) : ResumeLabel
}

data class DetailButton(
	val action: DetailAction,
	/** Lit: recorded, watched, favorite. */
	val active: Boolean = false,
	@StringRes val text: Int = action.text,
	/** Only on the resume button. */
	val resume: ResumeLabel? = null,
	/** Only with [DetailAction.PLAY_WITH]. */
	val player: ExternalPlayer? = null,
)

/** The buttons in the row, and those that only the menu of "more" offers. */
data class DetailButtons(val shown: List<DetailButton>, val menu: List<DetailButton>)

/** What the buttons depend on besides the title itself. */
data class DetailRights(
	/** The user may plan and delete recordings. */
	val manageRecordings: Boolean,
	/** There is a trailer, on the server or in an app that is installed. */
	val trailer: Boolean,
	val preroll: Duration = Duration.ZERO,
	/** Other apps this video can be given to. */
	val players: List<ExternalPlayer> = emptyList(),
	/** Videos play in another app, which chooses the tracks itself. */
	val playsExternal: Boolean = false,
)

object DetailActions {
	private const val MAX_BUTTONS = 5

	/** The wide resume button takes the room of one more button. */
	private const val MAX_BUTTONS_RESUME = 4

	/** The buttons that move into the menu when there are too many, the first one first. */
	private val collapsible = listOf(
		DetailAction.PLAYLIST,
		DetailAction.GO_TO_SERIES,
		DetailAction.FAVORITE,
		DetailAction.SHUFFLE,
		DetailAction.TRAILER,
		DetailAction.QUEUE,
		DetailAction.WATCHLIST,
		DetailAction.TRACKS,
	)

	/** Who started a title found it already: then the watchlist is the first to go. */
	private val collapsibleStarted = listOf(DetailAction.PLAYLIST, DetailAction.WATCHLIST) + (collapsible - DetailAction.PLAYLIST - DetailAction.WATCHLIST)
	private val menuOrder = listOf(
		DetailAction.TRACKS,
		DetailAction.QUEUE,
		DetailAction.SHUFFLE,
		DetailAction.TRAILER,
		DetailAction.WATCHLIST,
		DetailAction.FAVORITE,
		DetailAction.PLAYLIST,
		DetailAction.GO_TO_SERIES,
	)

	fun buttons(state: DetailState, rights: DetailRights, now: LocalDateTime, layout: DetailLayout = DetailLayout()): DetailButtons {
		val all = all(state, rights, now)
		// The page of a person has one button only: without any the focus had no place in the header
		val wanted = all.filter { it.action in DetailLayout.fixedButtons || it.action.name !in layout.hidden }.ifEmpty { all }
		val players = if (state.isSingleVideo) rights.players.map { DetailButton(DetailAction.PLAY_WITH, player = it) } else emptyList()
		return overflow(layout.ordered(wanted) { it.action.name }, custom = layout.order.isNotEmpty(), inMenu = players)
	}

	private val DetailState.isSingleVideo
		get() = seriesTimer == null && program == null && item.type in singleVideos && item.canPlay()
	private val singleVideos = setOf(BaseItemKind.MOVIE, BaseItemKind.EPISODE, BaseItemKind.VIDEO, BaseItemKind.RECORDING)

	/** Every button the title has. */
	fun all(state: DetailState, rights: DetailRights, now: LocalDateTime): List<DetailButton> = buildList {
		playback(state, rights)
		if (state.seriesTimer != null) {
			add(DetailButton(DetailAction.SERIES_SETTINGS))
			add(DetailButton(DetailAction.CANCEL_SERIES))
			return@buildList
		}
		if (state.versions.size > 1) add(DetailButton(DetailAction.VERSIONS))
		if (!rights.playsExternal && state.isSingleVideo && state.mediaSource?.hasTrackChoice == true) add(DetailButton(DetailAction.TRACKS))
		if (rights.trailer) add(DetailButton(DetailAction.TRAILER))
		if (rights.manageRecordings) recording(state, now)
		userData(state)
		if (state.item.fitsPlaylist()) add(DetailButton(DetailAction.PLAYLIST))
		if (state.item.type == BaseItemKind.EPISODE && state.item.seriesId != null) {
			if (state.previous != null) add(DetailButton(DetailAction.PREVIOUS_EPISODE))
			add(DetailButton(DetailAction.GO_TO_SERIES))
		}
		val mayDelete = state.item.canDelete == true && (state.item.type != BaseItemKind.RECORDING || rights.manageRecordings)
		if (mayDelete) add(DetailButton(DetailAction.DELETE))
	}

	private fun MutableList<DetailButton>.playback(state: DetailState, rights: DetailRights) {
		val item = state.item
		// The page of a series recording has nothing to play, what it shows only looks like a folder
		if (state.seriesTimer != null || !item.canPlay()) return
		val isFolder = item.isFolder == true
		val isArtist = item.type == BaseItemKind.MUSIC_ARTIST
		if (canResume(state)) add(DetailButton(DetailAction.RESUME, resume = resumeLabel(state, rights.preroll)))
		val play = when {
			item.isLiveTv() -> R.string.lbl_tune_to_channel
			isFolder -> R.string.lbl_play_all
			else -> R.string.lbl_play
		}
		add(DetailButton(DetailAction.PLAY, text = play))
		if (isMusic(state)) add(DetailButton(DetailAction.QUEUE))
		if (isFolder || isArtist) add(DetailButton(DetailAction.SHUFFLE))
		if (isArtist) add(DetailButton(DetailAction.INSTANT_MIX))
	}

	private fun isMusic(state: DetailState) = when (state.item.type) {
		BaseItemKind.MUSIC_ALBUM, BaseItemKind.MUSIC_ARTIST, BaseItemKind.AUDIO -> true
		BaseItemKind.PLAYLIST -> state.item.mediaType == MediaType.AUDIO
		else -> false
	}

	/** A started series that is not finished, or a title with a saved position. */
	fun canResume(state: DetailState): Boolean {
		val item = state.item
		if (item.canResume) return true
		if (item.type != BaseItemKind.SERIES || item.userData?.played == true) return false
		// Started, but only specials or episodes without a number are left: the server names none to go on with
		if (state.nextUpKnown && state.nextUp == null) return false
		return (item.userData?.playedPercentage ?: 0.0) > 0 || state.nextUp?.canResume == true
	}

	private fun resumeLabel(state: DetailState, preroll: Duration): ResumeLabel {
		if (state.item.type != BaseItemKind.SERIES) return ResumeLabel.Position(resumePosition(state.item, preroll))
		val season = state.nextUp?.parentIndexNumber
		val episode = state.nextUp?.indexNumber
		return if (season != null && episode != null) 
			ResumeLabel.Episode(season, episode, EpisodeTexts.minutesLeft(state.nextUp)) else ResumeLabel.NextUp
	}

	private fun MutableList<DetailButton>.recording(state: DetailState, now: LocalDateTime) {
		val program = state.program ?: return
		val end = state.item.endDate ?: program.endDate
		if (end != null && end.isAfter(now)) add(DetailButton(DetailAction.RECORD, active = program.timerId != null))
		if (program.isSeries != true) return
		add(DetailButton(DetailAction.RECORD_SERIES, active = program.seriesTimerId != null))
		if (program.seriesTimerId != null) add(DetailButton(DetailAction.SERIES_SETTINGS))
	}

	private fun MutableList<DetailButton>.userData(state: DetailState) {
		val userData = state.item.userData ?: return
		if (state.program != null) return
		if (state.title.offersWatchlist()) {
			val marked = state.title.userData.onWatchlist
			add(DetailButton(DetailAction.WATCHLIST, active = marked, text = if (marked) R.string.watchlist_marked else R.string.watchlist_mark))
		}
		if (state.item.type != BaseItemKind.MUSIC_ARTIST && !state.isPerson) {
			add(DetailButton(DetailAction.WATCHED, active = userData.played))
		}
		add(DetailButton(DetailAction.FAVORITE, active = userData.isFavorite))
	}

	/**
	 * Moves the least important buttons into a menu until the rest and the button of the menu fit. In an order the user
	 * made ([custom]) those at the end are the least important ones. [inMenu] is only there, before the others.
	 */
	internal fun overflow(all: List<DetailButton>, custom: Boolean = false, inMenu: List<DetailButton> = emptyList()): DetailButtons {
		val started = all.any { it.action == DetailAction.RESUME }
		val max = if (started) MAX_BUTTONS_RESUME else MAX_BUTTONS
		val shown = all.toMutableList()
		val hidden = mutableListOf<DetailButton>()
		val candidates = if (custom) all.map { it.action }.filter { it !in DetailLayout.fixedButtons }.reversed()
			else if (started) collapsibleStarted else collapsible
		for (action in candidates) {
			// Once something moved, the button that opens the menu needs a place as well
			val menu = if (hidden.isEmpty() && inMenu.isEmpty()) 0 else 1
			if (shown.size + menu <= max) break
			val button = shown.firstOrNull { it.action == action } ?: continue
			shown.remove(button)
			hidden.add(button)
		}
		if (hidden.isEmpty() && inMenu.isEmpty()) return DetailButtons(shown, emptyList())
		val menu = hidden.sortedBy { if (custom) all.indexOf(it) else menuOrder.indexOf(it.action) }.map { button ->
			// More room than below a button: the menu says it in full
			when (button.action) {
				DetailAction.QUEUE -> button.copy(text = R.string.lbl_add_to_queue)
				DetailAction.PLAYLIST -> button.copy(text = R.string.playlist_add)
				DetailAction.WATCHLIST -> button.copy(text = if (button.active) R.string.watchlist_remove else R.string.watchlist_add)
				DetailAction.FAVORITE -> button.copy(text = if (button.active) R.string.lbl_remove_favorite else R.string.lbl_add_favorite)
				else -> button
			}
		}
		return DetailButtons(shown + DetailButton(DetailAction.MORE), inMenu + menu)
	}
}
