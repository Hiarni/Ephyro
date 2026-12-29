package org.jellyfin.androidtv.ui.player.video

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.jellyfin.androidtv.R
import org.jellyfin.playback.core.queue.QueueEntry
import org.jellyfin.playback.jellyfin.queue.baseItem
import org.jellyfin.playback.jellyfin.track.AddedSubtitle
import org.jellyfin.playback.jellyfin.track.TrackSelectionService
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaStream
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.RemoteSubtitleInfo
import java.util.UUID
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

private fun stream(type: MediaStreamType, index: Int, language: String, external: Boolean = false, title: String = language) =
	mockk<MediaStream>(relaxed = true) {
		io.mockk.every { this@mockk.type } returns type
		io.mockk.every { this@mockk.index } returns index
		io.mockk.every { this@mockk.language } returns language
		io.mockk.every { displayTitle } returns title
		io.mockk.every { codec } returns "srt"
		io.mockk.every { path } returns null
		io.mockk.every { isExternal } returns external
	}

class SubtitleSearchTests : FunSpec({
	val before = listOf(
		stream(MediaStreamType.AUDIO, 1, "eng"),
		stream(MediaStreamType.SUBTITLE, 2, "eng"),
	)
	val after = listOf(
		stream(MediaStreamType.SUBTITLE, 0, "ger", external = true),
		stream(MediaStreamType.AUDIO, 2, "eng"),
		stream(MediaStreamType.SUBTITLE, 3, "eng"),
	)
	val video = UUID.randomUUID()
	val entry = QueueEntry().also { it.baseItem = BaseItemDto(id = video, type = BaseItemKind.MOVIE) }

	test("the added subtitles are found although all numbers moved, also a second one of the same name") {
		addedSubtitle(before, before) shouldBe null
		addedSubtitle(before, after)?.index shouldBe 0
		addedSubtitle(after, after + stream(MediaStreamType.SUBTITLE, 4, "ger", external = true))?.index shouldBe 4
	}

	test("downloaded subtitles show once the server has read them in") {
		runTest {
			var reads = 0
			val server = mockk<SubtitleServer> {
				coEvery { download(video, "a") } returns Unit
				coEvery { streams(video) } answers { if (reads++ < 3) before else after }
			}
			val tracks = mockk<TrackSelectionService>(relaxed = true)
			val told = mutableListOf<Int>()
			val search = SubtitleSearch(server, tracks, backgroundScope, told::add)
			search.download(entry, RemoteSubtitleInfo(id = "a"))
			// A second press changes nothing
			search.download(entry, RemoteSubtitleInfo(id = "b"))
			advanceTimeBy(5.seconds)
			verify(exactly = 1) { tracks.showAdded(entry, AddedSubtitle(0, "ger", "ger", false), listOf(2), mapOf(2 to 3)) }
			told shouldContainExactly listOf(R.string.player_subtitle_loading)
		}
	}

	test("it says so when the server does not find or read in the subtitles") {
		runTest {
			val server = mockk<SubtitleServer> {
				coEvery { download(video, "a") } returns Unit
				coEvery { download(video, "b") } throws IllegalStateException()
				coEvery { streams(video) } returns before
			}
			val told = mutableListOf<Int>()
			val search = SubtitleSearch(server, null, backgroundScope, told::add)
			search.download(entry, RemoteSubtitleInfo(id = "a"))
			advanceTimeBy(1.minutes)
			search.download(entry, RemoteSubtitleInfo(id = "b"))
			runCurrent()
			told shouldContainExactly listOf(
				R.string.player_subtitle_loading, R.string.player_subtitle_not_read_in,
				R.string.player_subtitle_loading, R.string.player_subtitle_load_failed,
			)
		}
	}

	test("the search puts what fits the file first, and only offers itself with the right to do it") {
		runTest {
			val exact = RemoteSubtitleInfo(id = "2", isHashMatch = true)
			val other = RemoteSubtitleInfo(id = "1")
			val server = mockk<SubtitleServer> {
				coEvery { canSearch() } returns true
				coEvery { search(video, "ger") } returns listOf(other, exact, RemoteSubtitleInfo())
				coEvery { search(video, "eng") } throws IllegalStateException()
			}
			val search = SubtitleSearch(server, null, backgroundScope) {}
			search.checkAvailable(allowed = false)
			search.available shouldBe false
			search.checkAvailable(allowed = true)
			search.available shouldBe true
			search.language = "ger"
			search.start(entry)
			search.results shouldBe SubtitleResults.Searching
			runCurrent()
			search.results shouldBe SubtitleResults.Found(listOf(exact, other))
			search.language = "eng"
			search.start(entry)
			runCurrent()
			search.results shouldBe SubtitleResults.Failed
		}
	}

	test("the likely languages come first and none twice, whichever of its two codes is used") {
		val languages = searchLanguages(listOf("ger", null, "und", "", "deu", "eng"))
		languages.take(3) shouldBe listOf("ger", "eng", "fra")
		languages.count { it == "deu" } shouldBe 0
	}
})
