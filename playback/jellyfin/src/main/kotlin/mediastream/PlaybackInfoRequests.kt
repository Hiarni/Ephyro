package org.jellyfin.playback.jellyfin.mediastream

import org.jellyfin.playback.core.mediastream.MediaConversionMethod
import org.jellyfin.playback.core.mediastream.MediaStreamSubtitleTrack
import org.jellyfin.playback.jellyfin.queue.StreamOptions
import org.jellyfin.playback.jellyfin.queue.TranscodePolicy
import org.jellyfin.playback.jellyfin.track.SUBTITLES_OFF
import org.jellyfin.playback.jellyfin.track.TrackLanguageMemory
import org.jellyfin.playback.jellyfin.track.TrackTrait
import org.jellyfin.playback.jellyfin.track.chooseSubtitleTrack
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.DeviceProfile
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.PlaybackInfoDto
import org.jellyfin.sdk.model.api.SubtitleDeliveryMethod
import org.jellyfin.sdk.model.serializer.toUUIDOrNull
import java.net.URLDecoder

/**
 * A live TV channel: the server opens a live stream for it, and the transcode setting does not apply.
 */
val BaseItemDto.isLiveTvChannel: Boolean
	get() = type == BaseItemKind.TV_CHANNEL

/**
 * The PlaybackInfo request for [item] with the [options] of its queue entry, like the legacy video player
 * (ui/playback/PlaybackManager.kt and PlaybackController.buildExoPlayerOptions):
 * - The transcode policy turns off direct play and direct stream (ALWAYS) or transcoding (NEVER), never for live TV.
 * - Live TV without pref_live_direct is not played directly; it has no start position and no chosen media source.
 * - After player errors direct play and direct stream are left out one after the other, for live TV too.
 * - The last try is without sound only a receiver or special decoder understands: it may be what failed, over Bluetooth for example.
 * - A negative audio index is left out, so the server picks its default.
 * - With options (an entry the app started as video) the server may open live streams for any source that needs it, like
 *   the legacy player did on every item; without options (music) only for TV channels.
 */
fun createPlaybackInfoDto(
	item: BaseItemDto,
	options: StreamOptions?,
	mediaSourceId: String?,
	deviceProfile: DeviceProfile,
): PlaybackInfoDto {
	val live = item.isLiveTvChannel
	val policy = if (live) TranscodePolicy.AUTO else options?.transcodePolicy ?: TranscodePolicy.AUTO

	return PlaybackInfoDto(
		mediaSourceId = mediaSourceId.takeUnless { live },
		startTimeTicks = options?.startTicks?.takeIf { !live && it > 0 },
		deviceProfile = if (options?.allowStreamCopy == false) deviceProfile.withPlainSound() else deviceProfile,
		maxStreamingBitrate = options?.maxStreamingBitrate,
		enableDirectPlay = policy != TranscodePolicy.ALWAYS && options?.enableDirectPlay != false && !(live && options?.liveDirect == false),
		enableDirectStream = policy != TranscodePolicy.ALWAYS && options?.enableDirectStream != false,
		enableTranscoding = policy != TranscodePolicy.NEVER,
		audioStreamIndex = options?.audioStreamIndex?.takeIf { it >= 0 },
		subtitleStreamIndex = options?.subtitleStreamIndex,
		alwaysBurnInSubtitleWhenTranscoding = options?.burnInSubtitles,
		allowVideoStreamCopy = options?.allowStreamCopy != false,
		allowAudioStreamCopy = options?.allowStreamCopy != false,
		autoOpenLiveStream = live || options != null,
	)
}

/**
 * The media source to play from a PlaybackInfo answer: the requested one, otherwise the first (like the legacy player). Any
 * protocol counts: files, remote HTTP sources, .strm files and live streams.
 */
fun selectMediaSource(sources: List<MediaSourceInfo>, mediaSourceId: String?): MediaSourceInfo? =
	sources.firstOrNull { mediaSourceId != null && it.id == mediaSourceId } ?: sources.firstOrNull()

/**
 * How to play [source]: the first of direct play, direct stream (remux) and transcode that both the server offers and
 * [request] allows, or null when none is left.
 */
fun chooseConversionMethod(source: MediaSourceInfo, request: PlaybackInfoDto): MediaConversionMethod? = when {
	request.enableDirectPlay != false && source.supportsDirectPlay -> MediaConversionMethod.None
	request.enableDirectStream != false && source.supportsDirectStream && source.transcodingUrl != null -> MediaConversionMethod.Remux
	request.enableTranscoding != false && source.supportsTranscoding && source.transcodingUrl != null -> MediaConversionMethod.Transcode
	else -> null
}

/**
 * The address a remote source (.strm file, HTTP stream) is played from directly: its own path, like the legacy player. Null for
 * any other source, which plays through the server's stream url.
 */
val MediaSourceInfo.remoteDirectPlayUrl: String?
	get() = path?.takeIf { isRemote && it.isNotBlank() }

/**
 * The server's TranscodeReasons from a transcoding url, e.g. "VideoCodecNotSupported,AudioCodecNotSupported" as two reasons.
 * Same result as the app's transcodeReasonsFromUrl, without Android's Uri.
 */
fun transcodeReasonsFromUrl(url: String?): List<String> {
	val query = url?.substringAfter('?', "")?.substringBefore('#').orEmpty()
	val value = query.split('&').firstNotNullOfOrNull { parameter ->
		if (decodeUrlPart(parameter.substringBefore('=')) == "TranscodeReasons") decodeUrlPart(parameter.substringAfter('=', ""))
		else null
	}

	return value
		?.split(',')
		?.map { it.trim() }
		?.filter { it.isNotEmpty() }
		.orEmpty()
}

