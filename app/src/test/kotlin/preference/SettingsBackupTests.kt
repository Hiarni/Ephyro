package org.jellyfin.androidtv.preference

import android.content.SharedPreferences
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.every
import io.mockk.mockk
import org.jellyfin.androidtv.preference.store.DisplayPreferencesRemote
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.model.api.DisplayPreferencesDto
import java.time.Instant

/** The settings of a device; changes count once they are committed. */
private fun device(values: MutableMap<String, Any?>): SharedPreferences = mockk {
	every { all } answers { values.toMap() }
	every { getInt(any(), any()) } answers { values[firstArg()] as? Int ?: secondArg() }
	every { edit() } answers {
		val next = values.toMutableMap()
		mockk<SharedPreferences.Editor> {
			val editor = this
			every { remove(any()) } answers { next.remove(firstArg()); editor }
			every { putBoolean(any(), any()) } answers { next[firstArg()] = secondArg<Boolean>(); editor }
			every { putInt(any(), any()) } answers { next[firstArg()] = secondArg<Int>(); editor }
			every { putLong(any(), any()) } answers { next[firstArg()] = secondArg<Long>(); editor }
			every { putFloat(any(), any()) } answers { next[firstArg()] = secondArg<Float>(); editor }
			every { putString(any(), any()) } answers { next[firstArg()] = secondArg<String>(); editor }
			every { commit() } answers { values.clear(); values.putAll(next); true }
		}
	}
}

private class Server(var failing: Boolean = false) : DisplayPreferencesRemote {
	var document: DisplayPreferencesDto = displayPreferencesDto()
	override val session: Any? = "user"
	override suspend fun get(displayPreferencesId: String, client: String) =
		if (failing) throw ApiClientException("offline") else document

	override suspend fun update(displayPreferencesId: String, client: String, data: DisplayPreferencesDto) {
		if (failing) throw ApiClientException("offline")
		document = data
	}
}

class SettingsBackupTests : FunSpec({
	val saved = Instant.ofEpochMilli(1_790_000_000_000)
	val version = "store_version"
	val bitrate = UserPreferences.maxBitrate.key

	test("another device takes over every kind of value, what it changed itself goes back") {
		val server = Server()
		val first = mutableMapOf<String, Any?>(
			version to 11, "flag" to true, "number" to 7, "long" to 0xFFFFFFFFL, "float" to 0.5f, "text" to "a,b=c", bitrate to "20",
		)
		SettingsBackup(device(first), server) { saved }.save("Wohnzimmer") shouldBe
			SettingsBackup.Result.Done(SettingsBackup.Info(saved, "Wohnzimmer"))

		val second = mutableMapOf<String, Any?>(version to 11, "flag" to false, "own" to "x", bitrate to "100")
		SettingsBackup(device(second), server).restore().shouldBeInstanceOf<SettingsBackup.Result.Done>()
		// What depends on the device stays as it was on each
		second shouldBe first + (bitrate to "100")
	}

	test("the version of the copy comes along so that the migrations run") {
		val server = Server()
		SettingsBackup(device(mutableMapOf(version to 10, "old" to "x")), server).save("A")
		val second = mutableMapOf<String, Any?>(version to 11)
		SettingsBackup(device(second), server).restore()
		second[version] shouldBe 10
	}

	test("a copy of a newer version changes nothing") {
		val server = Server()
		SettingsBackup(device(mutableMapOf(version to 12, "new" to "x")), server).save("A")
		val second = mutableMapOf<String, Any?>(version to 11, "own" to "y")
		SettingsBackup(device(second), server).restore() shouldBe SettingsBackup.Result.Newer
		second shouldBe mapOf(version to 11, "own" to "y")
	}

	test("without a copy or without the server nothing is lost") {
		val server = Server()
		val values = mutableMapOf<String, Any?>(version to 11, "own" to "y")
		val backup = SettingsBackup(device(values), server)
		backup.info() shouldBe SettingsBackup.Result.None
		backup.restore() shouldBe SettingsBackup.Result.None
		server.failing = true
		backup.save("A") shouldBe SettingsBackup.Result.Failed
		backup.restore() shouldBe SettingsBackup.Result.Failed
		values shouldBe mapOf(version to 11, "own" to "y")
	}
})
