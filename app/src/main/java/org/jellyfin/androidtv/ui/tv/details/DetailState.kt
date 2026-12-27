package org.jellyfin.androidtv.ui.tv.details

import org.jellyfin.androidtv.util.sdk.compat.canResume
import org.jellyfin.androidtv.util.sdk.getFirstPerson
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.PersonKind
import org.jellyfin.sdk.model.api.SeriesTimerInfoDto
import org.jellyfin.sdk.model.extensions.ticks
import java.time.LocalDateTime
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.toJavaDuration

private const val SUMMARY_LINES = 4
private const val SUMMARY_LINES_PERSON = 9

/** Everything a details page knows about what it shows. */
data class DetailState(
	/** The title; with several versions the chosen one. */
	val item: BaseItemDto,
	/** The broadcast with its timers, when the page was opened from the guide or a channel. */
	val program: BaseItemDto? = null,
	/** The series recording this page is about; [item] is made from it then. */
	val seriesTimer: SeriesTimerInfoDto? = null,
	/** The versions in the order the title came with, which does not change with the chosen one. */
	val versions: List<MediaSourceInfo> = item.mediaSources.orEmpty(),
	val version: Int = 0,
	/** The next episode of a series, null as long as it is not known or when there is none. */
	val nextUp: BaseItemDto? = null,
	/** The server answered: without [nextUp] there is none. */
	val nextUpKnown: Boolean = false,
	/** The seasons of a series as the server has them; null until it answered. */
	val seasonList: List<BaseItemDto>? = null,
	/** The episode before this one. */
	val previous: UUID? = null,
	/**
	 * The title the page was opened for: header, backdrop and rows stay with it. Only what is played, its position, its
	 * marks and its length belong to the chosen version, [item].
	 */
	val title: BaseItemDto = item,
) {
	/** The file the technical badges of the header describe. */
	val mediaSource: MediaSourceInfo?
		get() = versions.getOrNull(version)?.let { chosen -> item.mediaSources?.firstOrNull { it.id == chosen.id } ?: chosen }
			?: item.mediaSources?.firstOrNull()

	/** The state with a newer [item]; it is the title too, unless another version is chosen. */
	fun with(item: BaseItemDto) = copy(item = item, title = if (item.id == title.id) item else title)

	val isPerson get() = item.type == BaseItemKind.PERSON
	val summaryLines get() = if (isPerson) SUMMARY_LINES_PERSON else SUMMARY_LINES

	/** People have no genres that say anything. */
	val genres: List<String> get() = if (isPerson) emptyList() else title.genres.orEmpty()

	val director: String?
		get() = when (item.type) {
			BaseItemKind.PERSON, BaseItemKind.MUSIC_ARTIST, BaseItemKind.SERIES -> null
			else -> title.getFirstPerson(PersonKind.DIRECTOR)?.name?.takeIf { it.isNotBlank() }
		}

	/** Seasons of a series. */
	val seasons: Int?
		get() {
			if (item.type != BaseItemKind.SERIES) return null
			// The server counts the specials as a season
			val count = seasonList?.takeIf { it.isNotEmpty() }?.count { !it.isSpecials } ?: item.childCount
			return count?.takeIf { it > 0 }
		}

	/** The logo of the series says nothing about the episode or season: its own name has to stand below. */
	val isLogoOfParent: Boolean get() = title.imageTags?.containsKey(ImageType.LOGO) != true

	/** When it would be over if it was started (or resumed) [now]; a broadcast ends when it ends. */
	fun endsAt(now: LocalDateTime): LocalDateTime? {
		if (item.type == BaseItemKind.PERSON || item.type == BaseItemKind.MUSIC_ARTIST) return null
		if (item.type == BaseItemKind.PROGRAM) item.endDate?.let { return it }
		val runtime = item.runTimeTicks?.ticks?.takeIf { it > Duration.ZERO } ?: return null
		val position = if (item.canResume) item.userData?.playbackPositionTicks?.ticks ?: Duration.ZERO else Duration.ZERO
		return now.plus((runtime - position).coerceAtLeast(Duration.ZERO).toJavaDuration())
	}
}

/** Where [item] goes on: the saved position less the [preroll] of the settings, never before the start. */
fun resumePosition(item: BaseItemDto, preroll: Duration): Duration =
	((item.userData?.playbackPositionTicks?.ticks ?: Duration.ZERO) - preroll).coerceAtLeast(Duration.ZERO)
