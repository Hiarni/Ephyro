package org.jellyfin.androidtv.ui.tv.rows

import org.jellyfin.androidtv.constant.ChangeTriggerType
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.data.model.SeenDeletions
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.LocationType
import java.time.Instant
import java.util.UUID

/** How long a row waits before it asks again after a failure; the last one repeats. */
val ROW_RETRY_DELAYS_MS = listOf(2_000L, 5_000L, 10_000L, 30_000L)

/** Rows reload this long after coming back, so the way in stays smooth. */
const val ROW_RETURN_DELAY_MS = 1_500L

enum class RowsStatus {
	/** Rows are still on their way. */
	LOADING,

	/** At least one row is shown. */
	READY,

	/** Every row answered and has nothing to show. */
	EMPTY,

	/** Nothing to show because the server does not answer; it is asked again in the background. */
	UNREACHABLE,
}

/** What happened elsewhere (player, details page, library changes), read when a screen of rows is shown again. */
interface RowRefreshSignals {
	fun deletedItemId(): UUID?

	/** This screen dropped the item. The others that show it still have to. */
	fun deletionHandled()

	/** When [trigger] happened last, or null. */
	fun last(trigger: ChangeTriggerType): Instant?

	/** Waits a moment for the server to know the playback that ended here last. */
	suspend fun awaitPlaybackReported() = Unit
}

/**
 * Whether this is the item [id] that was deleted. A cancelled recording is told by its program: that leaves the lists of
 * what will be recorded (made with TimerInfoDto.toProgram, virtual), but goes on running in all others.
 * With a series or season its episodes are gone too, with an album its songs.
 */
fun BaseItemDto.isDeleted(id: UUID): Boolean = when (this.id) {
	id -> type != BaseItemKind.PROGRAM || locationType == LocationType.VIRTUAL
	else -> seriesId == id || seasonId == id || albumId == id
}

class DataRefreshRowSignals(private val service: DataRefreshService) : RowRefreshSignals {
	private val deletions = SeenDeletions(service)

	override fun deletedItemId(): UUID? = deletions.id

	override fun deletionHandled() = deletions.handled()

	override suspend fun awaitPlaybackReported() = service.awaitPlaybackReported()

	override fun last(trigger: ChangeTriggerType): Instant? = when (trigger) {
		ChangeTriggerType.LibraryUpdated -> service.lastLibraryChange
		ChangeTriggerType.MoviePlayback -> service.lastMoviePlayback
		ChangeTriggerType.TvPlayback -> service.lastTvPlayback
		ChangeTriggerType.MusicPlayback -> service.lastPlayback
		ChangeTriggerType.FavoriteUpdate -> service.lastFavoriteUpdate
		ChangeTriggerType.UserDataUpdate -> service.lastUserDataUpdate
	}
}
