package org.jellyfin.androidtv.data.eventhandling

import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.jellyfin.androidtv.data.model.DataRefreshService
import org.jellyfin.androidtv.util.PlaybackHelper
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.sockets.SocketApi
import org.jellyfin.sdk.api.sockets.SocketApiState
import org.jellyfin.sdk.model.api.OutboundWebSocketMessage
import org.jellyfin.sdk.model.api.PlayCommand
import org.jellyfin.sdk.model.api.PlayMessage
import org.jellyfin.sdk.model.api.PlayRequest
import java.util.UUID
import kotlin.reflect.KClass

@OptIn(ExperimentalCoroutinesApi::class)
class SocketHandlerTests : FunSpec({
	class Socket : SocketApi {
		val messages = MutableSharedFlow<OutboundWebSocketMessage>()
		override val state = MutableStateFlow<SocketApiState>(SocketApiState.Disconnected())
		override fun subscribeAll(): Flow<OutboundWebSocketMessage> = messages

		@Suppress("UNCHECKED_CAST")
		override fun <T : OutboundWebSocketMessage> subscribe(messageType: KClass<T>): Flow<T> =
			messages.filterIsInstance(messageType)
	}

	class Setup {
		val socket = Socket()
		val refresh = DataRefreshService()
		val playback = mockk<PlaybackHelper>(relaxed = true)
		var signedIn = true

		init {
			val owner = mockk<LifecycleOwner>()
			val lifecycle = LifecycleRegistry.createUnsafe(owner).apply { currentState = Lifecycle.State.RESUMED }
			every { owner.lifecycle } returns lifecycle
			SocketHandler(
				mockk(relaxed = true),
				mockk<ApiClient> { every { webSocket } returns socket },
				refresh,
				mockk(relaxed = true),
				mockk(relaxed = true),
				mockk(relaxed = true),
				playback,
				mockk(relaxed = true),
				lifecycle,
				isSignedIn = { signedIn },
			)
		}
	}

	beforeTest {
		Dispatchers.setMain(UnconfinedTestDispatcher())
		mockkStatic(SystemClock::class)
		every { SystemClock.elapsedRealtime() } returns 0
	}
	afterTest {
		unmockkStatic(SystemClock::class)
		Dispatchers.resetMain()
	}

	test("nothing is played while nobody is signed in") {
		val setup = Setup()
		withTimeout(5_000) { setup.socket.messages.subscriptionCount.first { it > 2 } }
		val message = PlayMessage(
			data = PlayRequest(itemIds = listOf(UUID.randomUUID()), playCommand = PlayCommand.PLAY_NOW, controllingUserId = UUID.randomUUID()),
			messageId = UUID.randomUUID(),
		)
		setup.signedIn = false
		setup.socket.messages.emit(message)
		// Handled on another thread
		Thread.sleep(200)
		setup.signedIn = true
		verify(exactly = 0) { setup.playback.retrieveAndPlay(any<List<UUID>>(), any(), any(), any(), any()) }
		setup.socket.messages.emit(message)
		verify(timeout = 5_000, exactly = 1) { setup.playback.retrieveAndPlay(any<List<UUID>>(), any(), any(), any(), any()) }
	}

	test("a connection that comes back tells that changes may be unheard, the first one does not") {
		val setup = Setup()
		withTimeout(5_000) { setup.socket.state.subscriptionCount.first { it > 0 } }
		val start = setup.refresh.lastUserDataUpdate.shouldNotBeNull()
		setup.socket.state.value = SocketApiState.Connected
		Thread.sleep(100)
		setup.refresh.lastUserDataUpdate shouldBe start
		setup.socket.state.value = SocketApiState.Disconnected()
		Thread.sleep(100)
		setup.socket.state.value = SocketApiState.Connected
		withTimeout(5_000) { setup.refresh.userDataUpdates.first { it != start } }
	}
})
