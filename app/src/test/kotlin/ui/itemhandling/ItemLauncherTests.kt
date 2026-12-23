package org.jellyfin.androidtv.ui.itemhandling

import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldNotBeEmpty
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.playback.MediaManager
import org.jellyfin.androidtv.ui.playback.PlaybackLauncher
import org.jellyfin.androidtv.util.PlaybackHelper
import org.jellyfin.androidtv.util.apiclient.Response
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind

@OptIn(ExperimentalCoroutinesApi::class)
class ItemLauncherTests : FunSpec({
	fun lifecycle(state: Lifecycle.State) = mockk<Lifecycle> { every { currentState } returns state }

	/** A page on show or the activity, with a lifecycle the test moves by hand. */
	class Owner : LifecycleOwner {
		override val lifecycle = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
	}

	/** A film card clicked on the screen [screen] of [activity]; the items to play arrive when the test says so. */
	class Click {
		val activityOwner = Owner()
		val screen = Owner()
		val playbackLauncher = mockk<PlaybackLauncher>(relaxed = true)
		val pending = mutableListOf<Response<List<BaseItemDto>>>()

		private val film = ItemTestItems.item(BaseItemKind.MOVIE)
		private val playbackHelper = mockk<PlaybackHelper> {
			every { getItemsToPlay(any(), any(), any(), any(), any()) } answers { pending += arg<Response<List<BaseItemDto>>>(4) }
		}

		// The activity outlives the screen
		val activity = mockk<ComponentActivity>(relaxed = true) {
			every { lifecycle } returns activityOwner.lifecycle
		}

		private val launcher = ItemLauncher(
			api = mockk(),
			navigationRepository = mockk(relaxed = true),
			mediaManager = mockk<MediaManager>(relaxed = true),
			playbackLauncher = playbackLauncher,
			playbackHelper = playbackHelper,
		)

		fun ok() = launcher.launch(ItemTestItems.row(film, BaseRowItemSelectAction.Play), LaunchContext(), activity, screen)

		fun itemsFail() = pending.shouldNotBeEmpty().forEach { it.onError(IllegalStateException("offline")) }

		fun itemsArrive() = pending.shouldNotBeEmpty().forEach { it.onResponse(listOf(film)) }

		fun playbackStarts(times: Int) = verify(exactly = times) { playbackLauncher.launch(any(), any(), any(), any(), any(), any()) }
	}

	beforeTest {
		Dispatchers.setMain(UnconfinedTestDispatcher())
		mockkStatic(Toast::class)
		every { Toast.makeText(any(), any<Int>(), any()) } returns mockk(relaxed = true)
	}
	afterTest {
		unmockkStatic(Toast::class)
		Dispatchers.resetMain()
	}

	test("a film clicked on a screen that is still shown starts once its items arrive") {
		val click = Click()

		click.ok()
		click.itemsArrive()

		click.playbackStarts(1)
	}

	test("Back while the items load cancels the load with the page, so no playback starts afterwards") {
		val click = Click()

		click.ok()
		// The screen is left, the activity stays started
		click.screen.lifecycle.currentState = Lifecycle.State.DESTROYED
		click.activityOwner.lifecycle.currentState shouldBe Lifecycle.State.RESUMED
		click.itemsArrive()

		click.playbackStarts(0)
	}

	test("items that could not be loaded say so, unless the screen was left") {
		val click = Click()
		click.ok()
		click.itemsFail()
		verify(exactly = 1) { Toast.makeText(any(), R.string.msg_cannot_play_time, any()) }

		val left = Click()
		left.ok()
		left.screen.lifecycle.currentState = Lifecycle.State.CREATED
		left.itemsFail()
		verify(exactly = 1) { Toast.makeText(any(), R.string.msg_cannot_play_time, any()) }
		left.playbackStarts(0)
	}

	test("OK pressed twice while the items load starts the playback once") {
		val click = Click()

		click.ok()
		click.ok()
		click.itemsArrive()

		click.playbackStarts(1)
	}

	test("what was loaded for a visible screen is handed over") {
		loadWhileStarted(lifecycle(Lifecycle.State.RESUMED)) { "channel" } shouldBe "channel"
		loadWhileStarted(lifecycle(Lifecycle.State.STARTED)) { "channel" } shouldBe "channel"
	}

	test("an app sent to the background while loading starts nothing") {
		loadWhileStarted(lifecycle(Lifecycle.State.CREATED)) { "chapter" }.shouldBeNull()
	}

	test("a failed load hands over nothing") {
		loadWhileStarted<String>(lifecycle(Lifecycle.State.RESUMED)) { null }.shouldBeNull()
	}
})
