package org.jellyfin.androidtv.ui.livetv

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.jellyfin.androidtv.preference.SystemPreferences
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import java.io.IOException
import java.time.LocalDateTime
import java.util.UUID

/** A server for live TV that notes what it was asked. */
class FakeLiveTvServer : LiveTvServer {
	class Request(val channels: List<UUID>, val minEnd: LocalDateTime, val maxStart: LocalDateTime)

	var channels = emptyList<BaseItemDto>()
	var programs = emptyList<BaseItemDto>()
	var fail = false
	var failPrograms = false
	var wait: CompletableDeferred<Unit>? = null
	var channelRequests = 0
	val sortings = mutableListOf<ChannelSorting>()
	val requests = mutableListOf<Request>()

	override suspend fun channels(sorting: ChannelSorting): List<BaseItemDto> {
		channelRequests++
		sortings += sorting
		val answer = channels
		wait?.await()
		if (fail) throw IOException("channels")
		return answer
	}

	override suspend fun programs(channels: List<UUID>, minEnd: LocalDateTime, maxStart: LocalDateTime): List<BaseItemDto> {
		requests += Request(channels, minEnd, maxStart)
		if (fail || failPrograms) throw IOException("programs")
		return programs.filter { it.channelId in channels && it.startDate!! < maxStart && it.endDate!! > minEnd }
	}
}

fun tvChannel(name: String = "Kanal") = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.TV_CHANNEL, name = name)

fun tvProgram(channel: BaseItemDto, start: LocalDateTime, minutes: Long, name: String = "Sendung") = BaseItemDto(
	id = UUID.randomUUID(),
	type = BaseItemKind.PROGRAM,
	name = name,
	channelId = channel.id,
	startDate = start,
	endDate = start.plusMinutes(minutes),
)

fun liveTvPreferences(stored: MutableMap<Any, String> = mutableMapOf()) = mockk<SystemPreferences> {
	for (preference in listOf(SystemPreferences.liveTvLastChannel, SystemPreferences.liveTvPrevChannel)) {
		every { get(preference) } answers { stored[preference].orEmpty() }
		every { set(preference, any()) } answers { stored[preference] = secondArg() }
	}
}

@OptIn(ExperimentalCoroutinesApi::class)
class LiveTvRepositoryTests : FunSpec({
	val sorting = ChannelSorting(byLastPlayed = false, favoritesFirst = true)
	val time = LocalDateTime.of(2026, 5, 4, 20, 47, 12)
	fun repository(server: LiveTvServer) = LiveTvRepository(server, liveTvPreferences()) { sorting }

	test("channels are kept when the server fails later") {
		runTest {
			val server = FakeLiveTvServer().apply { channels = listOf(tvChannel(), tvChannel()) }
			val repository = repository(server)
			repository.loadChannels() shouldBe true
			server.fail = true
			repository.loadChannels() shouldBe false
			repository.channels.value shouldBe server.channels
			server.sortings.first() shouldBe sorting
		}
	}

	test("loading the channels does not use up a change") {
		runTest {
			val repository = repository(FakeLiveTvServer().apply { channels = listOf(tvChannel()) })
			val before = repository.changes
			repository.invalidate()
			repository.loadChannels()
			repository.changes shouldBe before + 1
		}
	}

	test("an answer for the previous user does not reach the next") {
		runTest {
			val server = FakeLiveTvServer().apply {
				channels = listOf(tvChannel())
				wait = CompletableDeferred()
			}
			val repository = repository(server)
			val loading = async { repository.loadChannels() }
			runCurrent()
			repository.clear()
			server.wait?.complete(Unit)

			loading.await() shouldBe false
			repository.channels.value shouldBe emptyList()
		}
	}

	test("programs are asked for from the half hour, and what ended before the start is left out") {
		runTest {
			val channel = tvChannel()
			val ended = tvProgram(channel, time.withHour(20).withMinute(0).withSecond(0), 45)
			val running = tvProgram(channel, time.withMinute(45).withSecond(0), 30)
			val server = FakeLiveTvServer().apply { programs = listOf(ended, running) }

			repository(server).loadPrograms(listOf(channel.id), time, time.plusHours(9)) shouldBe mapOf(channel.id to listOf(running))
			server.requests.single().minEnd shouldBe LocalDateTime.of(2026, 5, 4, 20, 30)
			server.requests.single().maxStart shouldBe time.plusHours(9).minusSeconds(1)
		}
	}

	test("without an answer the programs are unknown, without channels nothing is asked") {
		runTest {
			val server = FakeLiveTvServer().apply { fail = true }
			repository(server).loadPrograms(listOf(UUID.randomUUID()), time, time.plusHours(1)) shouldBe null
			server.requests.clear()
			repository(server).loadPrograms(emptyList(), time, time.plusHours(1)) shouldBe emptyMap()
			server.requests.size shouldBe 0
		}
	}

	test("the old player finds the channels through TvManager, and another user does not") {
		runTest {
			val channels = listOf(tvChannel("a"), tvChannel("b"))
			val repository = repository(FakeLiveTvServer().apply { this.channels = channels })
			startKoin { modules(module { single { repository } }) }
			try {
				TvManager.getAllChannels() shouldBe emptyList()
				TvManager.getChannel(0) shouldBe null

				repository.loadChannels()
				TvManager.getAllChannelsIndex(channels[1].id) shouldBe 1
				TvManager.getChannel(1) shouldBe channels[1]
				TvManager.getChannel(-1) shouldBe null
				TvManager.getChannel(2) shouldBe null

				TvManager.onSessionChanged()
				TvManager.getAllChannels() shouldBe emptyList()
				TvManager.getAllChannelsIndex(channels[0].id) shouldBe -1
			} finally {
				stopKoin()
			}
		}
	}
})
