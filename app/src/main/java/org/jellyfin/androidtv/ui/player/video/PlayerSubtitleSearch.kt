package org.jellyfin.androidtv.ui.player.video

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.card.MediaInfoFormat
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.playback.jellyfin.queue.mediaSourceId
import org.jellyfin.playback.jellyfin.track.AddedSubtitle
import org.jellyfin.playback.jellyfin.track.TrackSelectionService
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.libraryApi
import org.jellyfin.sdk.api.client.extensions.subtitleApi
import org.jellyfin.sdk.api.client.extensions.userLibraryApi
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.RemoteSubtitleInfo
import org.jellyfin.sdk.model.api.UserDto
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import timber.log.Timber
import java.text.NumberFormat
import java.util.Locale
import java.util.UUID
import kotlin.time.Duration.Companion.seconds

/** What the search for subtitles asks of the server; every call fails with an exception. [video] is the file that plays. */
interface SubtitleServer {
	/** Whether the server has somewhere to look for subtitles. */
	suspend fun canSearch(): Boolean
	suspend fun search(video: UUID, language: String): List<RemoteSubtitleInfo>

	/** Puts the subtitles next to the file. The server reads them in some time after. */
	suspend fun download(video: UUID, subtitle: String)
	suspend fun streams(video: UUID): List<MediaStream>
}

class ApiSubtitleServer(private val api: ApiClient) : SubtitleServer {
	override suspend fun canSearch() = withContext(Dispatchers.IO) {
		api.libraryApi.getLibraryOptionsInfo().content.subtitleFetchers.isNotEmpty()
	}

	override suspend fun search(video: UUID, language: String) = withContext(Dispatchers.IO) {
		api.subtitleApi.searchRemoteSubtitles(video, language).content
	}

	override suspend fun download(video: UUID, subtitle: String): Unit = withContext(Dispatchers.IO) {
		api.subtitleApi.downloadRemoteSubtitles(video, subtitle)
	}

	override suspend fun streams(video: UUID) = withContext(Dispatchers.IO) {
		val item = api.userLibraryApi.getItem(video).content
		item.mediaSources?.firstOrNull { it.id?.toUUIDOrNull() == video }?.mediaStreams ?: item.mediaStreams.orEmpty()
	}
}

/** Downloaded subtitles land on the server for everybody, so it is up to the user's rights. */
fun UserDto?.maySearchSubtitles() = this?.policy?.run { enableSubtitleManagement || isAdministrator } == true

/** The one of [now] that was not there [before]. The numbers do not tell: new ones move the others. */
internal fun addedSubtitle(before: List<MediaStream>, now: List<MediaStream>): MediaStream? {
	fun MediaStream.traits() = listOf(path, displayTitle, language, codec, isExternal, isForced)
	val left = before.filter { it.type == MediaStreamType.SUBTITLE }.map { it.traits() }.toMutableList()
	return now.filter { it.type == MediaStreamType.SUBTITLE && !left.remove(it.traits()) }.let { added ->
		added.firstOrNull { it.isExternal } ?: added.firstOrNull()
	}
}

/** The languages to choose from: first [likely] ones, then what is spoken most. ISO 639-2, like the server wants them. */
internal fun searchLanguages(likely: List<String?>): List<String> =
	(likely.filterNotNull().map { it.lowercase() }.filter { it.length == ISO3_LENGTH && it != "und" } + commonLanguages).distinctBy(MediaInfoFormat::iso3)

private const val ISO3_LENGTH = 3
private val commonLanguages = listOf(
	"eng", "deu", "fra", "spa", "ita", "por", "nld", "pol", "tur", "rus", "ukr", "swe", "nor", "dan", "fin", "ces", "slk", "hun",
	"ron", "bul", "ell", "hrv", "srp", "slv", "ara", "heb", "hin", "zho", "jpn", "kor", "vie", "tha", "ind",
)

sealed interface SubtitleResults {
	data object Searching : SubtitleResults
	data object Failed : SubtitleResults
	data class Found(val subtitles: List<RemoteSubtitleInfo>) : SubtitleResults
}

