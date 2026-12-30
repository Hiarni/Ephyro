package org.jellyfin.androidtv.ui.startup

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.jellyfin.androidtv.auth.model.AuthenticationSortBy
import org.jellyfin.androidtv.auth.model.PrivateUser
import org.jellyfin.androidtv.auth.model.PublicUser
import org.jellyfin.androidtv.auth.model.Server
import org.jellyfin.androidtv.auth.repository.ServerRepository
import org.jellyfin.androidtv.auth.repository.ServerUserRepository
import org.jellyfin.androidtv.auth.repository.Session
import org.jellyfin.androidtv.auth.repository.SessionRepository
import org.jellyfin.androidtv.auth.store.AuthenticationPreferences
import org.jellyfin.androidtv.preference.constant.UserSelectBehavior
import org.jellyfin.androidtv.wake.ServerWaker
import java.util.UUID

@OptIn(ExperimentalCoroutinesApi::class)
class StartupViewModelTests : FunSpec({
	val server = Server(id = UUID(1, 1), name = "Demo", address = "http://demo", version = "10.11.0")
	val second = server.copy(id = UUID(1, 2), name = "Zweiter")
	val mara = PrivateUser(UUID(0, 1), server.id, "Mara", "token", null, lastUsed = 5)
	val ben = PublicUser(UUID(0, 2), server.id, "Ben", null, null)
	val publicMara = PublicUser(mara.id, server.id, "Mara", null, null)

	val dispatcher = StandardTestDispatcher()
	beforeTest { Dispatchers.setMain(dispatcher) }
	afterTest { Dispatchers.resetMain() }

	val servers = mockk<ServerRepository>(relaxed = true) {
		every { storedServers } returns MutableStateFlow(listOf(server, second))
	}
	val preferences = mockk<AuthenticationPreferences> {
		every { this@mockk[AuthenticationPreferences.sortBy] } returns AuthenticationSortBy.ALPHABETICAL
	}

	fun viewModel(users: ServerUserRepository, sessions: SessionRepository = mockk(relaxed = true), waker: ServerWaker = mockk(relaxed = true)) =
		StartupViewModel(servers, users, mockk(relaxed = true), preferences, sessions, mockk(relaxed = true), waker)

	test("the users of this device are there at once, the public ones follow without a second card") {
		runTest(dispatcher) {
			val answer = CompletableDeferred<List<PublicUser>>()
			val viewModel = viewModel(mockk {
				every { getStoredServerUsers(server) } returns listOf(mara)
				coEvery { getPublicServerUsers(server) } coAnswers { answer.await() }
			})
			viewModel.loadUsers(server)
			advanceUntilIdle()
			viewModel.users.value?.users.orEmpty() shouldContainExactly listOf(mara)

			answer.complete(listOf(publicMara, ben))
			advanceUntilIdle()
			viewModel.users.value?.users.orEmpty() shouldContainExactly listOf(ben, mara)
		}
	}

	test("public users that did not come follow once the server answers, the known ones stay") {
		runTest(dispatcher) {
			val answers = ArrayDeque<List<PublicUser>?>(listOf(listOf(ben), null, null, listOf(publicMara, ben)))
			val viewModel = viewModel(mockk {
				every { getStoredServerUsers(server) } returns listOf(mara)
				coEvery { getPublicServerUsers(server) } answers { answers.removeFirst() }
			})
			viewModel.loadUsers(server)
			advanceUntilIdle()
			viewModel.loadUsers(server)
			advanceTimeBy(100)
			viewModel.users.value?.users.orEmpty() shouldContainExactly listOf(ben, mara)
			answers.size shouldBe 2
			advanceUntilIdle()
			viewModel.users.value?.users.orEmpty() shouldContainExactly listOf(ben, mara)
			answers.size shouldBe 0
		}
	}

	test("without users it is only told that there are none once the server answered") {
		runTest(dispatcher) {
			val answer = CompletableDeferred<List<PublicUser>>()
			val viewModel = viewModel(mockk {
				every { getStoredServerUsers(server) } returns emptyList()
				coEvery { getPublicServerUsers(server) } coAnswers { answer.await() }
			})
			viewModel.loadUsers(server)
			advanceUntilIdle()
			viewModel.users.value shouldBe ServerUsers(server.id, null)

			answer.complete(emptyList())
			advanceUntilIdle()
			viewModel.users.value shouldBe ServerUsers(server.id, emptyList())
		}
	}

	test("a slow answer of the server before does not end up in the list of the next one") {
		runTest(dispatcher) {
			val slow = CompletableDeferred<List<PublicUser>>()
			val viewModel = viewModel(mockk {
				every { getStoredServerUsers(any()) } returns emptyList()
				coEvery { getPublicServerUsers(server) } coAnswers { slow.await() }
				coEvery { getPublicServerUsers(second) } returns emptyList()
			})
			viewModel.loadUsers(server)
			advanceUntilIdle()
			viewModel.loadUsers(second)
			slow.complete(listOf(ben))
			advanceUntilIdle()
			viewModel.users.value shouldBe ServerUsers(second.id, emptyList())
		}
	}

	test("the server of whoever is signed in is woken, not that of the user the app usually starts with") {
		runTest(dispatcher) {
			every { preferences[AuthenticationPreferences.autoLoginUserBehavior] } returns UserSelectBehavior.SPECIFIC_USER
			every { preferences[AuthenticationPreferences.autoLoginServerId] } returns server.id.toString()
			val session = MutableStateFlow<Session?>(Session(ben.id, second.id, "token"))
			val sessions = mockk<SessionRepository>(relaxed = true) {
				every { currentSession } returns session
				every { lockedAccount } returns MutableStateFlow(null)
			}
			val woken = mutableListOf<UUID>()
			val waker = mockk<ServerWaker> { coEvery { wake(any(), any()) } answers { woken += firstArg<Server>().id; true } }
			val viewModel = viewModel(mockk(), sessions, waker)
			viewModel.wakeServer()
			viewModel.awaitServer() shouldBe true

			session.value = null
			viewModel.wakeServer()
			viewModel.awaitServer()
			woken shouldContainExactly listOf(second.id, server.id)
		}
	}

	test("an account waiting for its PIN: its server is woken, not that of the usual user") {
		runTest(dispatcher) {
			every { preferences[AuthenticationPreferences.autoLoginUserBehavior] } returns UserSelectBehavior.SPECIFIC_USER
			every { preferences[AuthenticationPreferences.autoLoginServerId] } returns server.id.toString()
			val sessions = mockk<SessionRepository>(relaxed = true) {
				every { currentSession } returns MutableStateFlow(null)
				every { lockedAccount } returns MutableStateFlow(Session(ben.id, second.id, "token"))
			}
			val woken = mutableListOf<UUID>()
			val waker = mockk<ServerWaker> { coEvery { wake(any(), any()) } answers { woken += firstArg<Server>().id; true } }
			val viewModel = viewModel(mockk(), sessions, waker)
			viewModel.wakeServer()
			viewModel.awaitServer()
			woken shouldContainExactly listOf(second.id)
		}
	}

	test("after waking the server the user is signed in, but not while switching the user") {
		runTest(dispatcher) {
			every { preferences[AuthenticationPreferences.autoLoginUserBehavior] } returns UserSelectBehavior.LAST_USER
			val session = MutableStateFlow<Session?>(null)
			val sessions = mockk<SessionRepository>(relaxed = true) {
				every { currentSession } returns session
				every { lockedAccount } returns MutableStateFlow(null)
				coEvery { restoreSession(false) } answers { session.value = Session(mara.id, server.id, "token") }
			}
			val viewModel = viewModel(mockk(), sessions, mockk { coEvery { wake(any(), any()) } returns true })
			viewModel.wakeServer()
			viewModel.signInAfterWaking(switching = true) shouldBe false
			session.value shouldBe null

			viewModel.wakeServer()
			viewModel.signInAfterWaking(switching = false) shouldBe true
			// Nobody slept
			session.value = null
			viewModel.signInAfterWaking(switching = false) shouldBe false
		}
	}

	test("loading again keeps the public users on show and takes over a sign out") {
		runTest(dispatcher) {
			var stored = listOf(mara)
			var answer = CompletableDeferred(listOf(ben))
			val viewModel = viewModel(mockk {
				every { getStoredServerUsers(server) } answers { stored }
				coEvery { getPublicServerUsers(server) } coAnswers { answer.await() }
			})
			viewModel.loadUsers(server)
			advanceUntilIdle()

			val signedOut = mara.copy(accessToken = null)
			stored = listOf(signedOut)
			answer = CompletableDeferred()
			viewModel.signOut(server, mara)
			advanceUntilIdle()
			viewModel.users.value?.users.orEmpty() shouldContainExactly listOf(ben, signedOut)
		}
	}
})
