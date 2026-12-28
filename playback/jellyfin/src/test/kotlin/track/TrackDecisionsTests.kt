package org.jellyfin.playback.jellyfin.track

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.playback.core.mediastream.MediaConversionMethod
import org.jellyfin.playback.core.mediastream.MediaStreamAudioTrack
import org.jellyfin.playback.core.mediastream.MediaStreamSubtitleTrack
import org.jellyfin.playback.core.mediastream.SubtitleDelivery
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.jellyfin.testStream

internal fun audioTrack(index: Int, language: String?, containerIndex: Int? = index) = MediaStreamAudioTrack(
	codec = "aac",
	bitrate = 0,
	channels = 2,
	sampleRate = 48_000,
	index = index,
	language = language,
	containerIndex = containerIndex,
)

internal fun subtitleTrack(index: Int, language: String?, delivery: SubtitleDelivery = SubtitleDelivery.Embedded(0)) =
	MediaStreamSubtitleTrack(codec = "subrip", index = index, language = language, delivery = delivery)

class TrackDecisionsTests : FunSpec({
	val subtitles = listOf(subtitleTrack(3, "eng"), subtitleTrack(4, "ger"), subtitleTrack(5, "ger"), subtitleTrack(6, null))

	test("subtitles without a remembered language follow the server's default") {
		chooseSubtitleTrack(subtitles, null, null, 5) shouldBe 5
		chooseSubtitleTrack(subtitles, null, null, -1) shouldBe SUBTITLES_OFF
		chooseSubtitleTrack(subtitles, null, null, null) shouldBe SUBTITLES_OFF
		chooseSubtitleTrack(subtitles, null, null, 9) shouldBe SUBTITLES_OFF
	}

	test("turned off subtitles stay off, also against the server's default") {
		chooseSubtitleTrack(subtitles, null, "", 5) shouldBe SUBTITLES_OFF
	}

	test("within the language the server's default comes first, then the first track") {
		chooseSubtitleTrack(subtitles, null, "ger", 5) shouldBe 5
		chooseSubtitleTrack(subtitles, null, "ger", 3) shouldBe 4
		chooseSubtitleTrack(subtitles, null, "fre", 3) shouldBe SUBTITLES_OFF
	}

	test("the track chosen for the item wins over everything") {
		chooseSubtitleTrack(subtitles, 5, "ger", 4) shouldBe 5
		chooseSubtitleTrack(subtitles, 6, null, 4) shouldBe 6
		chooseSubtitleTrack(subtitles, SUBTITLES_OFF, "ger", 4) shouldBe SUBTITLES_OFF
	}

	test("of several subtitles in the language those like the chosen ones are shown") {
		fun titled(index: Int, title: String?, forced: Boolean = false, language: String? = "ger") =
			subtitleTrack(index, language).copy(title = title, isForced = forced)

		val tracks = listOf(titled(3, "German (Forced)", forced = true), titled(4, "German"), titled(5, "German SDH"))
		// The server prefers the forced ones, the user chose the full ones
		chooseSubtitleTrack(tracks, null, "ger", 3, TrackTrait("German")) shouldBe 4
		chooseSubtitleTrack(tracks, null, "ger", 3, TrackTrait("German SDH")) shouldBe 5
		// Named differently in this episode: at least full ones
		chooseSubtitleTrack(tracks, null, "ger", 3, TrackTrait("Deutsch")) shouldBe 4
		chooseSubtitleTrack(tracks, null, "ger", 4, TrackTrait("Deutsch erzwungen", forced = true)) shouldBe 3
		// Only forced ones here: better than none, as before
		chooseSubtitleTrack(tracks.take(1), null, "ger", null, TrackTrait("German")) shouldBe 3
		// Without a language only the title tells
		val unknown = tracks + titled(6, "Fan", language = null) + titled(7, null, language = null)
		chooseSubtitleTrack(unknown, null, null, 3, TrackTrait("Fan")) shouldBe 6
		chooseSubtitleTrack(unknown, null, null, 3, TrackTrait("Other")) shouldBe 3
		chooseSubtitleTrack(unknown, null, null, 3, TrackTrait(null)) shouldBe 3
	}

	test("of several audio tracks in the language the one like the chosen one plays") {
		val audio = listOf(
			audioTrack(1, "ger").copy(title = "German"), audioTrack(2, "ger").copy(title = "Commentary"), audioTrack(3, null).copy(title = "Fan dub"),
		)
		chooseAudioTrack(audio, null, "ger", 1, TrackTrait("Commentary")) shouldBe 2
		chooseAudioTrack(audio, null, "ger", 1, TrackTrait("Other")) shouldBe 1
		chooseAudioTrack(audio, null, null, 1, TrackTrait("Fan dub")) shouldBe 3
		chooseAudioTrack(audio, null, null, 2, TrackTrait("Other")) shouldBe 2
	}

	test("audio: chosen track, then the remembered language, the server's default, the first one") {
		val audio = listOf(audioTrack(1, "eng"), audioTrack(2, "ger"), audioTrack(3, "ger"))

		chooseAudioTrack(audio, 3, "eng", 1) shouldBe 3
		chooseAudioTrack(audio, null, "ger", 1) shouldBe 2
		chooseAudioTrack(audio, null, "fre", 3) shouldBe 3
		chooseAudioTrack(audio, null, null, 3) shouldBe 3
		chooseAudioTrack(audio, null, null, null) shouldBe 1
		chooseAudioTrack(emptyList(), 1, "ger", 1) shouldBe null
	}

	test("audio switches in the original file, a converted stream or a separate file needs the server") {
		val entry = QueueEntry()
		val direct = testStream(entry).copy(audioIndex = 1)
		val transcode = testStream(entry, MediaConversionMethod.Transcode).copy(audioIndex = 1)

		audioAction(audioTrack(2, "ger"), direct, canTranscode = true) shouldBe TrackAction.IN_PLACE
		audioAction(audioTrack(2, "ger", containerIndex = null), direct, canTranscode = true) shouldBe TrackAction.RE_RESOLVE
		audioAction(audioTrack(2, "ger", containerIndex = null), direct, canTranscode = false) shouldBe TrackAction.UNAVAILABLE
		audioAction(audioTrack(2, "ger"), transcode, canTranscode = true) shouldBe TrackAction.RE_RESOLVE
		audioAction(audioTrack(1, "eng"), transcode, canTranscode = true) shouldBe TrackAction.IN_PLACE
	}

	test("subtitle policy per play method and delivery") {
		val entry = QueueEntry()
		val direct = testStream(entry)
		val transcode = testStream(entry, MediaConversionMethod.Transcode)
		val embedded = subtitleTrack(3, "ger")
		val hls = subtitleTrack(3, "ger", SubtitleDelivery.Embedded(0))
		val external = subtitleTrack(3, "ger", SubtitleDelivery.External("https://demo.test/3.vtt"))
		val drawn = subtitleTrack(3, "ger", SubtitleDelivery.BurnIn)
		val dropped = subtitleTrack(3, "ger", SubtitleDelivery.None)

		for (track in listOf(embedded, hls, external, null)) {
			subtitleAction(track, direct, burnIn = false, canTranscode = true) shouldBe TrackAction.IN_PLACE
			subtitleAction(track, transcode, burnIn = false, canTranscode = true) shouldBe TrackAction.IN_PLACE
			// The setting only counts while the server transcodes
			subtitleAction(track, direct, burnIn = true, canTranscode = true) shouldBe TrackAction.IN_PLACE
		}
		subtitleAction(external, transcode, burnIn = true, canTranscode = true) shouldBe TrackAction.BURN_IN
		subtitleAction(drawn, direct, burnIn = false, canTranscode = true) shouldBe TrackAction.BURN_IN
		subtitleAction(drawn, direct, burnIn = false, canTranscode = false) shouldBe TrackAction.UNAVAILABLE
		subtitleAction(dropped, direct, burnIn = false, canTranscode = true) shouldBe TrackAction.UNAVAILABLE
		// Asked for already and not drawn: asking again would never end
		subtitleAction(drawn, direct.copy(subtitleIndex = 3), burnIn = false, canTranscode = true) shouldBe TrackAction.UNAVAILABLE
	}

	test("subtitles in the picture change only with a new stream") {
		val burned = testStream(QueueEntry(), MediaConversionMethod.Transcode).copy(subtitleIndex = 3, burnedInSubtitleIndex = 3)

		subtitleAction(subtitleTrack(3, "ger", SubtitleDelivery.BurnIn), burned, burnIn = false, canTranscode = true) shouldBe
			TrackAction.IN_PLACE
		subtitleAction(subtitleTrack(4, "ger"), burned, burnIn = false, canTranscode = true) shouldBe TrackAction.RE_RESOLVE
		subtitleAction(null, burned, burnIn = false, canTranscode = true) shouldBe TrackAction.RE_RESOLVE
	}
})
