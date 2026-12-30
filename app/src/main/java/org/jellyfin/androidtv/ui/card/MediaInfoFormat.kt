package org.jellyfin.androidtv.ui.card

import android.content.Context
import android.text.format.Formatter
import androidx.core.os.ConfigurationCompat
import org.jellyfin.androidtv.R
import org.jellyfin.sdk.model.api.AudioSpatialFormat
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.VideoRangeType
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.DurationUnit

/**
 * One card in the technical details row: a video track, an audio track or all subtitle tracks together.
 */
data class MediaInfoCard(
	val type: MediaStreamType,
	val number: Int,
	val streams: List<MediaStream>,
)

/**
 * Turns the raw stream data of the server into short, readable German or English text.
 */
object MediaInfoFormat {
	@JvmStatic
	fun cards(source: MediaSourceInfo): List<MediaInfoCard> {
		val streams = source.mediaStreams.orEmpty()
		val video = streams.filter { it.type == MediaStreamType.VIDEO }
			.mapIndexed { i, stream -> MediaInfoCard(MediaStreamType.VIDEO, i + 1, listOf(stream)) }
		val audio = streams.filter { it.type == MediaStreamType.AUDIO }
			.mapIndexed { i, stream -> MediaInfoCard(MediaStreamType.AUDIO, i + 1, listOf(stream)) }
		val subtitles = streams.filter { it.type == MediaStreamType.SUBTITLE }
			.sortedByDescending { it.isDefault }
		val subtitleCard = if (subtitles.isEmpty()) emptyList() else listOf(MediaInfoCard(MediaStreamType.SUBTITLE, 1, subtitles))
		return video + audio + subtitleCard
	}

	/** "Technische Details · MKV · 2,4 GB · Gesamt 5,9 Mbit/s", with the version name when there are several */
	@JvmStatic
	fun header(context: Context, source: MediaSourceInfo, withName: Boolean): String = listOfNotNull(
		context.getString(R.string.tech_details),
		source.name?.takeIf { withName && it.isNotBlank() },
		source.container?.takeIf { it.isNotBlank() }?.uppercase(),
		source.size?.takeIf { it > 0 }?.let { Formatter.formatShortFileSize(context, it) },
		source.bitrate?.takeIf { it > 0 }?.let { context.getString(R.string.tech_total, bitrate(it)) },
	).joinToString(" · ")

	fun bitrate(bitsPerSecond: Int): String {
		val format = NumberFormat.getInstance()
		return if (bitsPerSecond >= 1_000_000) {
			format.maximumFractionDigits = 1
			format.format(bitsPerSecond / 1_000_000.0) + " Mbit/s"
		} else {
			format.format(bitsPerSecond / 1000) + " kbit/s"
		}
	}

	fun frameRate(fps: Float): String {
		val format = NumberFormat.getInstance()
		format.maximumFractionDigits = 3
		return format.format(fps) + " fps"
	}

	fun sampleRate(hz: Int): String {
		val format = NumberFormat.getInstance()
		format.maximumFractionDigits = 1
		return format.format(hz / 1000.0) + " kHz"
	}

	fun resolutionLabel(width: Int?, height: Int?): String? {
		if (width == null || height == null) return null
		return when {
			width >= 3800 || height >= 2100 -> "4K"
			width >= 2500 || height >= 1400 -> "1440p"
			width >= 1900 || height >= 1000 -> "1080p"
			width >= 1200 || height >= 700 -> "720p"
			else -> "${height}p"
		}
	}

	fun videoRange(type: VideoRangeType?): String? = when {
		type == null || type == VideoRangeType.UNKNOWN -> null
		type.serialName.startsWith("DOVI") -> "Dolby Vision"
		else -> type.serialName
	}

	fun hasHdr10Plus(stream: MediaStream): Boolean =
		stream.hdr10PlusPresentFlag == true || stream.videoRangeType.serialName.contains("HDR10Plus", ignoreCase = true)

