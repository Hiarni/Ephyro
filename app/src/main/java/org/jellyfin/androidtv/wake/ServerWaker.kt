package org.jellyfin.androidtv.wake

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.androidtv.auth.model.Server
import org.jellyfin.sdk.Jellyfin
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.extensions.systemApi
import org.jellyfin.sdk.model.api.PublicSystemInfo
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.URI
import java.net.URISyntaxException
import java.util.UUID
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

private val WaitForServer = 90.seconds
private val NudgeFor = 30.seconds
private val FirstAnswer = 3.seconds
private val NextAnswer = 5.seconds
private val Pause = 2.seconds
private val OneSecond = 1.seconds
private val Ipv4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")

/** What the waker needs of the network. */
interface WakeNetwork {
	suspend fun answers(server: Server, within: Duration): Boolean

	/** False when there is no network to send it into. */
	suspend fun send(packet: ByteArray): Boolean

	/** The card behind the address of [server], as far as this device may know it. */
	suspend fun findMac(server: Server): String?
}

/** Wakes a server that sleeps (Wake-on-LAN), each one only if the user wants it. */
class ServerWaker(private val store: SharedPreferences, private val network: WakeNetwork) {
	fun isOn(server: UUID) = store.getBoolean("on_$server", false)
	fun setOn(server: UUID, on: Boolean) = store.edit { putBoolean("on_$server", on) }

	fun mac(server: UUID): String? = store.getString("mac_$server", null)
	fun setMac(server: UUID, mac: String) = store.edit { putString("mac_$server", mac) }

	/** Looks the address up while the server is on, for the time it sleeps. */
	suspend fun findMac(server: Server): String? = mac(server.id) ?: network.findMac(server)?.also { setMac(server.id, it) }

	/** Sends the signal at once; false when it did not go out. */
	suspend fun send(server: UUID): Boolean = mac(server)?.let { network.send(wakePacket(it)) } == true

	/**
	 * Wakes [server] if it does not answer, and waits until it does. True when it was asleep and is there now. [onSecond] counts the
	 * seconds it takes, from the moment it is clear that it sleeps.
	 */
	suspend fun wake(server: Server, onSecond: (Int) -> Unit): Boolean {
		if (!isOn(server.id) || mac(server.id) == null || network.answers(server, FirstAnswer)) return false
		Timber.i("The server does not answer, waking it")
		return withTimeoutOrNull(WaitForServer) {
			coroutineScope {
				val clock = launch {
					var second = 0
					while (true) {
						onSecond(second++)
						delay(OneSecond)
					}
				}
				// Again and again: the first signals may come before the network of this device is up
				do {
					send(server.id)
					delay(Pause)
				} while (!network.answers(server, NextAnswer))
				clock.cancel()
				true
			}
		} == true
	}

	/** Like [wake], but nobody waits for it: what is on the screen tries again by itself. */
	suspend fun nudge(server: Server) {
		if (!isOn(server.id) || mac(server.id) == null) return
		withTimeoutOrNull(NudgeFor) {
			// After standby the network of this device comes a while after the screen
			while (!network.answers(server, FirstAnswer)) {
				send(server.id)
				delay(Pause)
			}
		}
	}

	/** The server was removed from this device. */
	fun forget(server: UUID) = store.edit {
		remove("on_$server")
		remove("mac_$server")
	}

	companion object {
		const val NAME = "server_wake"
	}
}

/**
 * While it starts, the server answers already but takes no sign-in yet. It says then that it was never set up, and in a spelling that
 * leaves every field empty here.
 */
fun PublicSystemInfo.isReady() = startupWizardCompleted == true

/** The IP address in [address]. Null for a name: behind that may be another device that only passes the connection on. */
fun ipOf(address: String): String? = URI(address).host?.takeIf(Ipv4::matches)

class LocalWakeNetwork(private val jellyfin: Jellyfin) : WakeNetwork {
	override suspend fun answers(server: Server, within: Duration): Boolean = withTimeoutOrNull(within) {
		try {
			withContext(Dispatchers.IO) { jellyfin.createApi(server.address).systemApi.getPublicSystemInfo().content }.isReady()
		} catch (error: ApiClientException) {
			Timber.d(error, "The server does not answer yet")
			false
		}
	} == true

	override suspend fun send(packet: ByteArray): Boolean = withContext(Dispatchers.IO) {
		try {
			DatagramSocket().use { socket ->
				socket.broadcast = true
				// Each network of its own: a TV with cable and wireless sends to "everyone" only through one of them
				(broadcasts() + InetAddress.getByName("255.255.255.255")).distinct().count { address ->
					PORTS.count { port -> socket.sendTo(address, port, packet) } > 0
				} > 0
			}
		} catch (error: IOException) {
			Timber.w(error, "Unable to send the wake signal")
			false
		}
	}

	private fun DatagramSocket.sendTo(address: InetAddress, port: Int, packet: ByteArray): Boolean = try {
		send(DatagramPacket(packet, packet.size, address, port))
		true
	} catch (error: IOException) {
		Timber.d(error, "No way to a network")
		false
	}

	private fun broadcasts(): List<InetAddress> = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
		.filter { it.isUp && !it.isLoopback }
		.flatMap { network -> network.interfaceAddresses.mapNotNull { it.broadcast } }

	override suspend fun findMac(server: Server): String? = withContext(Dispatchers.IO) {
		try {
			val address = ipOf(server.address) ?: return@withContext null
			// Only up to Android 9: later versions keep it to themselves
			macFromArp(File("/proc/net/arp").readText(), address)
		} catch (error: IOException) {
			Timber.d(error, "The address of the server's network card is not known")
			null
		} catch (error: URISyntaxException) {
			Timber.d(error, "Not an address")
			null
		}
	}

	private companion object {
		/** The two ports the signal is known to use. */
		val PORTS = listOf(9, 7)
	}
}
