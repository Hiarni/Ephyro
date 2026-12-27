package org.jellyfin.androidtv.util.sdk

import android.content.Context
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.data.model.ChapterItemInfo
import org.jellyfin.androidtv.util.TimeUtils
import org.jellyfin.androidtv.util.apiclient.chapterImages
import org.jellyfin.androidtv.util.getQuantityString
import org.jellyfin.androidtv.util.getTimeFormatter
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.LocationType
import org.jellyfin.sdk.model.api.PersonKind
import org.jellyfin.sdk.model.api.PlayAccess
import java.time.LocalDateTime

fun BaseItemDto.getSeasonEpisodeName(context: Context): String {
	val seasonNumber = when {
		type == BaseItemKind.EPISODE
			&& parentIndexNumber != null
			&& parentIndexNumber != 0 ->
			context.getString(R.string.lbl_season_number, parentIndexNumber)

		else -> null
	}

	val episodeNumber = when {
		type != BaseItemKind.EPISODE -> indexNumber?.toString()
		parentIndexNumber == 0 -> context.getString(R.string.lbl_special)
		else -> indexNumber?.let { start ->
			indexNumberEnd?.let { end -> context.getString(R.string.lbl_episode_range, start, end) }
				?: context.getString(R.string.lbl_episode_number, start)
		}
	}

	return listOfNotNull(seasonNumber, episodeNumber).joinToString(":")
}

fun BaseItemDto.getDisplayName(context: Context): String {
	val nameSeparator = when (type) {
		BaseItemKind.EPISODE -> " — "
		else -> ". "
	}

	return listOfNotNull(getSeasonEpisodeName(context), name)
		.filter { it.isNotEmpty() }
		.joinToString(nameSeparator)
}


fun BaseItemDto?.canPlay() = this != null
	&& playAccess != PlayAccess.NONE
	&& isPlaceHolder != true
	&& (type != BaseItemKind.EPISODE || locationType != LocationType.VIRTUAL)
	&& type != BaseItemKind.PERSON
	&& (isFolder != true || childCount?.takeIf { it > 0 } != null)

fun BaseItemDto.isLiveTv() = type == BaseItemKind.PROGRAM || type == BaseItemKind.LIVE_TV_CHANNEL
fun BaseItemDto.isNew() = isSeries == true && isNews != true && isRepeat != true

fun BaseItemDto.getProgramSubText(context: Context) = buildString {
	// Add the channel name if set
	channelName?.let { append(channelName, " - ") }

	// Add season and episode info if available
	if (parentIndexNumber != null && parentIndexNumber != 0) {
		append(context.getString(R.string.lbl_season_number, parentIndexNumber), " ")
	}

	if (indexNumber != null && indexNumberEnd != null)
		append(context.getString(R.string.lbl_episode_range, indexNumber, indexNumberEnd), " - ")
	else if (indexNumber != null)
		append(context.getString(R.string.lbl_episode_number, indexNumber), " - ")

	// Add the episode title if set
	episodeTitle?.let { append(episodeTitle, " ") }

	// If the start time is on a different day, add the date
	val start = startDate ?: return@buildString
	if (start.dayOfYear != LocalDateTime.now().dayOfYear)
		append(TimeUtils.getFriendlyDate(context, start), " ")

	// Add the start and end time; a timer may come without an end
	val end = endDate
	val format = context.getTimeFormatter()
	append(if (end == null) format.format(start) else context.getString(R.string.lbl_time_range, format.format(start), format.format(end)))
}

fun BaseItemDto.getFirstPerson(searchedType: PersonKind) = people?.firstOrNull { it.type == searchedType }

fun BaseItemDto.getFullName(context: Context): String? = when (type) {
	BaseItemKind.EPISODE -> buildList {
		add(seriesName)

		if (parentIndexNumber == 0) {
			add(context.getString(R.string.episode_name_special))
		} else {
			if (parentIndexNumber != null)
				add(context.getString(R.string.lbl_season_number, parentIndexNumber))

			if (indexNumber != null && indexNumberEnd != null)
				add(context.getString(R.string.lbl_episode_range, indexNumber, indexNumberEnd))
			else if (indexNumber != null)
				add(context.getString(R.string.lbl_episode_number, indexNumber))

		}
	}.filterNot { it.isNullOrBlank() }.joinToString(" ")
	// we actually want the artist name if available
	BaseItemKind.AUDIO,
	BaseItemKind.MUSIC_ALBUM -> listOfNotNull(
		artistNames,
		name
	).filter { it.isNotEmpty() }.joinToString(" - ")

	else -> name
}

/**
 * The artists of a track. Its own come first: on a sampler the album artist is only "Various Artists". The server sends empty lists
 * for what it does not know.
 */
val BaseItemDto.artistNames: String?
	get() = joinNames(artists) ?: joinNames(albumArtists?.mapNotNull { it.name }) ?: albumArtist?.takeIf { it.isNotBlank() }

private fun joinNames(names: List<String>?): String? = names?.filter { it.isNotBlank() }?.joinToString(", ")?.ifEmpty { null }

fun BaseItemDto.getSubName(context: Context): String? = when (type) {
	BaseItemKind.EPISODE -> when {
		locationType == LocationType.VIRTUAL && name != null && premiereDate != null ->
			context.getString(
				R.string.lbl_name_date,
				name,
				TimeUtils.getFriendlyDate(context, premiereDate!!)
			)

		else -> name
	}

	BaseItemKind.SEASON -> when {
		childCount != null && childCount!! > 0 -> context.getQuantityString(R.plurals.episodes, childCount!!)
		else -> ""
	}

	BaseItemKind.MUSIC_ALBUM -> when {
		childCount != null && childCount!! > 0 -> context.getQuantityString(R.plurals.tracks, childCount!!)
		else -> ""
	}

	BaseItemKind.AUDIO -> name
	else -> officialRating
}

fun BaseItemDto.buildChapterItems(): List<ChapterItemInfo> {
	val images = chapterImages
	return chapters?.mapIndexed { i, dto ->
		ChapterItemInfo(
			itemId = id,
			name = dto.name,
			startPositionTicks = dto.startPositionTicks,
			image = images[i].takeIf { it.tag.isNotEmpty() },
		)
	}.orEmpty()
}