	/** "Dolby Vision 8.1", "HDR10", "SDR"; HDR10+ stands on a mark of its own. */
	fun dynamicRange(stream: MediaStream): String? = when (val range = dynamicRange(stream.videoRangeType)) {
		"Dolby Vision" -> listOfNotNull(range, dolbyVisionProfile(stream)).joinToString(" ")
		else -> range
	}

	fun dynamicRange(type: VideoRangeType?): String? = videoRange(type).let { if (it == "HDR10Plus") "HDR10" else it }

	private fun dolbyVisionProfile(stream: MediaStream): String? {
		val profile = stream.dvProfile ?: return null
		// Only profile 8 comes in kinds that differ in what a TV without Dolby Vision shows
		val kind = stream.dvBlSignalCompatibilityId?.takeIf { profile == DV_PROFILE_WITH_KINDS && it > 0 }
		return if (kind == null) profile.toString() else "$profile.$kind"
	}

	fun colorSpace(name: String?): String? = when {
		name == null -> null
		name.startsWith("bt2020") -> "BT.2020"
		name == "bt709" -> "BT.709"
		name == "smpte170m" || name == "bt470bg" -> "BT.601"
		name == "smpte432" -> "Display P3"
		else -> null
	}

	/** "16:9" and "4:3" by name, everything else as "2,39:1": the server also sends "427:240". */
	fun aspectRatio(text: String?, width: Int?, height: Int?): String? {
		val sides = text?.split(':')?.mapNotNull { it.toDoubleOrNull() }?.takeIf { it.size == 2 && it.all { side -> side > 0 } }
			?: listOf((width ?: 0).toDouble(), (height ?: 0).toDouble())
		if (sides.any { it <= 0 }) return null
		val ratio = sides[0] / sides[1]
		commonRatios.firstOrNull { (_, value) -> abs(ratio / value - 1) < RATIO_TOLERANCE }?.let { return it.first }
		val format = NumberFormat.getInstance()
		format.maximumFractionDigits = 2
		return format.format(ratio) + ":1"
	}

	private val commonRatios = listOf("16:9" to 16 / 9.0, "4:3" to 4 / 3.0)
	private const val RATIO_TOLERANCE = 0.01
	private const val DV_PROFILE_WITH_KINDS = 8

