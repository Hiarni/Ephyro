package org.jellyfin.androidtv.ui.card

import android.content.Context
import android.text.format.Formatter
import org.jellyfin.androidtv.R
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.VideoRangeType
import java.text.NumberFormat
import java.util.Locale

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

	fun audioCodec(stream: MediaStream): String? {
		val profile = stream.profile.orEmpty()
		return when (stream.codec?.lowercase()) {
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
			else -> if (stream.codec!!.startsWith("pcm", ignoreCase = true)) "PCM" else stream.codec!!.uppercase()
		}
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

	fun channels(stream: MediaStream): String? {
		val layout = stream.channelLayout?.substringBefore('(')?.takeIf { it.isNotBlank() }
		return when {
			layout != null && layout != "stereo" && layout != "mono" -> layout
			stream.channels == 1 -> "Mono"
			stream.channels == 2 -> "Stereo"
			stream.channels == 6 -> "5.1"
			stream.channels == 8 -> "7.1"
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

	fun language(context: Context, code: String?): String? {
		if (code.isNullOrBlank() || code.equals("und", ignoreCase = true)) return null
		val lower = code.lowercase()
		val locale = if (lower.length == 2) Locale(lower) else iso3Locales[bibliographic[lower] ?: lower]
		val display = context.resources.configuration.locales[0]
		return locale?.getDisplayLanguage(display)?.replaceFirstChar { it.titlecase(display) } ?: code
	}
}
