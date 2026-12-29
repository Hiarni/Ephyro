package org.jellyfin.playback.jellyfin.track

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.collections.shouldHaveSize
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.mockk.every
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import org.jellyfin.playback.core.backend.TrackSelectionResult
import org.jellyfin.playback.core.mediastream.MediaConversionMethod
import org.jellyfin.playback.core.mediastream.MediaStreamAudioTrack
import org.jellyfin.playback.core.mediastream.MediaStreamSubtitleTrack
import org.jellyfin.playback.core.mediastream.MediaStreamTrack
import org.jellyfin.playback.core.mediastream.PlayableMediaStream
import org.jellyfin.playback.core.mediastream.SubtitleDelivery
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.jellyfin.TestPlayer
import org.jellyfin.playback.jellyfin.mediastream.StreamRestartService
import org.jellyfin.playback.jellyfin.queue.StreamOptions
import org.jellyfin.playback.jellyfin.queue.TranscodePolicy
import org.jellyfin.playback.jellyfin.queue.streamOptions
import org.jellyfin.playback.jellyfin.testStream
import org.jellyfin.playback.jellyfin.videoEntry
import org.jellyfin.sdk.model.extensions.inWholeTicks
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

private val drawn = subtitleTrack(5, "fre", SubtitleDelivery.BurnIn)
private val allTracks = listOf<MediaStreamTrack>(
	audioTrack(1, "eng"),
	audioTrack(2, "ger"),
	subtitleTrack(3, "eng"),
	subtitleTrack(4, "ger", SubtitleDelivery.Embedded(1)),
	drawn,
)

/** [allTracks] after a subtitle file was added: it comes first. */
private val renumbered = listOf<MediaStreamTrack>(
	subtitleTrack(0, "ita"),
	audioTrack(2, "eng"),
	audioTrack(3, "ger"),
)

private class Selection(val audio: Int?, val subtitle: Int?, val onResult: (TrackSelectionResult) -> Unit)