	/** "1:48:07", "42:10" */
	fun duration(duration: Duration): String = duration.toComponents { hours, minutes, seconds, _ ->
		if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds) else "%d:%02d".format(minutes, seconds)
	}

	fun bytesPerHour(size: Long?, runtime: Duration?): Long? {
		if (size == null || size <= 0 || runtime == null || runtime < 1.minutes) return null
		return (size / runtime.toDouble(DurationUnit.HOURS)).toLong()
	}

	/** The server may run on Windows. */
	fun fileName(path: String?): String? = path?.substringAfterLast('/')?.substringAfterLast('\\')?.takeIf { it.isNotBlank() }

	/** The sound from above, which stands on a mark of its own. */
	fun spatialSound(stream: MediaStream): String? {
		val profile = stream.profile.orEmpty()
		return when {
			stream.audioSpatialFormat == AudioSpatialFormat.DOLBY_ATMOS || profile.contains("Atmos", ignoreCase = true) -> "Atmos"
			stream.audioSpatialFormat == AudioSpatialFormat.DTSX || profile.contains("DTS:X", ignoreCase = true) -> "DTS:X"
			else -> null
		}
	}

	/** [audioCodec] without [spatialSound]. */
	fun audioBase(stream: MediaStream): String? = audioCodec(stream)?.removeSuffix(" Atmos")?.substringBefore(" + DTS:X")

	fun videoCodec(codec: String?): String? = when (codec?.lowercase()) {
		null, "" -> null
		"hevc", "h265" -> "HEVC"
		"h264", "avc" -> "H.264"
		"av1" -> "AV1"
		"vp9" -> "VP9"
		"vp8" -> "VP8"
		"mpeg2video" -> "MPEG-2"
		"mpeg4" -> "MPEG-4"
		"vc1" -> "VC-1"
		else -> codec.uppercase()
	}

	fun audioCodec(stream: MediaStream): String? = audioCodec(stream.codec, stream.profile.orEmpty())

	fun audioCodec(codec: String?, profile: String): String? = when (codec?.lowercase()) {
		null, "" -> null
		"ac3" -> "Dolby Digital"
		"eac3" -> if (profile.contains("Atmos", ignoreCase = true)) "Dolby Digital Plus Atmos" else "Dolby Digital Plus"
		"truehd" -> if (profile.contains("Atmos", ignoreCase = true)) "Dolby TrueHD Atmos" else "Dolby TrueHD"
		"dts" -> profile.takeIf { it.startsWith("DTS") } ?: "DTS"
		"aac" -> "AAC"
		"mp3" -> "MP3"
		"flac" -> "FLAC"
		"opus" -> "Opus"
		"vorbis" -> "Vorbis"
		"alac" -> "ALAC"
		else -> if (codec.startsWith("pcm", ignoreCase = true)) "PCM" else codec.uppercase()
	}

	fun subtitleCodec(codec: String?): String? = when (codec?.lowercase()) {
		null, "" -> null
		"subrip", "srt" -> "SRT"
		"ass", "ssa" -> "ASS"
		"pgssub", "hdmv_pgs_subtitle", "pgs" -> "PGS"
		"dvdsub", "dvd_subtitle", "vobsub" -> "VobSub"
		"dvbsub", "dvb_subtitle" -> "DVB"
		"mov_text" -> "Text"
		"webvtt", "vtt" -> "WebVTT"
		else -> codec.uppercase()
	}

	fun channels(stream: MediaStream): String? = channels(stream.channels, stream.channelLayout)

	fun channels(count: Int?, channelLayout: String?): String? {
		val layout = channelLayout?.substringBefore('(')?.takeIf { it.isNotBlank() }
		return when {
			layout != null && layout != "stereo" && layout != "mono" -> layout
			count == 1 -> "Mono"
			count == 2 -> "Stereo"
			count == 6 -> "5.1"
			count == 8 -> "7.1"
			else -> layout?.replaceFirstChar { it.titlecase() }
		}
	}

	// The server sends ISO 639-2 codes (deu or ger), Android names languages by ISO 639-1
	private val bibliographic = mapOf(
		"ger" to "deu", "fre" to "fra", "chi" to "zho", "dut" to "nld", "cze" to "ces", "gre" to "ell",
		"per" to "fas", "rum" to "ron", "slo" to "slk", "alb" to "sqi", "arm" to "hye", "baq" to "eus",
		"bur" to "mya", "geo" to "kat", "ice" to "isl", "mac" to "mkd", "mao" to "mri", "may" to "msa",
		"tib" to "bod", "wel" to "cym",
	)

	private val iso3Locales: Map<String, Locale> by lazy {
		Locale.getISOLanguages().mapNotNull { code ->
			val locale = Locale(code)
			runCatching { locale.isO3Language }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { it to locale }
		}.toMap()
	}

	/** One code for each language, of the two some have. */
	fun iso3(code: String): String = bibliographic[code] ?: code

	fun language(context: Context, code: String?): String? {
		if (code.isNullOrBlank() || code.equals("und", ignoreCase = true)) return null
		val lower = code.lowercase()
		val locale = if (lower.length == 2) Locale(lower) else iso3Locales[bibliographic[lower] ?: lower]
		val display = ConfigurationCompat.getLocales(context.resources.configuration)[0] ?: Locale.getDefault()
		return locale?.getDisplayLanguage(display)?.replaceFirstChar { it.titlecase(display) } ?: code
	}
}