/** Looks for subtitles of the playing video in the net, through the server. Main thread only. */
@Stable
class SubtitleSearch(
	private val server: SubtitleServer,
	private val tracks: TrackSelectionService?,
	private val scope: CoroutineScope,
	private val tell: (message: Int) -> Unit,
) {
	private companion object {
		val READ_IN_POLL = 1.seconds
		val READ_IN_TIMEOUT = 40.seconds
	}

	var available by mutableStateOf(false)
		private set
	var language by mutableStateOf("eng")
	var results by mutableStateOf<SubtitleResults>(SubtitleResults.Searching)
		private set

	private var search: Job? = null
	private var loading = false

	suspend fun checkAvailable(allowed: Boolean) {
		available = allowed && attempt { server.canSearch() } == true
	}

	fun start(entry: QueueEntry) {
		val video = entry.video ?: return
		search?.cancel()
		results = SubtitleResults.Searching
		search = scope.launch {
			// Those made for exactly this file first
			results = attempt { server.search(video, language) }
				?.let { found -> SubtitleResults.Found(found.filter { it.id != null }.sortedByDescending { it.isHashMatch == true }) }
				?: SubtitleResults.Failed
		}
	}

	/** Gets [subtitle] onto the server and shows it once the server knows it. */
	fun download(entry: QueueEntry, subtitle: RemoteSubtitleInfo) {
		val video = entry.video ?: return
		val id = subtitle.id ?: return
		if (loading) return
		loading = true
		tell(R.string.player_subtitle_loading)
		scope.launch {
			try {
				tell(load(entry, video, id) ?: return@launch)
			} finally {
				loading = false
			}
		}
	}

	/** What to say about it, null when the subtitles show. */
	private suspend fun load(entry: QueueEntry, video: UUID, id: String): Int? {
		val before = attempt { server.streams(video) } ?: return R.string.player_subtitle_load_failed
		attempt { server.download(video, id) } ?: return R.string.player_subtitle_load_failed
		val now = withTimeoutOrNull(READ_IN_TIMEOUT) {
			var streams: List<MediaStream>?
			do {
				delay(READ_IN_POLL)
				streams = attempt { server.streams(video) }
			} while (streams == null || addedSubtitle(before, streams) == null)
			streams
		} ?: return R.string.player_subtitle_not_read_in

		val added = addedSubtitle(before, now) ?: return R.string.player_subtitle_not_read_in
		tracks?.showAdded(
			entry = entry,
			added = AddedSubtitle(added.index, added.language, added.displayTitle, added.isForced),
			// Like the tracks of the stream: audio without a codec is none
			audio = now.filter { it.type == MediaStreamType.AUDIO && it.codec != null }.map { it.index },
			subtitles = before.subtitleNumbers().zip(now.subtitleNumbers() - added.index).toMap(),
		)
		return null
	}

	private fun List<MediaStream>.subtitleNumbers() = filter { it.type == MediaStreamType.SUBTITLE }.map { it.index }

	private val QueueEntry.video get() = mediaSourceId?.toUUIDOrNull() ?: baseItem?.id

	private suspend fun <T : Any> attempt(request: suspend () -> T): T? = try {
		request()
	} catch (error: CancellationException) {
		throw error
	} catch (@Suppress("TooGenericExceptionCaught") error: Exception) {
		Timber.w(error, "Unable to look for subtitles")
		null
	}
}

/** The language to look for first: that of the settings on the server, or of this device. */
fun preferredSubtitleLanguage(user: UserDto?): String = user?.configuration?.subtitleLanguagePreference?.takeIf { it.length == ISO3_LENGTH }
	?: runCatching { Locale.getDefault().isO3Language }.getOrNull()?.takeIf { it.isNotEmpty() }
	?: "eng"

fun subtitleLanguageName(context: Context, language: String): String = MediaInfoFormat.language(context, language) ?: language

/** "★ 9,1 · 12.408": what others think of it and how many took it. */
internal fun subtitleRating(subtitle: RemoteSubtitleInfo): String = listOfNotNull(
	subtitle.communityRating?.takeIf { it > 0 }?.let { "★ " + NumberFormat.getInstance().apply { maximumFractionDigits = 1 }.format(it) },
	subtitle.downloadCount?.takeIf { it > 0 }?.let { NumberFormat.getInstance().format(it) },
).joinToString(" · ")

/** The lines of the search: the language, then what was found, or why nothing. */
@Composable
fun subtitleSearchRows(search: SubtitleSearch, entry: QueueEntry?, state: PlayerControlState): List<PlayerMenuRow> = buildList {
	add(PlayerMenuRow(stringResource(R.string.player_subtitle_language), icon = R.drawable.ic_language) { state.openMenu(PlayerMenu.SUBTITLE_LANGUAGE) })
	when (val results = search.results) {
		SubtitleResults.Searching -> add(PlayerMenuRow(stringResource(R.string.player_subtitle_searching)) {})
		SubtitleResults.Failed -> add(PlayerMenuRow(stringResource(R.string.player_subtitle_search_failed)) { entry?.let(search::start) })
		is SubtitleResults.Found -> {
			if (results.subtitles.isEmpty()) add(PlayerMenuRow(stringResource(R.string.player_subtitle_nothing_found)) {})
			for (subtitle in results.subtitles) {
				val name = subtitle.name?.takeIf { it.isNotBlank() } ?: subtitle.providerName.orEmpty()
				val impaired = if (subtitle.hearingImpaired == true) stringResource(R.string.player_subtitle_impaired, name) else name
				add(PlayerMenuRow(impaired, subtitleRating(subtitle)) {
					entry?.let { search.download(it, subtitle) }
					state.closeMenus()
				})
			}
		}
	}
}

@Composable
fun subtitleLanguageRows(search: SubtitleSearch, likely: List<String?>, entry: QueueEntry?, state: PlayerControlState): List<PlayerMenuRow> {
	val context = LocalContext.current
	return searchLanguages(listOf(search.language) + likely).map { language ->
		PlayerMenuRow(subtitleLanguageName(context, language), checked = language == search.language) {
			search.language = language
			entry?.let(search::start)
			state.closeMenu()
		}
	}
}