private fun decodeUrlPart(part: String): String = runCatching { URLDecoder.decode(part, "UTF-8") }.getOrDefault(part)

/**
 * The media source the legacy player asked for: the one with the item's own id, otherwise the first. Null for live TV (the
 * server picks the opened live stream) and for items without sources.
 */
fun BaseItemDto.preferredMediaSource(): MediaSourceInfo? {
	if (isLiveTvChannel) return null
	val sources = mediaSources.orEmpty()
	return sources.firstOrNull { it.id?.toUUIDOrNull() == id } ?: sources.firstOrNull()
}

/**
 * These options with the tracks to ask for: those chosen for the item stay, the others follow the [languages] the user chose last, so
 * the server prepares the right stream at once. Without a language (or streams to look at) the server picks its default. Applied when
 * the stream is requested, not when the entry is created: the user can switch while the next items are already in the queue.
 */
internal fun StreamOptions.withRememberedTracks(source: MediaSourceInfo?, languages: TrackLanguageMemory): StreamOptions = copy(
	audioStreamIndex = audioStreamIndex ?: audioStreamIndexForLanguage(source, languages.audioLanguage, languages.audioTrait),
	subtitleStreamIndex = subtitleStreamIndex ?: subtitleStreamIndexForLanguage(source, languages.subtitleLanguage, languages.subtitleTrait),
)

/**
 * Jellyfin index of the audio stream of [source] like the one chosen last ([language] and [trait]), or null when
 * there is no such stream or no language, so the server picks its default.
 */
fun audioStreamIndexForLanguage(source: MediaSourceInfo?, language: String?, trait: TrackTrait? = null): Int? {
	if (language.isNullOrEmpty() && trait == null) return null
	val streams = source?.mediaStreams ?: return null
	// Without the server's default none stands for "leave it to the server"
	val tracks = streams.filter { it.type == MediaStreamType.AUDIO && it.language.orEmpty() == language.orEmpty() }
	return (tracks.firstOrNull { !it.displayTitle.isNullOrBlank() && it.displayTitle == trait?.title }
		?: tracks.firstOrNull().takeUnless { language.isNullOrEmpty() })?.index
}

/**
 * Jellyfin index of the subtitle stream of [source] to ask for with the [language] chosen last, [SUBTITLES_OFF] when subtitles were
 * turned off or there are none in this language, or null to leave it to the server. Same choice as [chooseSubtitleTrack].
 */
fun subtitleStreamIndexForLanguage(source: MediaSourceInfo?, language: String?, trait: TrackTrait? = null): Int? {
	if (language == null && trait == null) return null
	if (language?.isEmpty() == true) return SUBTITLES_OFF
	val streams = source?.mediaStreams ?: return null
	return chooseSubtitleTrack(
		tracks = streams.toTracks { it }.filterIsInstance<MediaStreamSubtitleTrack>(),
		requested = null,
		language = language,
		serverDefault = source.defaultSubtitleStreamIndex,
		trait = trait,
	)
}

/**
 * Index of the subtitle stream the server draws into the picture of [source], null when it draws none: the asked one ([requested],
 * otherwise the server's default) when it can't be delivered any other way, or any with [burnIn] (legacy updateBurningSubs).
 */
internal fun burnedInSubtitleIndex(
	source: MediaSourceInfo,
	requested: Int?,
	burnIn: Boolean,
	conversionMethod: MediaConversionMethod,
): Int? {
	if (conversionMethod == MediaConversionMethod.None) return null
	val stream = source.mediaStreams?.firstOrNull {
		it.type == MediaStreamType.SUBTITLE && it.index == (requested ?: source.defaultSubtitleStreamIndex)
	}

	return when (stream?.deliveryMethod) {
		null, SubtitleDeliveryMethod.DROP -> null
		SubtitleDeliveryMethod.ENCODE -> stream.index
		else -> stream.index.takeIf { burnIn && conversionMethod == MediaConversionMethod.Transcode }
	}
}

/**
 * Stream options for a video entry from the app's settings, like the legacy player's buildExoPlayerOptions: the start position
 * ([startTicks], for the chosen entry), burn-in, the transcode policy and live direct play. The bitrate cap stays in the device
 * profile (rebuilt per request from pref_max_bitrate, as before). The tracks follow when the stream is requested, see
 * [withRememberedTracks].
 */
fun videoStreamOptions(
	item: BaseItemDto,
	startTicks: Long?,
	transcodePolicy: TranscodePolicy,
	liveDirect: Boolean,
	burnInSubtitles: Boolean,
): StreamOptions = StreamOptions(
	startTicks = startTicks?.takeIf { it > 0 && !item.isLiveTvChannel },
	burnInSubtitles = burnInSubtitles,
	transcodePolicy = transcodePolicy,
	liveDirect = liveDirect,
)

/** Codecs that are handed on undecoded to a receiver, or need a decoder of their own. */
private val specialAudioCodecs = setOf("ac3", "eac3", "dts", "dca", "truehd", "mlp")

/** Like this profile, but a transcode never gets one of the [specialAudioCodecs]. */
internal fun DeviceProfile.withPlainSound() = copy(
	transcodingProfiles = transcodingProfiles.map { profile ->
		val codecs = profile.audioCodec.split(',').filterNot { it.trim().lowercase() in specialAudioCodecs }
		profile.copy(audioCodec = codecs.joinToString(",").ifBlank { "aac" })
	}
)
