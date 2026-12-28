package org.jellyfin.androidtv.ui.playback

import android.content.Context
import android.content.Intent
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import org.jellyfin.androidtv.ui.navigation.ActivityDestinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaType
import java.util.UUID
import kotlin.time.Duration.Companion.minutes
import org.jellyfin.androidtv.data.repository.ExternalPlayer

class PlaybackLauncherTests : FunSpec({
	fun item(type: BaseItemKind, mediaType: MediaType = MediaType.VIDEO) = BaseItemDto(id = UUID.randomUUID(), type = type, mediaType = mediaType)

	val media = mockk<MediaManager>(relaxed = true)
	val navigation = mockk<NavigationRepository>(relaxed = true)
	val context = mockk<Context>(relaxed = true)
	val queue = VideoQueueManager()
	val intent = mockk<Intent>(relaxed = true)
	val parts = VideoParts()
	fun launcher(external: Boolean) = PlaybackLauncher(
		media, queue, navigation, mockk { every { getCurrentExternalPlayerApp(any()) } returns if (external) mockk() else null }, parts,
	)

	beforeTest {
		mockkObject(ActivityDestinations)
		every { ActivityDestinations.externalPlayer(any(), any(), any()) } returns intent
	}
	afterTest { unmockkObject(ActivityDestinations) }

	test("an audio book goes on where the user was") {
		val book = item(BaseItemKind.AUDIO_BOOK, MediaType.AUDIO)
		launcher(external = false).launch(context, listOf(book), position = 60_000)
		verify { media.playNow(context, listOf(book), 0, false, 1.minutes) }
	}

	test("the external player gets the film without the intros, those stay in the own player") {
		val intro = item(BaseItemKind.TRAILER)
		val film = item(BaseItemKind.MOVIE)
		launcher(external = true).launch(context, listOf(intro, film))
		queue.getCurrentVideoQueue() shouldBe listOf(film)
		queue.getCurrentMediaPosition() shouldBe 0
		verify(exactly = 1) { context.startActivity(any()) }
		// Not started from an activity: Android refuses without it
		verify { intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }

		launcher(external = false).launch(context, listOf(intro, film))
		queue.getCurrentVideoQueue() shouldBe listOf(intro, film)
	}

	test("one film goes to the player asked for although the settings play in the app") {
		val film = item(BaseItemKind.MOVIE)
		launcher(external = false).launch(context, listOf(film), position = 60_000, externalPlayer = ExternalPlayer("VLC", "a/b"))
		verify { ActivityDestinations.externalPlayer(context, 1.minutes, "a/b") }
	}

	test("music in a list of videos is left out, and the other way round") {
		val (song, other) = List(2) { item(BaseItemKind.AUDIO, MediaType.AUDIO) }
		val (film, second) = List(2) { item(BaseItemKind.MOVIE) }
		launcher(external = false).launch(context, listOf(film, song, second))
		queue.getCurrentVideoQueue() shouldBe listOf(film, second)

		launcher(external = false).launch(context, listOf(film, song, second), itemsPosition = 2)
		queue.getCurrentMediaPosition() shouldBe 1

		launcher(external = false).launch(context, listOf(song, film, other), itemsPosition = 2)
		verify { media.playNow(context, listOf(song, other), 1, false, any()) }
	}

	test("shuffled, the second file of an episode stays behind the first") {
		val episodes = List(8) { item(BaseItemKind.EPISODE) }
		val second = item(BaseItemKind.VIDEO)
		parts.add(listOf(second))
		repeat(20) {
			launcher(external = false).launch(context, episodes.take(4) + second + episodes.drop(4), shuffle = true)
			val order = queue.getCurrentVideoQueue()
			order.size shouldBe 9
			order[order.indexOf(second) - 1] shouldBe episodes[3]
		}
	}
})
