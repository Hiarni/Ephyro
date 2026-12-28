package org.jellyfin.androidtv.ui.tv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.androidtv.ui.playback.TrackChoice
import org.jellyfin.androidtv.ui.playback.VideoQueueManager
import org.jellyfin.androidtv.ui.playback.hasTrackChoice
import org.jellyfin.androidtv.ui.tv.details.TrackTexts
import org.jellyfin.androidtv.ui.tv.details.trackEntries
import org.jellyfin.playback.jellyfin.queue.StreamOptions
import org.jellyfin.playback.jellyfin.track.SUBTITLES_OFF
import org.jellyfin.sdk.model.api.MediaSourceInfo
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import java.util.UUID

private fun stream(type: MediaStreamType, index: Int, language: String) = mockk<MediaStream>(relaxed = true) {
	every { this@mockk.type } returns type
	every { this@mockk.index } returns index
	every { this@mockk.language } returns language
	every { displayTitle } returns "$language $index"
	every { isForced } returns false
}

private fun source(vararg streams: MediaStream, audio: Int? = null, subtitle: Int? = null) = mockk<MediaSourceInfo>(relaxed = true) {
	every { id } returns "file"
	every { mediaStreams } returns streams.toList()
	every { defaultAudioStreamIndex } returns audio
	every { defaultSubtitleStreamIndex } returns subtitle
}

class TrackMenuTests : FunSpec({
	val item = UUID.randomUUID()
	val texts = TrackTexts("Audio", "Subtitles", "Off")
	val german = stream(MediaStreamType.AUDIO, 1, "ger")
	val english = stream(MediaStreamType.AUDIO, 2, "eng")
	val subtitle = stream(MediaStreamType.SUBTITLE, 3, "ger")
	val film = source(german, english, subtitle, audio = 2)

	fun checked(source: MediaSourceInfo, chosen: TrackChoice? = null) =
		trackEntries(item, source, chosen, texts).filter { it.choice.checked }.map { it.choice.label }

	test("only a file with a choice offers one") {
		film.hasTrackChoice shouldBe true
		source(german).hasTrackChoice shouldBe false
		source(german, subtitle).hasTrackChoice shouldBe true
		// One audio track is nothing to choose
		trackEntries(item, source(german, subtitle), null, texts).map { it.choice.label } shouldContainExactly listOf("Off", "ger 3")
	}

	test("what the server would play is checked until something else is chosen, and only for this file") {
		checked(film) shouldContainExactly listOf("eng 2", "Off")
		val first = trackEntries(item, film, null, texts).first { it.choice.label == "ger 1" }.result
		val both = trackEntries(item, film, first, texts).first { it.choice.label == "ger 3" }.result
		checked(film, both) shouldContainExactly listOf("ger 1", "ger 3")
		checked(film, both.copy(source = "other")) shouldContainExactly listOf("eng 2", "Off")
	}

	test("the choice is asked for with its title only, the next ones follow by language") {
		val queue = VideoQueueManager()
		val choice = TrackChoice(item, "file", audio = german, subtitle = SUBTITLES_OFF)
		queue.chooseTracks(choice)
		choice.applyTo(StreamOptions(), item).run { audioStreamIndex to subtitleStreamIndex } shouldBe (1 to SUBTITLES_OFF)
		choice.applyTo(StreamOptions(), UUID.randomUUID()) shouldBe StreamOptions()
		queue.trackLanguages.audioLanguage shouldBe "ger"
		queue.trackLanguages.subtitleLanguage shouldBe ""

		// Nothing chosen changes nothing
		TrackChoice(item, "file").applyTo(StreamOptions(), item) shouldBe StreamOptions()
		queue.chooseTracks(null)
		queue.trackChoice shouldBe null
		queue.trackLanguages.audioLanguage shouldBe "ger"
	}
})