class TrackSelectionServiceTests : FunSpec({
	lateinit var job: Job

	beforeTest { job = Job() }
	afterTest { job.cancel() }

	class Setup {
		val player = TestPlayer(job)
		val languages = TrackLanguageMemory.InMemory()
		val selections = mutableListOf<Selection>()
		val restarts = player.start(StreamRestartService(Dispatchers.Unconfined))
		val service = player.start(TrackSelectionService(restarts, languages, Dispatchers.Unconfined))

		init {
			every { player.backend.selectTracks(any(), any(), any()) } answers {
				selections += Selection(
					audio = firstArg<MediaStreamAudioTrack?>()?.index,
					subtitle = secondArg<MediaStreamSubtitleTrack?>()?.index,
					onResult = thirdArg(),
				)
			}
		}

		suspend fun started() = apply { player.awaitStreamCollector() }

		fun play(
			entry: QueueEntry = videoEntry(),
			method: MediaConversionMethod = MediaConversionMethod.None,
			audio: Int? = 1,
			subtitle: Int? = null,
			burned: Int? = null,
			tracks: List<MediaStreamTrack> = allTracks,
			identifier: String = "session",
		): PlayableMediaStream = testStream(entry, method, identifier)
			.copy(tracks = tracks, audioIndex = audio, subtitleIndex = subtitle, burnedInSubtitleIndex = burned)
			.also(player::play)

		val selected get() = service.tracks.value.let { it.selectedAudio to it.selectedSubtitle }
	}

	test("a video starts with the server's tracks") {
		val setup = Setup().started()
		val stream = setup.play(subtitle = 3)

		setup.selected shouldBe (1 to 3)
		setup.service.tracks.value.entry shouldBe stream.queueEntry
		setup.service.tracks.value.subtitles.map { it.index } shouldBe listOf(3, 4, 5)
		setup.selections.single().let { it.audio to it.subtitle } shouldBe (1 to 3)
	}

	test("a video starts with the languages chosen last") {
		val setup = Setup().started()
		setup.languages.audioLanguage = "ger"
		setup.languages.subtitleLanguage = "ger"
		setup.play(subtitle = 3)

		setup.selected shouldBe (2 to 4)
		setup.selections.single().let { it.audio to it.subtitle } shouldBe (2 to 4)
	}

	test("choosing tracks of the file switches in the player and is remembered") {
		val setup = Setup().started()
		val entry = setup.play().queueEntry

		setup.service.selectAudio(2) shouldBe true
		setup.service.selectSubtitle(4) shouldBe true

		setup.selected shouldBe (2 to 4)
		setup.selections.last().let { it.audio to it.subtitle } shouldBe (2 to 4)
		setup.languages.audioLanguage shouldBe "ger"
		setup.languages.subtitleLanguage shouldBe "ger"
		entry.streamOptions shouldBe StreamOptions(audioStreamIndex = 2, subtitleStreamIndex = 4)
		setup.player.refreshes.shouldBeEmpty()

		setup.service.selectSubtitle(SUBTITLES_OFF) shouldBe true
		setup.languages.subtitleLanguage shouldBe ""
		setup.selections.last().subtitle.shouldBeNull()
	}

	test("the same choice again does nothing") {
		val setup = Setup().started()
		setup.play(subtitle = 3)

		setup.service.selectSubtitle(3) shouldBe true
		setup.service.selectAudio(1) shouldBe true
		setup.selections shouldHaveSize 1
		setup.languages.subtitleLanguage.shouldBeNull()
	}

	test("another audio track of a transcode comes with a new stream at the current position") {
		val setup = Setup().started()
		val entry = setup.play(method = MediaConversionMethod.Transcode).queueEntry

		setup.service.selectAudio(2) shouldBe true

		setup.player.refreshes shouldHaveSize 1
		entry.streamOptions shouldBe
			StreamOptions(startTicks = 5.minutes.inWholeTicks, audioStreamIndex = 2, subtitleStreamIndex = SUBTITLES_OFF)
		setup.selected.first shouldBe 2

		// The new stream has the track: nothing more to do
		setup.player.refreshes.single().done.complete(true)
		setup.play(entry, MediaConversionMethod.Transcode, audio = 2, identifier = "new")
		setup.player.refreshes shouldHaveSize 1
		setup.selected.first shouldBe 2
	}

	test("subtitles for the picture come with a new stream, and go with another one") {
		val setup = Setup().started()
		val entry = setup.play().queueEntry

		setup.service.selectSubtitle(5) shouldBe true
		entry.streamOptions?.subtitleStreamIndex shouldBe 5
		setup.player.refreshes.single().done.complete(true)
		setup.play(entry, MediaConversionMethod.Transcode, subtitle = 5, burned = 5, identifier = "burned")
		setup.selected.second shouldBe 5
		// The player must not show others on top
		setup.selections.last().subtitle.shouldBeNull()

		setup.service.selectSubtitle(SUBTITLES_OFF) shouldBe true
		setup.player.refreshes shouldHaveSize 2
		entry.streamOptions?.subtitleStreamIndex shouldBe SUBTITLES_OFF
	}

	test("subtitles the server does not draw although asked are off instead of asking forever") {
		val setup = Setup().started()
		val entry = setup.play().queueEntry
		setup.service.selectSubtitle(5)
		setup.player.refreshes.single().done.complete(true)

		setup.play(entry, subtitle = 5, identifier = "not burned")

		setup.selected.second shouldBe SUBTITLES_OFF
		setup.player.refreshes shouldHaveSize 1
	}

	test("never transcode: subtitles for the picture are not available, a separate audio file neither") {
		val setup = Setup().started()
		val external = audioTrack(7, "fre", containerIndex = null)
		setup.play(videoEntry(options = StreamOptions(transcodePolicy = TranscodePolicy.NEVER)), tracks = allTracks + external)

		setup.service.selectSubtitle(5) shouldBe false
		setup.service.selectAudio(7) shouldBe false
		setup.selected shouldBe (1 to SUBTITLES_OFF)
		setup.player.refreshes.shouldBeEmpty()
	}

	test("a track the player lacks: chosen audio comes from the server once, subtitles go off") {
		val setup = Setup().started()
		val entry = setup.play().queueEntry
		setup.service.selectAudio(2)
		setup.service.selectSubtitle(4)

		setup.selections.last().onResult(TrackSelectionResult(audioSelected = false, subtitleSelected = false))
		setup.selected shouldBe (2 to SUBTITLES_OFF)
		setup.player.refreshes shouldHaveSize 1
		setup.player.refreshes.last().done.complete(true)

		// The original file again: ask for a stream with only this track
		setup.play(entry, audio = 2, identifier = "second")
		setup.selections.last().onResult(TrackSelectionResult(audioSelected = false, subtitleSelected = true))
		entry.streamOptions?.enableDirectPlay shouldBe false
		setup.player.refreshes.last().done.complete(true)

		setup.play(entry, MediaConversionMethod.Remux, audio = 2, identifier = "third")
		setup.selections.last().audio.shouldBeNull()
		setup.player.refreshes shouldHaveSize 2
	}

	test("a track chosen while a new stream is on its way is asked for too, and stays when there is none") {
		val setup = Setup().started()
		val entry = setup.play().queueEntry
		setup.restarts.restart(entry, 30.minutes, keepOld = true) { it.copy(enableDirectPlay = false) }

		setup.service.selectAudio(2)
		setup.selections.last().audio shouldBe 2
		setup.player.refreshes shouldHaveSize 2
		setup.player.refreshes.last().let { it.keepOld to it.seekTo() } shouldBe (true to 30.minutes)
		entry.streamOptions?.let { it.audioStreamIndex to it.enableDirectPlay } shouldBe (2 to false)

		setup.player.refreshes.forEach { it.done.complete(false) }
		entry.streamOptions?.let { it.audioStreamIndex to it.enableDirectPlay } shouldBe (2 to true)
	}

	test("a player that answers at once that it lacks the track asks for one new stream, not two") {
		val setup = Setup().started()
		setup.play()
		every { setup.player.backend.selectTracks(any(), any(), any()) } answers {
			thirdArg<(TrackSelectionResult) -> Unit>()(TrackSelectionResult(audioSelected = false, subtitleSelected = true))
		}
		setup.service.selectAudio(2)
		setup.player.refreshes shouldHaveSize 1
	}

	listOf(MediaConversionMethod.None, MediaConversionMethod.Transcode).forEach { method ->
		test("audio chosen while the stream with added subtitles is on its way keeps them, under its new number, from $method") {
			val setup = Setup().started()
			val entry = setup.play(method = method).queueEntry
			// The new file comes first, all others move on by one
			setup.service.showAdded(entry, AddedSubtitle(0, "ita", null, false), listOf(2, 3), mapOf(3 to 4, 4 to 5, 5 to 6)) shouldBe true
			setup.service.selectAudio(2)
			setup.player.refreshes shouldHaveSize 2
			entry.streamOptions?.let { it.audioStreamIndex to it.subtitleStreamIndex } shouldBe (3 to 0)

			// Once it is there the numbers are the ones of the new stream
			setup.play(entry, method, audio = 3, subtitle = 0, tracks = renumbered, identifier = "second")
			setup.selected shouldBe (3 to 0)
			setup.service.selectAudio(2)
			entry.streamOptions?.audioStreamIndex shouldBe 2
		}
	}

	test("subtitles chosen while the stream with added ones is on its way come instead, under their new number") {
		val setup = Setup().started()
		val entry = setup.play().queueEntry
		setup.service.showAdded(entry, AddedSubtitle(0, "ita", null, false), listOf(2, 3), mapOf(3 to 4, 4 to 5, 5 to 6)) shouldBe true
		setup.service.selectSubtitle(4)
		entry.streamOptions?.subtitleStreamIndex shouldBe 5
		setup.service.selectAudio(2)
		entry.streamOptions?.subtitleStreamIndex shouldBe 5
		setup.service.selectSubtitle(SUBTITLES_OFF)
		entry.streamOptions?.subtitleStreamIndex shouldBe SUBTITLES_OFF
	}

	test("the file plays on with the tracks it had when the server has no stream with the chosen ones") {
		val setup = Setup().started()
		val external = audioTrack(7, "fre", containerIndex = null)
		val entry = setup.play(subtitle = 3, tracks = allTracks + external).queueEntry
		setup.selections.last().onResult(TrackSelectionResult(audioSelected = true, subtitleSelected = true))

		// One in a file of its own, and one the server has to draw
		setup.service.selectAudio(7)
		setup.service.selectSubtitle(5)
		setup.selected shouldBe (7 to 5)
		setup.player.refreshes.all { it.keepOld } shouldBe true
		setup.player.refreshes.toList().forEach { it.done.complete(false) }

		setup.selected shouldBe (1 to 3)
		entry.streamOptions?.let { Triple(it.audioStreamIndex, it.subtitleStreamIndex, it.enableDirectPlay) } shouldBe Triple(1, 3, true)
		setup.selections.last().let { it.audio to it.subtitle } shouldBe (1 to 3)
	}

	fun Setup.answer(audio: Boolean = true, subtitle: Boolean = true) =
		selections.last().onResult(TrackSelectionResult(audioSelected = audio, subtitleSelected = subtitle))
	val external = audioTrack(7, "fre", containerIndex = null)

	test("going back also after the server first sent the file again") {
		val setup = Setup().started()
		val entry = setup.play(subtitle = 3, tracks = allTracks + external).queueEntry
		setup.answer()
		setup.service.selectAudio(7)
		setup.languages.audioLanguage shouldBe "fre"
		setup.player.refreshes.single().done.complete(true)
		setup.play(entry, subtitle = 3, audio = 7, tracks = allTracks + external, identifier = "same file")
		setup.player.refreshes shouldHaveSize 2
		setup.player.refreshes.last().done.complete(false)

		setup.selected shouldBe (1 to 3)
		setup.selections.last().let { it.audio to it.subtitle } shouldBe (1 to 3)
		// Nor does the next item start with it
		setup.languages.audioLanguage.shouldBeNull()
		setup.languages.audioTrait.shouldBeNull()
	}

	test("audio the player can't play and the server does not convert goes back to the one before") {
		val setup = Setup().started()
		val entry = setup.play(subtitle = 3).queueEntry
		setup.answer()
		setup.service.selectAudio(2)
		setup.answer(audio = false)
		setup.player.refreshes.last().done.complete(false)

		setup.selected shouldBe (1 to 3)
		entry.streamOptions?.audioStreamIndex shouldBe 1
		setup.selections.last().audio shouldBe 1
		setup.languages.audioLanguage.shouldBeNull()
	}

	test("remembered audio nobody can play: another track plays, with the subtitles") {
		val setup = Setup().started()
		setup.languages.audioLanguage = "fre"
		val entry = setup.play(subtitle = 3, tracks = allTracks + external).queueEntry
		setup.player.refreshes.single().done.complete(false)

		setup.selected shouldBe (1 to 3)
		entry.streamOptions?.audioStreamIndex shouldBe 1
		setup.selections.last().let { it.audio to it.subtitle } shouldBe (1 to 3)
	}

	test("what the file has of the choice stays, also when the player refuses it") {
		val setup = Setup().started()
		setup.play(subtitle = 3)
		setup.answer()
		setup.service.selectSubtitle(5)
		setup.service.selectAudio(2)
		setup.player.refreshes.toList().forEach { it.done.complete(false) }
		setup.selected shouldBe (2 to 3)
		setup.languages.audioLanguage shouldBe "ger"
		setup.languages.subtitleLanguage.shouldBeNull()

		setup.answer(audio = false)
		setup.selected shouldBe (1 to 3)
		setup.languages.audioLanguage.shouldBeNull()
	}

	test("a request that was overtaken does not undo the choice") {
		val setup = Setup().started()
		val entry = setup.play(tracks = allTracks + external).queueEntry
		setup.answer()
		setup.service.selectAudio(7)
		setup.player.refreshes.single().run {
			overtaken = true
			done.complete(false)
		}
		entry.streamOptions?.audioStreamIndex shouldBe 7
	}

	test("subtitles that were off already do not come back") {
		val setup = Setup().started()
		setup.play(subtitle = 3, tracks = allTracks + external)
		setup.answer()
		setup.service.selectSubtitle(4)
		setup.answer(subtitle = false)
		setup.service.selectAudio(7)
		setup.player.refreshes.last().done.complete(false)
		setup.selected shouldBe (1 to SUBTITLES_OFF)
	}

	test("going back while added subtitles are on their way asks for them once more, then keeps the new numbers") {
		val setup = Setup().started()
		val entry = setup.play(subtitle = 3, tracks = allTracks + external).queueEntry
		setup.answer()
		setup.service.showAdded(entry, AddedSubtitle(0, "ita", null, false), listOf(2, 3, 8), mapOf(3 to 4, 4 to 5, 5 to 6))
		setup.service.selectAudio(7)
		setup.player.refreshes.toList().forEach { it.done.complete(false) }
		entry.streamOptions?.let { it.audioStreamIndex to it.subtitleStreamIndex } shouldBe (2 to 0)
		setup.languages.subtitleLanguage shouldBe "ita"

		setup.player.refreshes shouldHaveSize 3
		setup.player.refreshes.last().done.complete(false)
		setup.player.refreshes shouldHaveSize 3
		setup.selected shouldBe (1 to 3)
		entry.streamOptions?.let { it.audioStreamIndex to it.subtitleStreamIndex } shouldBe (2 to 4)
		setup.languages.subtitleLanguage.shouldBeNull()
		setup.service.selectAudio(2)
		entry.streamOptions?.audioStreamIndex shouldBe 3
	}

	/** Added subtitles did not come, together with audio the server can't deliver. The file has new numbers: 2 and 4 for 1 and 3. */
	fun Setup.keptWithNewNumbers(): PlayableMediaStream {
		val stream = play(subtitle = 3, tracks = allTracks + external)
		answer()
		service.showAdded(stream.queueEntry, AddedSubtitle(0, "ita", null, false), listOf(2, 3, 8), mapOf(3 to 4, 4 to 5, 5 to 6))
		service.selectAudio(7)
		player.refreshes.toList().forEach { it.done.complete(false) }
		player.refreshes.last().done.complete(false)
		return stream
	}

	test("subtitles added after others that did not come count on from the numbers of the file") {
		val setup = Setup().started()
		val entry = setup.keptWithNewNumbers().queueEntry
		val now = mapOf(0 to 1, 4 to 5, 5 to 6, 6 to 7)
		setup.service.showAdded(entry, AddedSubtitle(0, "spa", null, false), listOf(3, 4, 9), now)
		entry.streamOptions?.audioStreamIndex shouldBe 3
		setup.service.selectSubtitle(4)
		entry.streamOptions?.subtitleStreamIndex shouldBe 6
	}

	test("a kept stream plays with its own numbers when the user comes back to it") {
		val setup = Setup().started()
		val stream = setup.keptWithNewNumbers()
		setup.play(identifier = "next")
		// The other one has tracks of its own
		setup.service.selectSubtitle(4)
		setup.player.play(stream)
		setup.selected shouldBe (1 to 3)

		// The file on the server still has the new ones
		setup.service.selectAudio(2)
		stream.queueEntry.streamOptions?.let { it.audioStreamIndex to it.subtitleStreamIndex } shouldBe (3 to 4)
	}

	test("a new stream after going away has the new numbers") {
		val setup = Setup().started()
		val entry = setup.keptWithNewNumbers().queueEntry
		setup.restarts.restart(entry) { it }
		setup.play(identifier = "next")
		setup.play(entry, tracks = listOf(subtitleTrack(0, "ita"), audioTrack(2, "eng"), audioTrack(3, "ger"), subtitleTrack(4, "eng")))
		setup.selected shouldBe (2 to 4)
		setup.service.selectAudio(3)
		entry.streamOptions?.audioStreamIndex shouldBe 3
	}

	test("each audio track is tried once, the player keeps its own choice when it can play none") {
		val setup = Setup().started()
		setup.languages.audioLanguage = "eng"
		every { setup.player.backend.selectTracks(any(), any(), any()) } answers {
			thirdArg<(TrackSelectionResult) -> Unit>()(TrackSelectionResult(audioSelected = firstArg<Any?>() == null, subtitleSelected = true))
		}
		setup.play()
		setup.player.refreshes.single().done.complete(false)
		setup.selected.first.shouldBeNull()
		setup.player.refreshes shouldHaveSize 1
	}

	test("the only audio track the player can play is found") {
		val setup = Setup().started()
		setup.languages.audioLanguage = "eng"
		every { setup.player.backend.selectTracks(any(), any(), any()) } answers {
			val plays = firstArg<MediaStreamAudioTrack?>()?.index == 6
			thirdArg<(TrackSelectionResult) -> Unit>()(TrackSelectionResult(audioSelected = plays, subtitleSelected = true))
		}
		setup.play(tracks = allTracks + audioTrack(6, "spa"))
		setup.player.refreshes.single().done.complete(false)
		setup.selected.first shouldBe 6
	}

	test("the language of the playing track chosen once more stays when another one does not come") {
		val setup = Setup().started()
		setup.languages.audioLanguage = "ita"
		setup.play(tracks = allTracks + external)
		setup.answer()
		setup.service.selectAudio(1)
		setup.service.selectAudio(7)
		setup.player.refreshes.last().done.complete(false)
		setup.languages.audioLanguage shouldBe "eng"
	}

	test("subtitles the file does not have anymore are asked for by language") {
		val setup = Setup().started()
		val entry = setup.play().queueEntry
		setup.service.showAdded(entry, AddedSubtitle(0, "ita", null, false), listOf(2, 3), mapOf(3 to 4, 4 to 5))
		setup.service.selectSubtitle(5)
		entry.streamOptions?.subtitleStreamIndex.shouldBeNull()
	}

	test("a stream the server converted is not kept, it was ended") {
		val setup = Setup().started()
		setup.play(method = MediaConversionMethod.Transcode)
		setup.service.selectAudio(2)
		setup.player.refreshes.single().keepOld shouldBe false
	}

	test("the server's default audio the player can't find is no reason to convert the video") {
		val setup = Setup().started()
		setup.play()

		setup.selections.single().onResult(TrackSelectionResult(audioSelected = false, subtitleSelected = true))
		setup.player.refreshes.shouldBeEmpty()
	}

	test("a late result of a stream that is gone changes nothing") {
		val setup = Setup().started()
		setup.languages.audioLanguage = "ger"
		setup.play()
		val late = setup.selections.single()
		setup.play()

		late.onResult(TrackSelectionResult(audioSelected = false, subtitleSelected = false))
		setup.player.refreshes.shouldBeEmpty()
	}

	test("a stream preloaded before the last choice is corrected with one new stream at the resume position") {
		val setup = Setup().started()
		setup.languages.audioLanguage = "ger"
		setup.languages.subtitleLanguage = "fre"
		setup.player.position = setup.player.position.copy(active = Duration.ZERO)
		val entry = videoEntry(options = StreamOptions(startTicks = 30.minutes.inWholeTicks))
		setup.play(entry, MediaConversionMethod.Transcode, audio = 1)

		setup.player.refreshes.single().seekTo() shouldBe 30.minutes
		entry.streamOptions shouldBe
			StreamOptions(startTicks = 30.minutes.inWholeTicks, audioStreamIndex = 2, subtitleStreamIndex = 5)
	}

	test("going back to an item that needs a new stream starts it at its beginning, not where it was resumed") {
		val setup = Setup().started()
		setup.player.position = setup.player.position.copy(active = Duration.ZERO)
		val first = videoEntry(options = StreamOptions(startTicks = 20.minutes.inWholeTicks))
		val stream = setup.play(first, MediaConversionMethod.Transcode, audio = 1)
		setup.play(videoEntry(), identifier = "second")
		setup.service.selectAudio(2) shouldBe true

		setup.player.play(stream)

		setup.player.refreshes.single().let { refresh ->
			refresh.entry shouldBe first
			refresh.seekTo() shouldBe Duration.ZERO
		}
		first.streamOptions?.startTicks shouldBe 0
	}

	test("tracks without a number, like those of a channel the server did not look into, are left to the player") {
		val setup = Setup().started()
		setup.languages.audioLanguage = "ger"
		setup.play(audio = -1, tracks = listOf(audioTrack(-1, null, containerIndex = null)))

		setup.player.refreshes.shouldBeEmpty()
		setup.selected shouldBe (null to SUBTITLES_OFF)
		setup.selections.single().audio.shouldBeNull()
	}

	test("a separate audio file the server does not send although asked is asked for once more, not forever") {
		val setup = Setup().started()
		val tracks = allTracks + audioTrack(7, "fre", containerIndex = null)
		val entry = setup.play(tracks = tracks).queueEntry
		setup.service.selectAudio(7) shouldBe true
		setup.player.refreshes.last().done.complete(true)

		setup.play(entry, audio = 7, tracks = tracks, identifier = "second")
		entry.streamOptions?.enableDirectPlay shouldBe false
		setup.player.refreshes shouldHaveSize 2
		setup.player.refreshes.last().done.complete(true)

		setup.play(entry, audio = 7, tracks = tracks, identifier = "third")
		setup.player.refreshes shouldHaveSize 2
		setup.selections.last().audio.shouldBeNull()
	}

	test("subtitles added to the file show with a new stream, the chosen audio keeps its place under its new number") {
		val setup = Setup().started()
		val entry = setup.play().queueEntry
		setup.service.selectAudio(2)
		setup.service.showAdded(entry, AddedSubtitle(0, "ita", "Italiano", forced = false), listOf(2, 3), mapOf(3 to 4, 4 to 5, 5 to 6)) shouldBe true
		entry.streamOptions?.audioStreamIndex shouldBe 3
		entry.streamOptions?.subtitleStreamIndex shouldBe 0
		setup.languages.subtitleLanguage shouldBe "ita"
		setup.player.refreshes shouldHaveSize 1

		setup.player.entry.value = videoEntry()
		setup.service.showAdded(entry, AddedSubtitle(0, "ita", "Italiano", forced = false), listOf(2, 3), mapOf(3 to 4, 4 to 5, 5 to 6)) shouldBe false
	}

	test("music has no track choice") {
		val setup = Setup().started()
		setup.play(videoEntry(options = null))

		setup.service.tracks.value shouldBe PlaybackTracks()
		setup.service.selectAudio(2) shouldBe false
		setup.service.selectSubtitle(3) shouldBe false
		setup.selections.shouldBeEmpty()
		setup.languages.subtitleLanguage.shouldBeNull()
	}

	test("nothing is selected once the entry is left or playback stopped") {
		val setup = Setup().started()
		setup.play()
		setup.player.entry.value = videoEntry()
		setup.service.selectAudio(2) shouldBe false

		setup.player.currentStream.value = null
		setup.service.tracks.value shouldBe PlaybackTracks()
	}
})
