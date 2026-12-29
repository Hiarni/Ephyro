package org.jellyfin.androidtv.preference

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.maps.shouldContain
import io.kotest.matchers.shouldBe
import io.mockk.mockk
import org.jellyfin.androidtv.constant.HomeSectionType
import org.jellyfin.androidtv.preference.store.DisplayPreferencesRemote
import org.jellyfin.sdk.model.api.DisplayPreferencesDto

/** Like the real server: a home row it doesn't know becomes its own default. */
private class HomeRowServer(private val remote: FakeDisplayPreferencesRemote = FakeDisplayPreferencesRemote()) : DisplayPreferencesRemote by remote {
	private val known = HomeSectionType.entries.filterNot { it.isOwn }.map { it.serializedName }

	var values
		get() = remote.document.customPrefs
		set(value) {
			remote.document = remote.document.copy(customPrefs = value)
		}

	override suspend fun update(displayPreferencesId: String, client: String, data: DisplayPreferencesDto) {
		remote.update(displayPreferencesId, client, data)
		values = values.mapValues { (key, value) -> if (key.startsWith("homesection") && value !in known) "smalllibrarytiles" else value }
	}
}

class UserSettingPreferencesTests : FunSpec({
	fun store(server: HomeRowServer) = UserSettingPreferences(mockk(relaxed = true)).also { it.remote = server }

	suspend fun HomeRowServer.save(type: HomeSectionType) = store(this).run {
		update()
		this[UserSettingPreferences.homesection3] = type
		commit()
	}

	suspend fun HomeRowServer.load() = store(this).run {
		update()
		this[UserSettingPreferences.homesection3]
	}

	test("every row is still in its place after the server had it, also Ephyro's own") {
		val server = HomeRowServer()
		HomeSectionType.entries.forEach { type ->
			server.save(type)
			server.load() shouldBe type
		}
	}

	test("other clients see nothing in the place of an own row, and a row they put there counts") {
		val server = HomeRowServer()
		server.save(HomeSectionType.FAVORITES)
		server.values shouldContain ("homesection3" to "none")

		server.values += "homesection3" to "nextup"
		server.load() shouldBe HomeSectionType.NEXT_UP

		// Emptied there later on, the own row does not come back
		server.values += "homesection3" to "none"
		server.load() shouldBe HomeSectionType.NONE
	}
})
