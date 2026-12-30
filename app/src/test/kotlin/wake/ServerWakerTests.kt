package org.jellyfin.androidtv.wake

import android.content.SharedPreferences
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldBeEmpty
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.jellyfin.androidtv.auth.model.Server
import org.jellyfin.sdk.model.api.PublicSystemInfo
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private class FakeNetwork(private val awakeAfter: Int) : WakeNetwork {
	var asked = 0
	val sent = mutableListOf<ByteArray>()

	override suspend fun answers(server: Server, within: Duration): Boolean {
		if (asked++ >= awakeAfter) return true
		delay(within)
		return false
	}

	override suspend fun send(packet: ByteArray) = sent.add(packet)
	override suspend fun findMac(server: Server): String? = null
}

@OptIn(ExperimentalCoroutinesApi::class)
class ServerWakerTests : FunSpec({
	val server = Server(id = UUID(1, 1), name = "Demo", address = "http://demo", version = "10.11.0")
	val mac = "A4:BB:6D:01:02:03"
	fun store(on: Boolean = true) = mockk<SharedPreferences> {
		every { getBoolean(any(), any()) } returns on
		every { getString(any(), any()) } returns mac
	}

	test("the address is taken however it is written, anything else is refused") {
		macAddress("a4-bb-6d-01-02-03") shouldBe mac
		macAddress(" A4BB6D010203 ") shouldBe mac
		macAddress("a4bb.6d01.0203") shouldBe mac
		macAddress("A4:BB:6D:01:02") shouldBe null
		macAddress("A4:BB:6D:01:02:0G") shouldBe null
		macAddress("") shouldBe null
	}

	test("the signal is six times FF and the address sixteen times") {
		val packet = wakePacket(mac)
		packet.size shouldBe 102
		packet.take(6).all { it == 0xFF.toByte() } shouldBe true
		packet.drop(6).chunked(6).toSet() shouldBe setOf(listOf(0xA4, 0xBB, 0x6D, 1, 2, 3).map { it.toByte() })
	}

	test("the address of a card comes from the table of the system, not that of one that did not answer") {
		val table = """
			IP address       HW type     Flags       HW address            Mask     Device
			192.168.1.20     0x1         0x2         a4:bb:6d:01:02:03     *        wlan0
			192.168.1.2      0x1         0x0         00:00:00:00:00:00     *        wlan0
		""".trimIndent()
		macFromArp(table, "192.168.1.20") shouldBe mac
		macFromArp(table, "192.168.1.2") shouldBe null
		macFromArp(table, "192.168.1.3") shouldBe null
	}

	test("a server that answers is left alone, one that must not be woken as well") {
		runTest {
			val awake = FakeNetwork(awakeAfter = 0)
			ServerWaker(store(), awake).wake(server) {} shouldBe false
			awake.sent.shouldBeEmpty()

			val off = FakeNetwork(awakeAfter = 9)
			ServerWaker(store(on = false), off).wake(server) {} shouldBe false
			off.asked shouldBe 0
		}
	}

	test("a sleeping server gets the signal until it answers, and the seconds count") {
		runTest {
			val network = FakeNetwork(awakeAfter = 3)
			var second = -1
			ServerWaker(store(), network).wake(server) { second = it } shouldBe true
			network.sent.size shouldBe 3
			// Two waits of two and five seconds and a last one of two
			second shouldBe 15
		}
	}

	test("a server that is still starting is not there yet") {
		PublicSystemInfo(startupWizardCompleted = false).isReady() shouldBe false
		PublicSystemInfo(startupWizardCompleted = true).isReady() shouldBe true
		Json { ignoreUnknownKeys = true }.decodeFromString<PublicSystemInfo>(
			"""{"serverName":"Demo","version":"12.4.0","startupWizardCompleted":false}"""
		).isReady() shouldBe false
	}

	test("back from standby the signal is repeated until there is a network and the server answers") {
		runTest {
			val network = FakeNetwork(awakeAfter = 3)
			ServerWaker(store(), network).nudge(server)
			network.sent.size shouldBe 3

			val awake = FakeNetwork(awakeAfter = 0)
			ServerWaker(store(), awake).nudge(server)
			awake.sent.shouldBeEmpty()

			val start = currentTime
			ServerWaker(store(), FakeNetwork(awakeAfter = 1000)).nudge(server)
			currentTime - start shouldBe 30.seconds.inWholeMilliseconds
		}
	}

	test("only an IP address leads to the card of the server, behind a name may be another device") {
		ipOf("http://192.168.1.20:8096") shouldBe "192.168.1.20"
		ipOf("https://jellyfin.example.com") shouldBe null
		ipOf("http://[fd00::1]:8096") shouldBe null
	}

	test("after ninety seconds it gives up") {
		runTest {
			ServerWaker(store(), FakeNetwork(awakeAfter = 1000)).wake(server) {} shouldBe false
			currentTime shouldBe 93.seconds.inWholeMilliseconds
		}
	}
})
