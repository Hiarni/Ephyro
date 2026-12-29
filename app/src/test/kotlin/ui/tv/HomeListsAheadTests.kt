package org.jellyfin.androidtv.ui.tv

import io.kotest.core.spec.style.FunSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeSameInstanceAs
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.jellyfin.androidtv.constant.HomeSectionType
import org.jellyfin.androidtv.data.repository.ItemListStore
import org.jellyfin.androidtv.data.repository.VIEWS_LIST
import org.jellyfin.androidtv.ui.tv.home.HomeRowQuery
import org.jellyfin.androidtv.ui.tv.home.HomeRowSettings
import org.jellyfin.androidtv.ui.tv.home.readHomeListsAhead
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.MediaType
import java.util.UUID

class HomeListsAheadTests : FunSpec({
	val directory = tempdir()
	val resume = HomeRowQuery.Resume(MediaType.VIDEO).cacheName.shouldNotBeNull()

	fun film(name: String) = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.MOVIE, name = name)
	fun TestScope.store(user: String?) = ItemListStore({ directory }, { user }, ioContext = StandardTestDispatcher(testScheduler))
	fun ItemListStore.keyOf(name: String) = key(name).shouldNotBeNull()

	test("libraries and rows are in memory before the home screen asks for them") {
		runTest {
			val library = BaseItemDto(id = UUID.randomUUID(), type = BaseItemKind.COLLECTION_FOLDER, name = "Films", collectionType = CollectionType.MOVIES)
			val latest = HomeRowQuery.Latest(library.id).cacheName.shouldNotBeNull()
			val names = mapOf(VIEWS_LIST to library, resume to film("Resumed"), latest to film("New"))
			store("ahead").run { names.forEach { (name, item) -> write(keyOf(name), listOf(item)) } }

			val store = store("ahead")
			readHomeListsAhead({ HomeRowSettings(listOf(HomeSectionType.RESUME, HomeSectionType.LATEST_MEDIA)) }, store)
			directory.listFiles()?.forEach { it.delete() }

			names.forEach { (name, item) -> store.read(store.keyOf(name))?.map { it.name } shouldBe listOf(item.name) }
		}
	}

	test("nobody signed in: nothing is read and nothing waits for the settings") {
		runTest {
			readHomeListsAhead({ error("not asked for") }, store(null))
		}
	}

	test("two that ask at the same moment share one reading") {
		runTest {
			store("both").run { write(keyOf(resume), listOf(film("A"))) }
			val store = store("both")
			val (first, second) = List(2) { async { store.read(store.keyOf(resume)) } }.awaitAll()
			second.shouldNotBeNull() shouldBeSameInstanceAs first
			store.read(store.keyOf("unknown")).shouldBeNull()
		}
	}
})
